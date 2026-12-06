package com.brumclassics.mobile.emulation;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.Deflater;

public final class PspDiscAndTexturePackTest {
    private static final int SECTOR_SIZE = 2048;

    public static void main(String[] args) throws Exception {
        testNormalizeDiscId();
        Path tmp = Files.createTempDirectory("brum-psp-test");
        try {
            byte[] sfoBytes = buildParamSfo("UCUS-98653", "1.00", "God of War: Chains of Olympus", "UG");
            byte[] isoBytes = buildPspIso(sfoBytes);

            File isoFile = tmp.resolve("gow.iso").toFile();
            writeBytes(isoFile, isoBytes);
            PspDiscIdentityReader.PspDiscIdentity isoId = PspDiscIdentityReader.inspect(isoFile);
            if (isoId == null || !"iso".equals(isoId.format) || !"UCUS98653".equals(isoId.discId)
                    || !"1.00".equals(isoId.discVersion) || !"God of War: Chains of Olympus".equals(isoId.title)
                    || !"UG".equals(isoId.category)) {
                throw new AssertionError("Falha ao ler PARAM.SFO de ISO PSP");
            }

            byte[] csoBytes = compressToCso(isoBytes);
            File csoFile = tmp.resolve("gow.cso").toFile();
            writeBytes(csoFile, csoBytes);
            PspDiscIdentityReader.PspDiscIdentity csoId = PspDiscIdentityReader.inspect(csoFile);
            if (csoId == null || !"cso".equals(csoId.format) || !"UCUS98653".equals(csoId.discId)
                    || !"God of War: Chains of Olympus".equals(csoId.title)) {
                throw new AssertionError("Falha ao ler PARAM.SFO de CSO PSP");
            }

            File nonPsp = tmp.resolve("invalid.iso").toFile();
            writeBytes(nonPsp, new byte[4096]);
            if (PspDiscIdentityReader.inspect(nonPsp) != null) {
                throw new AssertionError("ISO inválida não pode retornar identidade PSP");
            }

            testTexturePackManager(tmp, isoFile);
        } finally {
            deleteTree(tmp.toFile());
        }

        System.out.println("PspDiscAndTexturePackTest: OK (ISO/CSO PARAM.SFO, import/enable/disable/remove, traversal & non-PNG rejection)");
    }

    private static void testNormalizeDiscId() {
        if (!"UCUS98653".equals(PspDiscIdentityReader.normalizeDiscId(" ucus-98653 \n"))) {
            throw new AssertionError("Normalização de DISC_ID falhou");
        }
        if (!"".equals(PspDiscIdentityReader.normalizeDiscId("../../evil"))
                || !"".equals(PspDiscIdentityReader.normalizeDiscId("123456789"))
                || !"".equals(PspDiscIdentityReader.normalizeDiscId("ABC12345"))) {
            throw new AssertionError("DISC_ID inválido aceito");
        }
    }

