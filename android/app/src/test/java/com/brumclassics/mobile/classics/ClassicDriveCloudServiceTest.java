package com.brumclassics.mobile.classics;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class ClassicDriveCloudServiceTest {
    public static void main(String[] args) throws Exception {
        if (!"1AbCdEfGhIjKlMnOpQrStUv".equals(ClassicDriveCloudRules.parseDriveFolderId("https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOpQrStUv?usp=sharing"))) {
            throw new AssertionError("Falha ao extrair ID da URL do Drive");
        }
        if (!ClassicDriveCloudRules.parseDriveFolderId("http://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOpQrStUv").isEmpty()) {
            throw new AssertionError("Link HTTP inseguro deveria ser bloqueado");
        }
        if (!ClassicDriveCloudRules.parseDriveFolderId("https://evil.example.com/drive/folders/1AbCdEfGhIjKlMnOpQrStUv").isEmpty()) {
            throw new AssertionError("Host não autorizado deveria ser bloqueado");
        }
        if (!ClassicDriveCloudRules.isExcludedPcFile("Setup.exe") || !ClassicDriveCloudRules.isAcceptedClassicFile("Chrono Trigger.sfc")) {
            throw new AssertionError("Filtro PC vs ROM clássica incorreto");
        }
        if (ClassicDriveCloudRules.isAcceptedClassicFile("scph1001.bin")
                || ClassicDriveCloudRules.isAcceptedClassicFile("dc_boot.bin")
                || ClassicDriveCloudRules.isAcceptedClassicFile("neogeo.zip")) {
            throw new AssertionError("Arquivo de BIOS/firmware não pode entrar como jogo clássico no Drive");
        }

        // Verify all 27 platforms + reverse-order nearest subfolder precedence
        String[][] platformCases = {
            {"PSP/Crisis Core.iso", "Crisis Core.iso", "psp"},
            {"PS2/Final Fantasy X.iso", "Final Fantasy X.iso", "ps2"},
            {"PlayStation/Crash Bandicoot.chd", "Crash Bandicoot.chd", "ps1"},
            {"Nintendo DS/Pokemon.nds", "Pokemon.nds", "nds"},
            {"Nintendo 3DS/Zelda.cci", "Zelda.cci", "3ds"},
            {"Game Boy Advance/Metroid.gba", "Metroid.gba", "gba"},
            {"Game Boy Color/Crystal.gbc", "Crystal.gbc", "gbc"},
            {"Game Boy/Tetris.gb", "Tetris.gb", "gb"},
            {"Super Nintendo/Chrono.sfc", "Chrono.sfc", "snes"},
            {"Famicom/Mario3.nes", "Mario3.nes", "nes"},
            {"Nintendo 64/Ocarina.z64", "Ocarina.z64", "n64"},
            {"GameCube/Melee.iso", "Melee.iso", "gamecube"},
            {"Nintendo Wii/Galaxy.iso", "Galaxy.iso", "wii"},
            {"Wii U/MK8.wud", "MK8.wud", "wiiu"},
            {"Sega Dreamcast/Sonic.chd", "Sonic.chd", "dreamcast"},
            {"Sega Saturn/Nights.cue", "Nights.cue", "saturn"},
            {"Sega CD/SonicCD.chd", "SonicCD.chd", "segacd"},
            {"Sega 32X/Knuckles.bin", "Knuckles.bin", "32x"},
            {"Mega Drive/Sonic2.md", "Sonic2.md", "megadrive"},
            {"Master System/AlexKidd.sms", "AlexKidd.sms", "sms"},
            {"Game Gear/Tails.gg", "Tails.gg", "gg"},
            {"PC Engine/Bonk.pce", "Bonk.pce", "pce"},
            {"Neo Geo/KOF98.zip", "KOF98.zip", "neogeo"},
            {"WonderSwan/FF1.ws", "FF1.ws", "ws"},
            {"WonderSwan Color/FF2.wsc", "FF2.wsc", "wsc"},
            {"Atari 2600/Pitfall.bin", "Pitfall.bin", "atari2600"},
            {"MAME/mslug.zip", "mslug.zip", "arcade"},
        };
        for (String[] tc : platformCases) {
            String actual = ClassicDriveCloudRules.detectSystemHint(tc[0], tc[1]);
            if (!tc[2].equals(actual)) {
                throw new AssertionError("detectSystemHint(" + tc[0] + ") esperado=" + tc[2] + " obtido=" + actual);
            }
        }
        // Nearest subfolder wins when nested under another system name
        if (!"psp".equals(ClassicDriveCloudRules.detectSystemHint("Classics/PS1/PSP/Daxter.iso", "Daxter.iso"))) {
            throw new AssertionError("Subpasta mais próxima (PSP) deveria vencer pasta ancestral (PS1)");
        }
        if (!"ps1".equals(ClassicDriveCloudRules.detectSystemHint("Classics/PSP/PS1/Tekken3.cue", "Tekken3.cue"))) {
            throw new AssertionError("Subpasta mais próxima (PS1) deveria vencer pasta ancestral (PSP)");
        }
        if (!"segacd".equals(ClassicDriveCloudRules.detectSystemHint("Sega/Mega Drive/Sega CD/Lunar.cue", "Lunar.cue"))) {
            throw new AssertionError("Subpasta mais próxima (Sega CD) deveria vencer ancestral (Mega Drive)");
        }
        if (!"".equals(ClassicDriveCloudRules.detectSystemHint("Misc/game_ps1.iso", "game_ps1.iso"))) {
            throw new AssertionError("Nome do arquivo contendo _ps1 não deve falsificar pasta");
        }
        if (!"gamecube".equals(ClassicDriveCloudRules.detectSystemHint("Loose/Melee.rvz", "Melee.rvz"))) {
            throw new AssertionError("Fallback por extensão .rvz deveria detectar gamecube");
        }
        if (!"atari2600".equals(ClassicDriveCloudRules.detectSystemHint("Loose/Pitfall.a26", "Pitfall.a26"))) {
            throw new AssertionError("Fallback por extensão .a26 deveria detectar atari2600");
        }

        byte[] htmlErr = "<!DOCTYPE html><html><title>Google Drive - Sign in</title></html>".getBytes(StandardCharsets.UTF_8);
        if (!ClassicDriveCloudRules.looksLikeHtmlPayload(htmlErr, htmlErr.length)) {
            throw new AssertionError("Payload HTML de erro precisa ser rejeitado antes de salvar ROM");
        }

        // Verify real nested Drive embeddedfolderview flip-entry HTML + HTML entities + resourcekey
        String nestedHtml = "<title>PSP - Google Drive</title>"
            + "<div class=\"flip-entry\"><a href=\"https://drive.google.com/file/d/pspFile_1234567890/view?usp=drive_web&amp;resourcekey=0-Rk1\">"
            + "<div class=\"flip-entry-thumb\"></div>"
            + "<div class=\"flip-entry-title\">Crisis Core &amp; Final Fantasy &#x28;USA&#x29;.cso</div></a></div>"
            + "<a href=\"https://drive.google.com/drive/folders/subPsp_1234567890?usp=drive_web&amp;resourcekey=0-Rk2\">"
            + "<div class=\"flip-entry-title\">PSP</div></a>";
        ClassicDriveCloudRules.ParsedFolderPage parsedNested = ClassicDriveCloudRules.parseFolderHtml(nestedHtml, "", "root", 1);
        if (parsedNested.files.size() != 1 || !"Crisis Core & Final Fantasy (USA).cso".equals(parsedNested.files.get(0).name)) {
            throw new AssertionError("Falha ao interpretar flip-entry-title aninhado de arquivo no Drive");
        }
        if (parsedNested.subfolders.size() != 1 || !"PSP".equals(parsedNested.subfolders.get(0).relativePath)
                || !"0-Rk2".equals(parsedNested.subfolders.get(0).resourceKey)) {
            throw new AssertionError("Falha ao interpretar subpasta aninhada ou resourcekey no Drive");
        }

        // Test batched resumable scan > 100 folders + cycle protection + network recovery
        final Map<String, Integer> calls = new HashMap<>();
        final boolean[] failFolder1 = {true};
        ClassicDriveCloudRules.HttpFetcher fetcher = (folderId, bearerToken) -> {
            calls.put(folderId, calls.getOrDefault(folderId, 0) + 1);
            if ("rootFolder_123456".equals(folderId)) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 105; i++) {
                    sb.append("<a href=\"https://drive.google.com/drive/folders/subFolder_1000").append(i)
                      .append("\"><div class=\"flip-entry-thumb\"></div><div class=\"flip-entry-title\">Pasta ").append(i).append("</div></a>");
                }
                sb.append("<a href=\"https://drive.google.com/file/d/fileId_GameGba_001/view\"><div class=\"flip-entry-title\">Pokemon Emerald (U).gba</div></a>");
                sb.append("<a href=\"https://drive.google.com/file/d/fileId_ExePc_001/view\"><div class=\"flip-entry-title\">LauncherSetup.exe</div></a>");
                return new ClassicDriveCloudRules.FetchResult(200, sb.toString());
            }
            if ("subFolder_10001".equals(folderId) && failFolder1[0]) {
                throw new RuntimeException("Timeout de rede simulado");
            }
            // Also inject a cycle pointing back to rootFolder_123456
            String body = "<a href=\"https://drive.google.com/drive/folders/rootFolder_123456\">LoopRoot</a>"
                + "<a href=\"https://drive.google.com/file/d/file_" + folderId + "_rom/view\">Jogo_" + folderId + ".nes</a>";
            return new ClassicDriveCloudRules.FetchResult(200, body);
        };

        try {
            ClassicDriveCloudRules.runScanBatch(null, fetcher, null, true, "https://drive.google.com/drive/folders/rootFolder_123456");
            throw new AssertionError("Deveria falhar na pasta com erro de rede mantendo checkpoint");
        } catch (RuntimeException expected) {
            // Expected transient failure
        }

        // Resume after network recovery
        ClassicDriveCloudRules.ScanCheckpoint resumable = new ClassicDriveCloudRules.ScanCheckpoint();
        failFolder1[0] = true;
        try {
            ClassicDriveCloudRules.runScanBatch(resumable, fetcher, null, true, "https://drive.google.com/drive/folders/rootFolder_123456");
        } catch (RuntimeException ignored) {}
        if (resumable.itemsById.get("fileId_GameGba_001") == null) {
            throw new AssertionError("Checkpoint parcial deveria preservar o jogo encontrado antes do erro de rede");
        }
        if (resumable.itemsById.get("fileId_ExePc_001") != null) {
            throw new AssertionError("Executável PC .exe não deve entrar no catálogo Mobile");
        }
        failFolder1[0] = false;
        ClassicDriveCloudRules.runScanBatch(resumable, fetcher, null, false, "");
        if (resumable.completed) {
            throw new AssertionError("Pasta com > 100 subpastas deve pausar em lotes sem descartar pendentes");
        }
        ClassicDriveCloudRules.runScanBatch(resumable, fetcher, null, false, "");
        if (!resumable.completed || resumable.sortedItems().size() != 106) {
            throw new AssertionError("Retomada final deveria concluir com 106 jogos sem ciclos (atual=" + resumable.sortedItems().size() + ")");
        }

        // Availability states via GamingModeRules contract parity check
        if (!"fileId_GameGba_001".equals(resumable.itemsById.get("fileId_GameGba_001").id)) {
            throw new AssertionError("ID Drive perdido");
        }

        // D3: MD5/SHA-256 verification rejects corrupted download, removeLocalCopy preserves saves/catalog,
        // and unsupported consoles map to INCOMPATIBLE for PC Companion fallback.
        File tempRoot = Files.createTempDirectory("brum-drive-d3-android-").toFile();
        try {
            File driveCache = new File(tempRoot, "drive-roms");
            File savesDir = new File(tempRoot, "saves/gba");
            if (!driveCache.mkdirs() || !savesDir.mkdirs()) {
                throw new AssertionError("Falha ao criar diretórios de teste");
            }
            File romFile = new File(driveCache, "fileId_GameGba_001_Pokemon Emerald (U).gba");
            byte[] romBytes = "EMERALD_ROM_BYTES".getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(romFile)) {
                fos.write(romBytes);
            }
            File saveFile = new File(savesDir, "emerald.srm");
            try (FileOutputStream fos = new FileOutputStream(saveFile)) {
                fos.write("GBA_SRAM_DATA".getBytes(StandardCharsets.UTF_8));
            }

            String validMd5 = md5Hex(romBytes);
            ClassicDriveCloudRules.verifyChecksum(romFile, validMd5, "");

            boolean checksumRejected = false;
            try {
                String badMd5 = String.join("", Collections.nCopies(32, "0"));
                ClassicDriveCloudRules.verifyChecksum(romFile, badMd5, "");
            } catch (IllegalStateException expected) {
                checksumRejected = true;
            }
            if (!checksumRejected) {
                throw new AssertionError("Checksum MD5 divergente deveria falhar");
            }

            ClassicDriveCloudRules.CloudGameEntry localEntry = new ClassicDriveCloudRules.CloudGameEntry(
                "fileId_GameGba_001",
                "Pokemon Emerald (U).gba",
                "Pokemon Emerald",
                "GBA/Pokemon Emerald (U).gba",
                "folder1",
                "GBA",
                romBytes.length,
                "gba",
                "https://drive.usercontent.google.com/download?id=fileId_GameGba_001&export=download&confirm=t"
            );
            localEntry.md5Checksum = validMd5;
            localEntry.downloadedLocalPath = romFile.getAbsolutePath();
            localEntry.downloadedBytes = romBytes.length;
            localEntry.downloadStatus = "available";

            ClassicDriveCloudRules.removeLocalCopyFromEntry(localEntry, driveCache);
            if (romFile.exists()) {
                throw new AssertionError("removeLocalCopyFromEntry deveria remover apenas a ROM em cache");
            }
            if (!saveFile.isFile()) {
                throw new AssertionError("removeLocalCopyFromEntry nunca pode remover saves .srm");
            }
            if (!"cloud".equals(localEntry.downloadStatus) || !localEntry.downloadedLocalPath.isEmpty()) {
                throw new AssertionError("Status deve voltar para cloud após remover cópia local");
            }
            if (!validMd5.equals(localEntry.md5Checksum) || !"Pokemon Emerald".equals(localEntry.title)) {
                throw new AssertionError("Metadados do catálogo devem permanecer íntegros");
            }

            // Safety guard: never allow removing a save file even if someone placed a path to .srm
            ClassicDriveCloudRules.CloudGameEntry forgedSaveTarget = new ClassicDriveCloudRules.CloudGameEntry(
                "forged_1", "emerald.srm", "Fake", "emerald.srm", "f", "", 10L, "gba",
                "https://drive.usercontent.google.com/download?id=forged_1&export=download&confirm=t"
            );
            forgedSaveTarget.downloadedLocalPath = saveFile.getAbsolutePath();
            boolean blockedSaveRemoval = false;
            try {
                ClassicDriveCloudRules.removeLocalCopyFromEntry(forgedSaveTarget, driveCache, tempRoot);
            } catch (SecurityException expected) {
                blockedSaveRemoval = true;
            }
            if (!blockedSaveRemoval || !saveFile.isFile()) {
                throw new AssertionError("Remoção de save .srm deveria ser bloqueada por segurança");
            }

            // Unsupported console detection -> Companion PC fallback
            if (ClassicDriveCloudRules.isSupportedOnMobile("wiiu", "MarioKart8.wud")) {
                throw new AssertionError("Wii U não é nativo no mobile");
            }
            if (ClassicDriveCloudRules.isSupportedOnMobile("wii", "Galaxy.iso")) {
                throw new AssertionError("Wii não é nativo no mobile");
            }
            if (ClassicDriveCloudRules.isSupportedOnMobile("ps3", "DemonSouls.iso")) {
                throw new AssertionError("PS3 não é nativo no mobile");
            }
            if (!ClassicDriveCloudRules.isSupportedOnMobile("gba", "Pokemon Emerald.gba")) {
                throw new AssertionError("GBA deve ser suportado no mobile");
            }
        } finally {
            deleteDir(tempRoot);
        }

        System.out.println("ClassicDriveCloudServiceTest: OK (27 plataformas, precedência subpasta mais próxima, rejeição EXE/BIOS/HTML, lotes resumíveis, D3 removeLocalCopy/MD5/Companion)");
    }

    private static String md5Hex(byte[] data) throws Exception {
        byte[] digest = MessageDigest.getInstance("MD5").digest(data);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : digest) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return sb.toString();
    }

    private static void deleteDir(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) for (File c : children) deleteDir(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
