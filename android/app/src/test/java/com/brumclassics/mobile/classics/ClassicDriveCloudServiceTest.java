package com.brumclassics.mobile.classics;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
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
        System.out.println("ClassicDriveCloudServiceTest: OK (27 plataformas, precedência subpasta mais próxima, rejeição EXE/BIOS/HTML, lotes resumíveis)");
    }
}