    private static void testTexturePackManager(Path tmp, File romIso) throws Exception {
        File texturesRoot = tmp.resolve("PSP/TEXTURES").toFile();
        File metadataRoot = tmp.resolve("PspTexturePacksMeta").toFile();
        PspTexturePackManager manager = new PspTexturePackManager(texturesRoot, metadataRoot);

        if (PspTexturePackManager.catalog().size() < 3
                || PspTexturePackManager.catalogEntryForDiscId("UCUS98653") == null) {
            throw new AssertionError("Catálogo PSP incompleto");
        }

        // 1. Reject non-PNG texture formats (DDS / KTX2 / JPG / textures.zip)
        for (String badFile : new String[]{"tex.dds", "tex.ktx2", "tex.jpg", "textures.zip"}) {
            File badDir = tmp.resolve("bad_" + badFile.replace('.', '_')).toFile();
            badDir.mkdirs();
            writeBytes(new File(badDir, "textures.ini"), "[options]\n".getBytes(StandardCharsets.UTF_8));
            writeBytes(new File(badDir, badFile), new byte[]{1, 2, 3, 4});
            PspTexturePackManager.Inspection badInsp = manager.inspectSourceFolder(badDir, "UCUS98653");
            if (badInsp.compatible) {
                throw new AssertionError("Formato incompatível não foi rejeitado: " + badFile);
            }
            try {
                manager.importPack(badDir, romIso);
                throw new AssertionError("importPack deveria rejeitar formato incompatível: " + badFile);
            } catch (PspTexturePackManager.PackException expected) {
                if (expected.reason != PspTexturePackManager.PackException.Reason.INCOMPATIBLE_PACK) {
                    throw new AssertionError("Razão inesperada ao rejeitar non-PNG: " + expected.reason);
                }
            }
        }

        // 2. Reject empty folder without PNG or textures.ini
        File emptyDir = tmp.resolve("empty_pack").toFile();
        emptyDir.mkdirs();
        writeBytes(new File(emptyDir, "readme.txt"), "hello".getBytes(StandardCharsets.UTF_8));
        if (manager.inspectSourceFolder(emptyDir, "UCUS98653").compatible) {
            throw new AssertionError("Pasta sem PNG/textures.ini não pode ser aceita");
        }

        // 3. Reject traversal in relative path helper and textures.ini
        if (PspTexturePackManager.isSafeRelativePath("../evil.png")
                || PspTexturePackManager.isSafeRelativePath("a/../../evil.png")
                || PspTexturePackManager.isSafeRelativePath("/abs/path.png")
                || PspTexturePackManager.isSafeRelativePath("win\\path.png")) {
            throw new AssertionError("Traversal relativo deveria ser rejeitado");
        }
        File traversalDir = tmp.resolve("traversal_pack").toFile();
        traversalDir.mkdirs();
        writeBytes(new File(traversalDir, "textures.ini"),
            "[hashes]\n00000001 = ../../outside.png\n".getBytes(StandardCharsets.UTF_8));
        writeBytes(new File(traversalDir, "00000001.png"), new byte[]{(byte) 0x89, 'P', 'N', 'G'});
        try {
            manager.importPack(traversalDir, romIso);
            throw new AssertionError("Traversal em textures.ini deveria ser rejeitado");
        } catch (PspTexturePackManager.PackException expected) {
            if (expected.reason != PspTexturePackManager.PackException.Reason.UNSAFE_PATH) {
                throw new AssertionError("Razão esperada UNSAFE_PATH, obtida: " + expected.reason);
            }
        }

        // 4. Reject DISC_ID mismatch
        File wrongDiscDir = tmp.resolve("ULES01384").toFile();
        wrongDiscDir.mkdirs();
        writeBytes(new File(wrongDiscDir, "textures.ini"), "[options]\n".getBytes(StandardCharsets.UTF_8));
        writeBytes(new File(wrongDiscDir, "11111111.png"), new byte[]{(byte) 0x89, 'P', 'N', 'G'});
        if (manager.inspectSourceFolder(wrongDiscDir, "UCUS98653").compatible) {
            throw new AssertionError("DISC_ID incompatível deveria ser rejeitado");
        }

        // 5. Valid nested pack (<root>/UCUS98653/textures.ini + PNG) -> import, toggle disable/enable, proof, remove
        File packWrapper = tmp.resolve("gow_hd_pack").toFile();
        File nestedDisc = new File(packWrapper, "UCUS98653");
        nestedDisc.mkdirs();
        writeBytes(new File(nestedDisc, "textures.ini"),
            "[hashes]\n12345678 = sub/hero.png\n".getBytes(StandardCharsets.UTF_8));
        File subDir = new File(nestedDisc, "sub");
        subDir.mkdirs();
        writeBytes(new File(subDir, "hero.png"), new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2});

        PspTexturePackManager.StatusSnapshot imported = manager.importPack(packWrapper, romIso);
        if (!imported.installed || !imported.enabled || !imported.active
                || imported.kind != PspTexturePackManager.StatusKind.ACTIVE
                || !manager.hasActivePack("UCUS98653")
                || !new File(texturesRoot, "UCUS98653/sub/hero.png").isFile()) {
            throw new AssertionError("Importação de pacote PSP falhou");
        }

