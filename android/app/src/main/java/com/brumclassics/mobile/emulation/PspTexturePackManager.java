package com.brumclassics.mobile.emulation;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Pure-JVM PSP HD texture pack manager (PNG + textures.ini, traversal-safe, atomic toggle). */
public final class PspTexturePackManager {
    public static final long MAX_PACK_BYTES = 600L * 1024L * 1024L;
    public static final long WARNING_PACK_BYTES = 250L * 1024L * 1024L;
    public static final int MAX_FILE_COUNT = 40_000;

    private static final Set<String> UNSUPPORTED_EXTENSIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "ktx2", "dds", "zim", "zip", "7z", "rar", "tga", "bmp", "jpg", "jpeg", "webp", "astc", "pvr"
    )));

    public static final class CatalogEntry {
        public final String id;
        public final String gameTitle;
        public final List<String> discIds;
        public final String author;
        public final String officialSource;
        public final String license;
        public final boolean redistributable;
        public final String notes;

        public CatalogEntry(String id, String gameTitle, List<String> discIds, String author,
                            String officialSource, String license, boolean redistributable, String notes) {
            this.id = id;
            this.gameTitle = gameTitle;
            this.discIds = Collections.unmodifiableList(new ArrayList<>(discIds));
            this.author = author;
            this.officialSource = officialSource;
            this.license = license;
            this.redistributable = redistributable;
            this.notes = notes;
        }
    }

    public enum StatusKind {
        UNAVAILABLE("unavailable"),
        INSTALLED_INACTIVE("installed_inactive"),
        ACTIVE("active"),
        ACTIVE_CONFIRMED("active_confirmed"),
        INCOMPATIBLE("incompatible"),
        ERROR("error");

        public final String value;

        StatusKind(String value) {
            this.value = value;
        }
    }

    public static final class RuntimeProof {
        public final String status;
        public final String detail;
        public final long recordedAtMs;

        public RuntimeProof(String status, String detail, long recordedAtMs) {
            this.status = status == null ? "" : status;
            this.detail = detail == null ? "" : detail;
            this.recordedAtMs = recordedAtMs;
        }
    }

    public static final class PackRecord {
        public final String discId;
        public final String discVersion;
        public final String sourceName;
        public final int textureCount;
        public final long totalBytes;
        public final boolean hasTexturesIni;
        public boolean enabled;
        public final long importedAtMs;
        public final List<String> warnings;
        public RuntimeProof lastRuntimeProof;

        public PackRecord(String discId, String discVersion, String sourceName, int textureCount,
                          long totalBytes, boolean hasTexturesIni, boolean enabled, long importedAtMs,
                          List<String> warnings, RuntimeProof lastRuntimeProof) {
            this.discId = discId;
            this.discVersion = discVersion == null ? "" : discVersion;
            this.sourceName = sourceName == null ? "" : sourceName;
            this.textureCount = textureCount;
            this.totalBytes = totalBytes;
            this.hasTexturesIni = hasTexturesIni;
            this.enabled = enabled;
            this.importedAtMs = importedAtMs;
            this.warnings = warnings == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(warnings));
            this.lastRuntimeProof = lastRuntimeProof;
        }
    }

    public static final class Inspection {
        public final boolean compatible;
        public final String reason;
        public final String detectedDiscId;
        public final int textureCount;
        public final long totalBytes;
        public final boolean hasTexturesIni;
        public final List<String> warnings;
        public final String relativePrefix;

        public Inspection(boolean compatible, String reason, String detectedDiscId, int textureCount,
                          long totalBytes, boolean hasTexturesIni, List<String> warnings, String relativePrefix) {
            this.compatible = compatible;
            this.reason = reason == null ? "" : reason;
            this.detectedDiscId = detectedDiscId == null ? "" : detectedDiscId;
            this.textureCount = textureCount;
            this.totalBytes = totalBytes;
            this.hasTexturesIni = hasTexturesIni;
            this.warnings = warnings == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(warnings));
            this.relativePrefix = relativePrefix == null ? "" : relativePrefix;
        }
    }

    public static final class StatusSnapshot {
        public final String discId;
        public final String discVersion;
        public final StatusKind kind;
        public final String label;
        public final boolean installed;
        public final boolean enabled;
        public final boolean active;
        public final CatalogEntry catalogEntry;
        public final PackRecord record;
        public final String incompatibleReason;

        public StatusSnapshot(String discId, String discVersion, StatusKind kind, String label,
                              boolean installed, boolean enabled, boolean active,
                              CatalogEntry catalogEntry, PackRecord record, String incompatibleReason) {
            this.discId = discId == null ? "" : discId;
            this.discVersion = discVersion == null ? "" : discVersion;
            this.kind = kind;
            this.label = label == null ? "" : label;
            this.installed = installed;
            this.enabled = enabled;
            this.active = active;
            this.catalogEntry = catalogEntry;
            this.record = record;
            this.incompatibleReason = incompatibleReason == null ? "" : incompatibleReason;
        }
    }

    public static final class PackException extends IOException {
        public enum Reason {
            INVALID_DISC_ID,
            INCOMPATIBLE_PACK,
            SIZE_LIMIT_EXCEEDED,
            NOT_FOUND,
            UNSAFE_PATH
        }

        public final Reason reason;

        public PackException(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }
    }

    private static final List<CatalogEntry> CATALOG = Collections.unmodifiableList(Arrays.asList(
        new CatalogEntry(
            "psp-dantes-inferno-hd",
            "Dante's Inferno",
            Arrays.asList("ULUS10469", "ULES01384"),
            "Curse_Arms / IceBullet (Comunidade PPSSPP)",
            "https://forums.ppsspp.org/showthread.php?tid=28362",
            "Ativos derivados © Electronic Arts / Visceral Games (apenas importação local do usuário)",
            false,
            "No mobile (PPSSPP 7b4ddb42) importe pasta descompactada contendo PNG + textures.ini."
        ),
        new CatalogEntry(
            "psp-gow-chains-of-olympus-hd",
            "God of War: Chains of Olympus",
            Arrays.asList("UCUS98653", "UCES00842"),
            "MESKH4H4",
            "https://github.com/MESKH4H4/God-of-War-Chains-of-Olympus",
            "Sem licença de redistribuição no repositório; ativos © Sony / Ready At Dawn",
            false,
            "A variante KTX2 NÃO é suportada no mobile (7b4ddb42); utilize apenas a variante PNG."
        ),
        new CatalogEntry(
            "psp-gow-ghost-of-sparta-hd",
            "God of War: Ghost of Sparta",
            Arrays.asList("UCUS98737", "UCES01401"),
            "ThePunisher009 (HD Lite) / Modder Espartano",
            "https://forums.ppsspp.org/",
            "Ativos derivados © Sony / Ready At Dawn (apenas importação local do usuário)",
            false,
            "Recomenda-se a edição HD Lite em PNG (abaixo de 600 MB) para preservar memória no aparelho."
        )
    ));

    private final File texturesRoot;
    private final File metadataRoot;
    private final Object lock = new Object();

    public PspTexturePackManager(File texturesRoot, File metadataRoot) {
        if (texturesRoot == null || metadataRoot == null) {
            throw new IllegalArgumentException("Diretórios do PspTexturePackManager não podem ser nulos.");
        }
        this.texturesRoot = texturesRoot;
        this.metadataRoot = metadataRoot;
    }

    public static PspTexturePackManager forAppFilesDir(File filesDir) {
        if (filesDir == null) throw new IllegalArgumentException("filesDir obrigatório.");
        File root = new File(filesDir, "integrated-emulator");
        File textures = new File(new File(new File(new File(root, "saves"), "psp"), "PSP"), "TEXTURES");
        File meta = new File(root, "PspTexturePacksMeta");
        return new PspTexturePackManager(textures, meta);
    }

    public static List<CatalogEntry> catalog() {
        return CATALOG;
    }

    public static CatalogEntry catalogEntryForDiscId(String discId) {
        String clean = PspDiscIdentityReader.normalizeDiscId(discId);
        if (clean.isEmpty()) return null;
        for (CatalogEntry entry : CATALOG) {
            if (entry.discIds.contains(clean)) return entry;
        }
        return null;
    }

    public File texturesRootDirectory() {
        return texturesRoot;
    }

    private File activeDirectory(String discId) {
        return new File(texturesRoot, discId);
    }

    private File disabledDirectory(String discId) {
        return new File(new File(texturesRoot, ".disabled"), discId);
    }

    private File metadataFile(String discId) {
        return new File(metadataRoot, discId + ".json");
    }

    public boolean hasActivePack(String rawDiscId) {
        String clean = PspDiscIdentityReader.normalizeDiscId(rawDiscId);
        if (clean.isEmpty()) return false;
        File dir = activeDirectory(clean);
        if (!dir.isDirectory()) return false;
        PackRecord record = loadMetadataQuietly(clean);
        return record == null || record.enabled;
    }

    public StatusSnapshot status(File romFile) {
        PspDiscIdentityReader.PspDiscIdentity identity = PspDiscIdentityReader.inspect(romFile);
        if (identity == null) {
            return new StatusSnapshot(
                "", "", StatusKind.INCOMPATIBLE,
                "Incompatível · DISC_ID não detectado em PARAM.SFO",
                false, false, false, null, null,
                "Arquivo não é ISO/CSO PSP válido com PSP_GAME/PARAM.SFO."
            );
        }
        return statusForDiscId(identity.discId, identity.discVersion);
    }

    public StatusSnapshot statusForDiscId(String rawDiscId, String discVersion) {
        String discId = PspDiscIdentityReader.normalizeDiscId(rawDiscId);
        String ver = discVersion == null ? "" : discVersion;
        if (discId.isEmpty()) {
            return new StatusSnapshot(
                "", ver, StatusKind.INCOMPATIBLE,
                "Incompatível · DISC_ID inválido",
                false, false, false, null, null,
                "Código DISC_ID inválido."
            );
        }
        CatalogEntry cat = catalogEntryForDiscId(discId);
        boolean activeExists = activeDirectory(discId).isDirectory();
        boolean disabledExists = disabledDirectory(discId).isDirectory();
        PackRecord record = loadMetadataQuietly(discId);
        boolean installed = (record != null) && (activeExists || disabledExists);
        boolean enabled = installed && activeExists && record.enabled;

        StatusKind kind;
        String label;
        if (!installed) {
            kind = StatusKind.UNAVAILABLE;
            label = "Sem pacote HD importado (usando melhorias nativas)";
        } else if (!enabled) {
            kind = StatusKind.INSTALLED_INACTIVE;
            label = "Instalado · desativado";
        } else if (record.lastRuntimeProof != null) {
            String proofStatus = record.lastRuntimeProof.status;
            if ("error".equals(proofStatus)) {
                kind = StatusKind.ERROR;
                label = "Ativo · erro ao carregar texturas no PPSSPP";
            } else if ("activated".equals(proofStatus) || "texture_applied".equals(proofStatus)) {
                kind = StatusKind.ACTIVE_CONFIRMED;
                label = "Instalado e ativo · confirmado pelo PPSSPP";
            } else {
                kind = StatusKind.ACTIVE;
                label = "Instalado e ativo (aguardando execução)";
            }
        } else {
            kind = StatusKind.ACTIVE;
            label = "Instalado e ativo (aguardando execução)";
        }

        String effectiveVersion = (record != null && !record.discVersion.isEmpty()) ? record.discVersion : ver;
        return new StatusSnapshot(discId, effectiveVersion, kind, label, installed, enabled, enabled, cat, record, "");
    }

    private static final class ScannedItem {
        final String rel;
        final long size;
        final File file;

        ScannedItem(String rel, long size, File file) {
            this.rel = rel;
            this.size = size;
            this.file = file;
        }
    }

    public Inspection inspectSourceFolder(File sourceDir, String expectedDiscId) throws IOException {
        String normExpected = PspDiscIdentityReader.normalizeDiscId(expectedDiscId);
        if (sourceDir == null || !sourceDir.isDirectory()) {
            throw new PackException(PackException.Reason.INCOMPATIBLE_PACK,
                "Selecione uma pasta descompactada (arquivos .zip não são montados pelo PPSSPP 7b4ddb42).");
        }
        Path basePath = sourceDir.toPath();
        if (Files.isSymbolicLink(basePath)) {
            throw new PackException(PackException.Reason.UNSAFE_PATH,
                "Links simbólicos não são permitidos em pacotes de texturas.");
        }
        Path baseReal = basePath.toRealPath();
        List<ScannedItem> items = scanFolderTree(basePath, baseReal);

        String prefix = "";
        String detectedDiscId = PspDiscIdentityReader.normalizeDiscId(sourceDir.getName());
        Set<String> discSubfolders = new LinkedHashSet<>();
        boolean hasRootIni = false;
        for (ScannedItem item : items) {
            if ("textures.ini".equalsIgnoreCase(item.rel)) hasRootIni = true;
            int slash = item.rel.indexOf('/');
            if (slash > 0) {
                String top = item.rel.substring(0, slash);
                if (!PspDiscIdentityReader.normalizeDiscId(top).isEmpty()) {
                    discSubfolders.add(top);
                }
            }
        }
        if (!hasRootIni && discSubfolders.size() == 1) {
            String onlySub = discSubfolders.iterator().next();
            prefix = onlySub + "/";
            detectedDiscId = PspDiscIdentityReader.normalizeDiscId(onlySub);
        } else if (!hasRootIni && discSubfolders.size() > 1 && !normExpected.isEmpty()) {
            for (String sub : discSubfolders) {
                if (PspDiscIdentityReader.normalizeDiscId(sub).equals(normExpected)) {
                    prefix = sub + "/";
                    detectedDiscId = normExpected;
                    break;
                }
            }
        }

        List<ScannedItem> selected = new ArrayList<>();
        for (ScannedItem item : items) {
            if (prefix.isEmpty()) {
                selected.add(item);
            } else if (item.rel.startsWith(prefix)) {
                selected.add(new ScannedItem(item.rel.substring(prefix.length()), item.size, item.file));
            }
        }

        long totalBytes = 0L;
        int pngCount = 0;
        boolean hasIni = false;
        Set<String> unsupportedExts = new LinkedHashSet<>();
        for (ScannedItem item : selected) {
            totalBytes += item.size;
            if (totalBytes > MAX_PACK_BYTES) {
                throw new PackException(PackException.Reason.SIZE_LIMIT_EXCEEDED,
                    "Pacote excede o limite seguro de 600 MB no aparelho. Use uma edição HD Lite em PNG.");
            }
            String lower = item.rel.toLowerCase(Locale.ROOT);
            if ("textures.ini".equals(lower)) {
                validateTexturesIni(item.file);
                hasIni = true;
            }
            if ("textures.zip".equals(lower)) unsupportedExts.add("textures.zip");
            String ext = fileExtension(item.rel);
            if ("png".equals(ext)) {
                pngCount++;
            } else if (UNSUPPORTED_EXTENSIONS.contains(ext)) {
                unsupportedExts.add(ext);
            }
        }

        if (!unsupportedExts.isEmpty()) {
            List<String> sorted = new ArrayList<>(unsupportedExts);
            Collections.sort(sorted);
            return new Inspection(false,
                "Formato incompatível com PPSSPP 7b4ddb42: " + String.join(", ", sorted) + ". Utilize apenas PNG + textures.ini em pasta.",
                detectedDiscId, pngCount, totalBytes, hasIni, Collections.emptyList(), prefix);
        }
        if (!normExpected.isEmpty() && !detectedDiscId.isEmpty() && !detectedDiscId.equals(normExpected)) {
            return new Inspection(false,
                "Pacote pertence ao DISC_ID " + detectedDiscId + ", incompatível com a ROM " + normExpected + ".",
                detectedDiscId, pngCount, totalBytes, hasIni, Collections.emptyList(), prefix);
        }
        if (pngCount == 0 && !hasIni) {
            return new Inspection(false,
                "Nenhuma textura .png ou textures.ini encontrado na pasta selecionada.",
                detectedDiscId, 0, totalBytes, false, Collections.emptyList(), prefix);
        }

        List<String> warnings = new ArrayList<>();
        if (!hasIni) {
            warnings.add("Sem textures.ini na raiz; apenas texturas nomeadas por hash na raiz serão carregadas.");
        }
        if (totalBytes > WARNING_PACK_BYTES) {
            long mb = Math.max(1L, totalBytes / (1024L * 1024L));
            warnings.add("Pacote grande (" + mb + " MB): monitore memória livre durante sessões longas.");
        }
        return new Inspection(true, "", detectedDiscId.isEmpty() ? normExpected : detectedDiscId,
            pngCount, totalBytes, hasIni, warnings, prefix);
    }

    private static List<ScannedItem> scanFolderTree(Path basePath, Path baseReal) throws IOException {
        List<ScannedItem> items = new ArrayList<>();
        Files.walkFileTree(basePath, EnumSet.noneOf(FileVisitOption.class), Integer.MAX_VALUE, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(dir)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Pacote rejeitado por conter link simbólico.");
                }
                Path real = dir.toRealPath();
                if (!real.startsWith(baseReal)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Caminho fora da pasta selecionada.");
                }
                if (!dir.equals(basePath)) {
                    String name = dir.getFileName().toString();
                    if (name.startsWith(".")) return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(file)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Pacote rejeitado por conter link simbólico.");
                }
                Path real = file.toRealPath();
                if (!real.startsWith(baseReal)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Caminho fora da pasta selecionada.");
                }
                String fileName = file.getFileName().toString();
                if (fileName.startsWith(".")) return FileVisitResult.CONTINUE;
                if (!attrs.isRegularFile()) return FileVisitResult.CONTINUE;

                String rel = baseReal.relativize(real).toString().replace('\\', '/');
                if (!isSafeRelativePath(rel)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Caminho relativo inválido no pacote de texturas.");
                }
                items.add(new ScannedItem(rel, attrs.size(), real.toFile()));
                if (items.size() > MAX_FILE_COUNT) {
                    throw new PackException(PackException.Reason.SIZE_LIMIT_EXCEEDED,
                        "O pacote excede o limite de 40.000 arquivos suportado.");
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return items;
    }

    private static void validateTexturesIni(File iniFile) throws IOException {
        if (iniFile == null || !iniFile.isFile() || iniFile.length() > 4L * 1024L * 1024L) return;
        List<String> lines = Files.readAllLines(iniFile.toPath(), StandardCharsets.UTF_8);
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";") || line.startsWith("[")) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String rhs = line.substring(eq + 1).trim();
            if (rhs.isEmpty()) continue;
            String normalized = rhs.replace('\\', '/');
            if (normalized.startsWith("/") || normalized.startsWith("../") || normalized.contains("/../")
                    || "..".equals(normalized) || normalized.endsWith("/..")) {
                throw new PackException(PackException.Reason.UNSAFE_PATH,
                    "textures.ini rejeitado por conter caminho fora da pasta do pacote.");
            }
        }
    }

    public StatusSnapshot importPack(File sourceDir, File romFile) throws IOException {
        PspDiscIdentityReader.PspDiscIdentity identity = PspDiscIdentityReader.inspect(romFile);
        if (identity == null) {
            throw new PackException(PackException.Reason.INVALID_DISC_ID,
                "Não foi possível identificar o DISC_ID no PARAM.SFO desta ROM PSP.");
        }
        return importPack(sourceDir, identity.discId, identity.discVersion);
    }

    public StatusSnapshot importPack(File sourceDir, String rawDiscId, String discVersion) throws IOException {
        String discId = PspDiscIdentityReader.normalizeDiscId(rawDiscId);
        if (discId.isEmpty()) {
            throw new PackException(PackException.Reason.INVALID_DISC_ID,
                "Não foi possível identificar o DISC_ID no PARAM.SFO desta ROM PSP.");
        }
        Inspection inspection = inspectSourceFolder(sourceDir, discId);
        if (!inspection.compatible) {
            throw new PackException(PackException.Reason.INCOMPATIBLE_PACK, inspection.reason);
        }

        if (!texturesRoot.isDirectory() && !texturesRoot.mkdirs()) {
            throw new IOException("Não foi possível criar a pasta de texturas PSP.");
        }
        File activeDir = activeDirectory(discId);
        File disabledDir = disabledDirectory(discId);
        File stageDir = new File(texturesRoot, ".staging-" + discId + "-" + UUID.randomUUID());
        if (!stageDir.mkdirs()) {
            throw new IOException("Não foi possível preparar staging de texturas PSP.");
        }

        Path copySource = inspection.relativePrefix.isEmpty()
            ? sourceDir.toPath().toRealPath()
            : sourceDir.toPath().resolve(inspection.relativePrefix.substring(0, inspection.relativePrefix.length() - 1)).toRealPath();
        Path stagePath = stageDir.toPath().toRealPath();

        try {
            copyFolderSafely(copySource, stagePath);
            deleteRecursively(disabledDir);
            deleteRecursively(activeDir);
            Files.move(stagePath, activeDir.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException error) {
            deleteRecursively(stageDir);
            throw error;
        }

        PackRecord record = new PackRecord(
            discId,
            discVersion == null ? "" : discVersion,
            sourceDir.getName(),
            inspection.textureCount,
            inspection.totalBytes,
            inspection.hasTexturesIni,
            true,
            System.currentTimeMillis(),
            inspection.warnings,
            null
        );
        saveMetadata(record);
        return statusForDiscId(discId, discVersion);
    }

    public StatusSnapshot setEnabled(boolean enabled, String rawDiscId, String discVersion) throws IOException {
        String discId = PspDiscIdentityReader.normalizeDiscId(rawDiscId);
        PackRecord record = discId.isEmpty() ? null : loadMetadataQuietly(discId);
        if (discId.isEmpty() || record == null) {
            throw new PackException(PackException.Reason.NOT_FOUND,
                "Nenhum pacote de texturas importado para este jogo PSP.");
        }
        File activeDir = activeDirectory(discId);
        File disabledDir = disabledDirectory(discId);
        if (enabled) {
            if (!activeDir.exists() && disabledDir.isDirectory()) {
                if (!texturesRoot.isDirectory() && !texturesRoot.mkdirs()) {
                    throw new IOException("Não foi possível preparar pasta de texturas.");
                }
                Files.move(disabledDir.toPath(), activeDir.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            if (!activeDir.isDirectory()) {
                throw new PackException(PackException.Reason.NOT_FOUND,
                    "Arquivos do pacote não encontrados; importe novamente.");
            }
        } else {
            if (activeDir.isDirectory()) {
                File disabledParent = disabledDir.getParentFile();
                if (!disabledParent.isDirectory() && !disabledParent.mkdirs()) {
                    throw new IOException("Não foi possível preparar pasta de texturas desativadas.");
                }
                deleteRecursively(disabledDir);
                Files.move(activeDir.toPath(), disabledDir.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        record.enabled = enabled;
        saveMetadata(record);
        return statusForDiscId(discId, discVersion);
    }

    public StatusSnapshot removePack(String rawDiscId, String discVersion) throws IOException {
        String discId = PspDiscIdentityReader.normalizeDiscId(rawDiscId);
        if (discId.isEmpty()) {
            throw new PackException(PackException.Reason.INVALID_DISC_ID, "Código DISC_ID inválido.");
        }
        deleteRecursively(activeDirectory(discId));
        deleteRecursively(disabledDirectory(discId));
        File meta = metadataFile(discId);
        if (meta.exists()) meta.delete();
        return statusForDiscId(discId, discVersion);
    }

    public void recordRuntimeProof(String rawDiscId, String status, String detail) {
        String discId = PspDiscIdentityReader.normalizeDiscId(rawDiscId);
        if (discId.isEmpty()) return;
        synchronized (lock) {
            PackRecord record = loadMetadataLocked(discId);
            if (record == null) return;
            String cleanStatus = status == null ? "" : status;
            String cleanDetail = detail == null ? "" : (detail.length() > 300 ? detail.substring(0, 300) : detail);
            record.lastRuntimeProof = new RuntimeProof(cleanStatus, cleanDetail, System.currentTimeMillis());
            try {
                saveMetadataLocked(record);
            } catch (IOException ignored) {}
        }
    }

    private static void copyFolderSafely(Path sourceReal, Path stageReal) throws IOException {
        Files.walkFileTree(sourceReal, EnumSet.noneOf(FileVisitOption.class), Integer.MAX_VALUE, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(dir)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Pacote rejeitado por conter link simbólico.");
                }
                Path real = dir.toRealPath();
                if (!real.startsWith(sourceReal)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Caminho fora da pasta selecionada.");
                }
                if (!dir.equals(sourceReal)) {
                    String name = dir.getFileName().toString();
                    if (name.startsWith(".")) return FileVisitResult.SKIP_SUBTREE;
                    String rel = sourceReal.relativize(real).toString().replace('\\', '/');
                    if (!isSafeRelativePath(rel)) {
                        throw new PackException(PackException.Reason.UNSAFE_PATH,
                            "Caminho inválido durante cópia.");
                    }
                    Path dest = stageReal.resolve(rel).normalize();
                    if (!dest.startsWith(stageReal)) {
                        throw new PackException(PackException.Reason.UNSAFE_PATH,
                            "Traversal detectado no pacote.");
                    }
                    Files.createDirectories(dest);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(file)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Pacote rejeitado por conter link simbólico.");
                }
                Path real = file.toRealPath();
                if (!real.startsWith(sourceReal)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Caminho fora da pasta selecionada.");
                }
                String name = file.getFileName().toString();
                if (name.startsWith(".") || !attrs.isRegularFile()) return FileVisitResult.CONTINUE;
                String rel = sourceReal.relativize(real).toString().replace('\\', '/');
                if (!isSafeRelativePath(rel)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Traversal detectado no pacote.");
                }
                Path dest = stageReal.resolve(rel).normalize();
                if (!dest.startsWith(stageReal)) {
                    throw new PackException(PackException.Reason.UNSAFE_PATH,
                        "Traversal detectado no pacote.");
                }
                Files.createDirectories(dest.getParent());
                Files.copy(real, dest, StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    static boolean isSafeRelativePath(String rel) {
        if (rel == null || rel.isEmpty() || rel.startsWith("/") || rel.contains("\\") || rel.indexOf('\0') >= 0) {
            return false;
        }
        String[] parts = rel.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) return false;
        }
        return true;
    }

    private static String fileExtension(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        String base = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = base.lastIndexOf('.');
        return (dot < 0 || dot == base.length() - 1) ? "" : base.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static void deleteRecursively(File target) {
        if (target == null || !target.exists()) return;
        if (target.isDirectory() && !Files.isSymbolicLink(target.toPath())) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        target.delete();
    }

    private PackRecord loadMetadataQuietly(String discId) {
        synchronized (lock) {
            return loadMetadataLocked(discId);
        }
    }

    private PackRecord loadMetadataLocked(String discId) {
        File file = metadataFile(discId);
        if (!file.isFile()) return null;
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[(int) Math.min(1024 * 1024, file.length())];
            int pos = 0;
            while (pos < buf.length) {
                int n = in.read(buf, pos, buf.length - pos);
                if (n < 0) break;
                pos += n;
            }
            return deserializeMetadataJson(new String(buf, 0, pos, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return null;
        }
    }

    private void saveMetadata(PackRecord record) throws IOException {
        synchronized (lock) {
            saveMetadataLocked(record);
        }
    }

    private void saveMetadataLocked(PackRecord record) throws IOException {
        if (!metadataRoot.isDirectory() && !metadataRoot.mkdirs()) {
            throw new IOException("Não foi possível criar diretório de metadados PSP.");
        }
        File file = metadataFile(record.discId);
        File tmp = new File(metadataRoot, record.discId + ".json.tmp");
        byte[] bytes = serializeMetadataJson(record).getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes);
            out.getFD().sync();
        } catch (IOException err) {
            tmp.delete();
            throw err;
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static String serializeMetadataJson(PackRecord record) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\n");
        appendJsonString(sb, "discId", record.discId); sb.append(",\n");
        appendJsonString(sb, "discVersion", record.discVersion); sb.append(",\n");
        appendJsonString(sb, "sourceName", record.sourceName); sb.append(",\n");
        sb.append("  \"textureCount\": ").append(record.textureCount).append(",\n");
        sb.append("  \"totalBytes\": ").append(record.totalBytes).append(",\n");
        sb.append("  \"hasTexturesIni\": ").append(record.hasTexturesIni).append(",\n");
        sb.append("  \"enabled\": ").append(record.enabled).append(",\n");
        sb.append("  \"importedAtMs\": ").append(record.importedAtMs).append(",\n");
        sb.append("  \"warnings\": [");
        for (int i = 0; i < record.warnings.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append('"').append(escapeJson(record.warnings.get(i))).append('"');
        }
        sb.append("],\n");
        if (record.lastRuntimeProof != null) {
            sb.append("  \"lastRuntimeProof\": {");
            sb.append("\"status\": \"").append(escapeJson(record.lastRuntimeProof.status)).append("\", ");
            sb.append("\"detail\": \"").append(escapeJson(record.lastRuntimeProof.detail)).append("\", ");
            sb.append("\"recordedAtMs\": ").append(record.lastRuntimeProof.recordedAtMs);
            sb.append("}\n");
        } else {
            sb.append("  \"lastRuntimeProof\": null\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static void appendJsonString(StringBuilder sb, String key, String value) {
        sb.append("  \"").append(key).append("\": \"").append(escapeJson(value)).append('"');
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        return out.toString();
    }

    private static PackRecord deserializeMetadataJson(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        MiniJsonParser parser = new MiniJsonParser(json);
        Object rootObj = parser.parseValue();
        if (!(rootObj instanceof java.util.Map)) return null;
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> map = (java.util.Map<String, Object>) rootObj;

        String discId = asString(map.get("discId"));
        if (discId.isEmpty()) return null;
        String discVersion = asString(map.get("discVersion"));
        String sourceName = asString(map.get("sourceName"));
        int textureCount = (int) asLong(map.get("textureCount"));
        long totalBytes = asLong(map.get("totalBytes"));
        boolean hasTexturesIni = asBool(map.get("hasTexturesIni"));
        boolean enabled = asBool(map.get("enabled"));
        long importedAtMs = asLong(map.get("importedAtMs"));

        List<String> warnings = new ArrayList<>();
        Object warnObj = map.get("warnings");
        if (warnObj instanceof List<?>) {
            for (Object item : (List<?>) warnObj) {
                if (item != null) warnings.add(String.valueOf(item));
            }
        }

        RuntimeProof proof = null;
        Object proofObj = map.get("lastRuntimeProof");
        if (proofObj instanceof java.util.Map) {
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> pm = (java.util.Map<String, Object>) proofObj;
            proof = new RuntimeProof(
                asString(pm.get("status")),
                asString(pm.get("detail")),
                asLong(pm.get("recordedAtMs"))
            );
        }

        return new PackRecord(discId, discVersion, sourceName, textureCount, totalBytes,
            hasTexturesIni, enabled, importedAtMs, warnings, proof);
    }

    private static String asString(Object o) { return o == null ? "" : String.valueOf(o); }
    private static long asLong(Object o) { return o instanceof Number ? ((Number) o).longValue() : 0L; }
    private static boolean asBool(Object o) { return Boolean.TRUE.equals(o); }

    private static final class MiniJsonParser {
        private final String s;
        private int pos;

        MiniJsonParser(String s) {
            this.s = s;
        }

        Object parseValue() {
            skipWs();
            if (pos >= s.length()) return null;
            char c = s.charAt(pos);
            if (c == '{') return parseObject();
            if (c == '[') return parseArray();
            if (c == '"') return parseString();
            if (c == 't' && s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (c == 'f' && s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            if (c == 'n' && s.startsWith("null", pos)) { pos += 4; return null; }
            return parseNumber();
        }

        private java.util.Map<String, Object> parseObject() {
            java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
            pos++; // '{'
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') { pos++; return map; }
            while (pos < s.length()) {
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != '"') break;
                String key = parseString();
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ':') pos++;
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == '}') { pos++; break; }
                break;
            }
            return map;
        }

        private List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            pos++; // '['
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') { pos++; return list; }
            while (pos < s.length()) {
                list.add(parseValue());
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == ']') { pos++; break; }
                break;
            }
            return list;
        }

        private String parseString() {
            pos++; // '"'
            StringBuilder out = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return out.toString();
                if (c == '\\' && pos < s.length()) {
                    char esc = s.charAt(pos++);
                    switch (esc) {
                        case '"': out.append('"'); break;
                        case '\\': out.append('\\'); break;
                        case '/': out.append('/'); break;
                        case 'b': out.append('\b'); break;
                        case 'f': out.append('\f'); break;
                        case 'n': out.append('\n'); break;
                        case 'r': out.append('\r'); break;
                        case 't': out.append('\t'); break;
                        case 'u':
                            if (pos + 4 <= s.length()) {
                                out.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                                pos += 4;
                            }
                            break;
                        default: out.append(esc); break;
                    }
                } else {
                    out.append(c);
                }
            }
            return out.toString();
        }

        private Number parseNumber() {
            int start = pos;
            if (pos < s.length() && s.charAt(pos) == '-') pos++;
            while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            if (pos == start) return 0L;
            return Long.parseLong(s.substring(start, pos));
        }

        private void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
        }
    }
}