        PspTexturePackManager.StatusSnapshot disabled = manager.setEnabled(false, "UCUS98653", "1.00");
        if (!disabled.installed || disabled.enabled || disabled.active
                || disabled.kind != PspTexturePackManager.StatusKind.INSTALLED_INACTIVE
                || manager.hasActivePack("UCUS98653")
                || !new File(texturesRoot, ".disabled/UCUS98653/sub/hero.png").isFile()) {
            throw new AssertionError("Desativação do pacote PSP falhou");
        }

        PspTexturePackManager.StatusSnapshot reenabled = manager.setEnabled(true, "UCUS98653", "1.00");
        if (!reenabled.enabled || !reenabled.active || !manager.hasActivePack("UCUS98653")) {
            throw new AssertionError("Reativação do pacote PSP falhou");
        }

        manager.recordRuntimeProof("UCUS98653", "texture_applied", "Replaced 12 textures");
        PspTexturePackManager.StatusSnapshot confirmed = manager.status(romIso);
        if (confirmed.kind != PspTexturePackManager.StatusKind.ACTIVE_CONFIRMED
                || confirmed.record == null || confirmed.record.lastRuntimeProof == null
                || !"Replaced 12 textures".equals(confirmed.record.lastRuntimeProof.detail)) {
            throw new AssertionError("Prova de runtime PPSSPP não persistida corretamente");
        }

        PspTexturePackManager.StatusSnapshot removed = manager.removePack("UCUS98653", "1.00");
        if (removed.installed || removed.enabled || removed.kind != PspTexturePackManager.StatusKind.UNAVAILABLE
                || manager.hasActivePack("UCUS98653")
                || new File(texturesRoot, "UCUS98653").exists()) {
            throw new AssertionError("Remoção do pacote PSP falhou");
        }
    }

    private static byte[] buildParamSfo(String discId, String version, String title, String category) throws IOException {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("CATEGORY", category);
        fields.put("DISC_ID", discId);
        fields.put("DISC_VERSION", version);
        fields.put("TITLE", title);

        ByteArrayOutputStream keysBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream dataBuf = new ByteArrayOutputStream();
        int count = fields.size();
        int headerAndIndexSize = 20 + count * 16;
        ByteArrayOutputStream indexTable = new ByteArrayOutputStream();

        for (Map.Entry<String, String> entry : fields.entrySet()) {
            int keyOffset = keysBuf.size();
            keysBuf.write(entry.getKey().getBytes(StandardCharsets.UTF_8));
            keysBuf.write(0);

            int dataOffset = dataBuf.size();
            byte[] val = entry.getValue().getBytes(StandardCharsets.UTF_8);
            dataBuf.write(val);
            dataBuf.write(0);
            int len = val.length + 1;
            int paddedLen = (len + 3) & ~3;
            while (dataBuf.size() < dataOffset + paddedLen) dataBuf.write(0);

            writeUInt16LE(indexTable, keyOffset);
            writeUInt16LE(indexTable, 0x0204);
            writeUInt32LE(indexTable, len);
            writeUInt32LE(indexTable, paddedLen);
            writeUInt32LE(indexTable, dataOffset);
        }

        int keyTableOffset = headerAndIndexSize;
        int dataTableOffset = (keyTableOffset + keysBuf.size() + 3) & ~3;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x00); out.write('P'); out.write('S'); out.write('F');
        writeUInt32LE(out, 0x00000101L);
        writeUInt32LE(out, keyTableOffset);
        writeUInt32LE(out, dataTableOffset);
        writeUInt32LE(out, count);
        out.write(indexTable.toByteArray());
        out.write(keysBuf.toByteArray());
        while (out.size() < dataTableOffset) out.write(0);
        out.write(dataBuf.toByteArray());
        return out.toByteArray();
    }

    private static byte[] buildPspIso(byte[] sfoBytes) {
        int sfoSectors = (sfoBytes.length + SECTOR_SIZE - 1) / SECTOR_SIZE;
        int totalSectors = 20 + sfoSectors;
        byte[] iso = new byte[totalSectors * SECTOR_SIZE];

        // PVD at sector 16 (LBA 16)
        int pvd = 16 * SECTOR_SIZE;
        iso[pvd] = 1;
        System.arraycopy("CD001".getBytes(StandardCharsets.US_ASCII), 0, iso, pvd + 1, 5);
        writeUInt32LE(iso, pvd + 156 + 2, 17);          // root LBA = 17
        writeUInt32LE(iso, pvd + 156 + 10, SECTOR_SIZE); // root size = 2048

        // Root directory at sector 17 containing PSP_GAME (dir at LBA 18)
        int rootPos = 17 * SECTOR_SIZE;
        writeIsoDirRecord(iso, rootPos, 18, SECTOR_SIZE, true, "PSP_GAME");

        // PSP_GAME directory at sector 18 containing PARAM.SFO (file at LBA 19)
        int pspPos = 18 * SECTOR_SIZE;
        writeIsoDirRecord(iso, pspPos, 19, sfoBytes.length, false, "PARAM.SFO;1");

        // PARAM.SFO payload at sector 19
        System.arraycopy(sfoBytes, 0, iso, 19 * SECTOR_SIZE, sfoBytes.length);
        return iso;
    }

    private static void writeIsoDirRecord(byte[] buf, int pos, int lba, int size, boolean isDir, String name) {
        byte[] nameBytes = name.getBytes(StandardCharsets.US_ASCII);
        int recLen = 33 + nameBytes.length;
        if ((recLen & 1) != 0) recLen++;
        buf[pos] = (byte) recLen;
        writeUInt32LE(buf, pos + 2, lba);
        writeUInt32LE(buf, pos + 10, size);
        buf[pos + 25] = (byte) (isDir ? 0x02 : 0x00);
        buf[pos + 32] = (byte) nameBytes.length;
        System.arraycopy(nameBytes, 0, buf, pos + 33, nameBytes.length);
    }

    private static byte[] compressToCso(byte[] iso) throws IOException {
        int blockSize = SECTOR_SIZE;
        int totalBlocks = (iso.length + blockSize - 1) / blockSize;
        int[] offsets = new int[totalBlocks + 1];
        ByteArrayOutputStream blocksData = new ByteArrayOutputStream();
        int dataStart = 24 + (totalBlocks + 1) * 4;

        for (int i = 0; i < totalBlocks; i++) {
            offsets[i] = dataStart + blocksData.size();
            int start = i * blockSize;
            int len = Math.min(blockSize, iso.length - start);
            Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
            try {
                deflater.setInput(iso, start, len);
                deflater.finish();
                byte[] comp = new byte[blockSize * 2];
                int compLen = deflater.deflate(comp);
                blocksData.write(comp, 0, compLen);
            } finally {
                deflater.end();
            }
        }
        offsets[totalBlocks] = dataStart + blocksData.size();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write('C'); out.write('I'); out.write('S'); out.write('O');
        writeUInt32LE(out, 24);
        writeUInt32LE(out, iso.length);
        writeUInt32LE(out, 0); // high 32 bits of totalBytes
        writeUInt32LE(out, blockSize);
        out.write(1); // version
        out.write(0); // align = 0
        out.write(0); out.write(0);
        for (int off : offsets) writeUInt32LE(out, off);
        out.write(blocksData.toByteArray());
        return out.toByteArray();
    }

    private static void writeUInt16LE(ByteArrayOutputStream out, int val) {
        out.write(val & 0xFF);
        out.write((val >>> 8) & 0xFF);
    }

    private static void writeUInt32LE(ByteArrayOutputStream out, long val) {
        out.write((int) (val & 0xFF));
        out.write((int) ((val >>> 8) & 0xFF));
        out.write((int) ((val >>> 16) & 0xFF));
        out.write((int) ((val >>> 24) & 0xFF));
    }

    private static void writeUInt32LE(byte[] buf, int pos, int val) {
        buf[pos] = (byte) (val & 0xFF);
        buf[pos + 1] = (byte) ((val >>> 8) & 0xFF);
        buf[pos + 2] = (byte) ((val >>> 16) & 0xFF);
        buf[pos + 3] = (byte) ((val >>> 24) & 0xFF);
    }

    private static void writeBytes(File file, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) deleteTree(c);
        }
        f.delete();
    }
}
