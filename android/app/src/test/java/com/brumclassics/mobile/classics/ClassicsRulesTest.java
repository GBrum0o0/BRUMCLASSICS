package com.brumclassics.mobile.classics;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class ClassicsRulesTest {
    public static void main(String[] args) throws Exception {
        if (!ClassicsRules.accepts("Chrono Trigger (USA).sfc")) throw new AssertionError("Extensão válida recusada");
        if (ClassicsRules.accepts("save.srm")) throw new AssertionError("Save aceito como ROM");
        if (!"Chrono Trigger".equals(ClassicsRules.cleanTitle("001 - Chrono_Trigger (USA) [!].sfc"))) throw new AssertionError("Título não foi limpo");
        if (!"pokemon versao".equals(ClassicsRules.normalizedTitle("Pokémon_Versão.gba"))) throw new AssertionError("Título não foi normalizado");
        if (ClassicsRules.parseRuntimeSeconds("{\"runtime\":\"12:34:56\"}") != 45_296L) throw new AssertionError("Runtime incorreto");
        if (!"Jogo.lrtl".equals(ClassicsRules.runtimeLogName("Jogo.gba"))) throw new AssertionError("Nome do log incorreto");
        java.util.List<String> art = java.util.Arrays.asList("Named_Boxarts/Chrono Trigger (Japan).png", "Named_Boxarts/Chrono Trigger (USA).png");
        if (!"Named_Boxarts/Chrono Trigger (USA).png".equals(ClassicsRules.matchArtwork("Chrono Trigger (USA).sfc", art))) throw new AssertionError("Capa regional incorreta");

        byte[] rom = new byte[512]; rom[0xB2] = (byte) 0x96;
        EmulationIdentity first = EmulationIdentity.inspect(new ByteArrayInputStream(rom), "renamed.gb");
        EmulationIdentity second = EmulationIdentity.inspect(new ByteArrayInputStream(rom), "another.gba");
        if (!"gba".equals(first.systemId) || !"header".equals(first.detectionSource)) throw new AssertionError("Cabeçalho GBA não detectado");
        if (!first.canonicalGameId().equals(second.canonicalGameId())) throw new AssertionError("ID mudou após renomear a ROM");

        String portableHash = first.contentSha256;
        if (!EmulationIdentity.portableGameId("smc", portableHash).equals(EmulationIdentity.portableGameId("sfc", portableHash))) throw new AssertionError("SNES tem IDs divergentes entre plataformas");
        if (!EmulationIdentity.portableGameId("gen", portableHash).equals(EmulationIdentity.portableGameId("md", portableHash))) throw new AssertionError("Mega Drive tem IDs divergentes entre plataformas");
        if (!EmulationIdentity.portableGameId("v64", portableHash).equals(EmulationIdentity.portableGameId("n64", portableHash))) throw new AssertionError("N64 tem IDs divergentes entre plataformas");
        if (!EmulationIdentity.portableGameId("ps1", portableHash).equals(EmulationIdentity.portableGameId("psx", portableHash))) throw new AssertionError("PS1 tem IDs divergentes entre plataformas");
        if (!EmulationIdentity.portableGameId("a26", portableHash).equals(EmulationIdentity.portableGameId("atari2600", portableHash))) throw new AssertionError("Atari 2600 tem IDs divergentes entre plataformas");
        if (EmulationIdentity.portableGameId("smc", portableHash).equals("classic:smc:sha256:" + portableHash)) throw new AssertionError("ID de transporte não foi normalizado");
        try { EmulationIdentity.portableGameId("sfc", "invalid"); throw new AssertionError("Hash inválido aceito"); }
        catch (IllegalArgumentException expected) { }

        if (!"mgba".equals(CoreRegistry.retroArchCore(first.systemId, "renamed.gb"))) throw new AssertionError("Core incorreto");
        if (!CoreRegistry.supportsIntegrated("gba", "renamed.gba")) throw new AssertionError("GBA deveria usar o BRUM Core");
        if (!"libmgba_libretro.so".equals(CoreRegistry.integratedCore("gba", "renamed.gba").androidLibraryName)) throw new AssertionError("Biblioteca integrada incorreta");
        if (!CoreRegistry.supportsIntegrated("nds", "game.nds")) throw new AssertionError("Nintendo DS deveria usar o BRUM Core");
        if (!"libskyemu_libretro.so".equals(CoreRegistry.integratedCore("nds", "game.nds").androidLibraryName)) throw new AssertionError("Biblioteca SkyEmu incorreta");

        byte[] ps2 = new byte[4096]; System.arraycopy("BOOT2".getBytes(StandardCharsets.US_ASCII), 0, ps2, 1024, 5);
        EmulationIdentity ps2Identity = EmulationIdentity.inspect(new ByteArrayInputStream(ps2), "game.iso");
        if (!"ps2".equals(ps2Identity.systemId)) throw new AssertionError("Imagem de PS2 não detectada pelo conteúdo");
        if (!CoreRegistry.supportsIntegrated("ps2", "game.iso")) throw new AssertionError("PS2 deveria usar Play! no Android");
        if (!"play_libretro_android.so".equals(CoreRegistry.integratedCore("ps2", "game.iso").androidLibraryName)) throw new AssertionError("Biblioteca Play! incorreta");
        if (CoreRegistry.integratedCore("", "ambiguous.iso") != null) throw new AssertionError("ISO ambígua não pode ser classificada apenas pela extensão");

        byte[] pspIso = new byte[4096];
        System.arraycopy("PSP_GAME".getBytes(StandardCharsets.US_ASCII), 0, pspIso, 100, 8);
        if (!"psp".equals(EmulationIdentity.inspect(new ByteArrayInputStream(pspIso), "game.iso").systemId)) throw new AssertionError("ISO PSP não detectada");
        byte[] pspPvdIso = new byte[0x8020];
        System.arraycopy("PSP GAME".getBytes(StandardCharsets.US_ASCII), 0, pspPvdIso, 0x8008, 8);
        if (!"psp".equals(EmulationIdentity.inspect(new ByteArrayInputStream(pspPvdIso), "loose.iso").systemId)) throw new AssertionError("ISO PVD PSP não detectada");
        if (!"psp".equals(EmulationIdentity.detectSystemFromStream(new ByteArrayInputStream(pspPvdIso), "loose.iso"))) throw new AssertionError("Stream ISO PVD PSP não detectado");
        if (!"psp".equals(EmulationIdentity.inspect(new ByteArrayInputStream(new byte[] {67, 73, 83, 79}), "game.cso").systemId)) throw new AssertionError("CSO PSP não detectado");

        byte[] pspPbp = new byte[64];
        pspPbp[0] = 0; pspPbp[1] = 'P'; pspPbp[2] = 'B'; pspPbp[3] = 'P';
        pspPbp[0x20] = 40; pspPbp[0x24] = 56;
        pspPbp[40] = 0x7E; pspPbp[41] = 'P'; pspPbp[42] = 'S'; pspPbp[43] = 'P';
        if (!"psp".equals(EmulationIdentity.inspect(new ByteArrayInputStream(pspPbp), "homebrew.pbp").systemId)) throw new AssertionError("PBP ~PSP não detectado");
        pspPbp[40] = 0x7F; pspPbp[41] = 'E'; pspPbp[42] = 'L'; pspPbp[43] = 'F';
        if (!"psp".equals(EmulationIdentity.detectSystemFromStream(new ByteArrayInputStream(pspPbp), "homebrew.pbp"))) throw new AssertionError("PBP ELF não detectado");

        byte[] ps1Pbp = new byte[80];
        ps1Pbp[0] = 0; ps1Pbp[1] = 'P'; ps1Pbp[2] = 'B'; ps1Pbp[3] = 'P';
        ps1Pbp[0x20] = 40; ps1Pbp[0x24] = 48;
        ps1Pbp[40] = 0x7E; ps1Pbp[41] = 'P'; ps1Pbp[42] = 'S'; ps1Pbp[43] = 'P';
        System.arraycopy("PSISOIMG".getBytes(StandardCharsets.US_ASCII), 0, ps1Pbp, 48, 8);
        if ("psp".equals(EmulationIdentity.detectSystemFromStream(new ByteArrayInputStream(ps1Pbp), "ps1.pbp"))) throw new AssertionError("PBP PS1 não deve ser classificado como PSP");
        if (!"ps1".equals(EmulationIdentity.detectSystemFromStream(new ByteArrayInputStream(ps1Pbp), "ps1.pbp"))) throw new AssertionError("PBP PS1 deveria detectar ps1");
        if (!"psp".equals(EmulationIdentity.inspect(new ByteArrayInputStream(new byte[] {0, 80, 66, 80}), "PSP/game.pbp").systemId)) throw new AssertionError("PBP na pasta PSP não detectado");
        try { EmulationIdentity.inspect(new ByteArrayInputStream(new byte[] {0, 80, 66, 80}), "ambiguous.pbp"); throw new AssertionError("PBP ambíguo aceito"); }
        catch (IllegalArgumentException expected) { }

        if (!"ppsspp_libretro_android.so".equals(CoreRegistry.integratedCore("psp", "game.iso").androidLibraryName)) throw new AssertionError("PSP não usa PPSSPP integrado");
        if (!"ppsspp_libretro_android.so".equals(CoreRegistry.integratedCore("", "PSP/game.iso").androidLibraryName)) throw new AssertionError("ISO na pasta PSP não usa PPSSPP integrado");
        if (!"ppsspp_libretro_android.so".equals(CoreRegistry.integratedCore("", "PlayStation Portable/game.iso").androidLibraryName)) throw new AssertionError("ISO em PlayStation Portable não usa PPSSPP");
        if (!"ppsspp_libretro_android.so".equals(CoreRegistry.integratedCore("", "Sony PSP/EBOOT.PBP").androidLibraryName)) throw new AssertionError("PBP em Sony PSP não usa PPSSPP");
        if (!"ppsspp_libretro_android.so".equals(CoreRegistry.integratedCore("", "PSP/EBOOT.PBP").androidLibraryName)) throw new AssertionError("PBP na pasta PSP não usa PPSSPP integrado");
        if (CoreRegistry.integratedCore("", "ambiguous.pbp") != null) throw new AssertionError("PBP ambíguo não pode ser classificado apenas pela extensão");

        EmulationIdentity neoGeo = EmulationIdentity.inspect(new ByteArrayInputStream(new byte[] {1, 2, 3}), "game.neo");
        if (!"neogeo".equals(neoGeo.systemId) || !CoreRegistry.supportsIntegrated("neogeo", "game.neo")) throw new AssertionError("Neo Geo deveria usar Geolith");
        if (!"libgeolith_libretro.so".equals(CoreRegistry.integratedCore("neogeo", "game.neo").androidLibraryName)) throw new AssertionError("Biblioteca Geolith incorreta");
        if (!"libgearsystem_libretro.so".equals(CoreRegistry.integratedCore("sms", "game.sms").androidLibraryName)) throw new AssertionError("Master System deveria usar Gearsystem");
        if (!"libgearsystem_libretro.so".equals(CoreRegistry.integratedCore("gg", "game.gg").androidLibraryName)) throw new AssertionError("Game Gear deveria usar Gearsystem");
        if (!"libnestopia_libretro.so".equals(CoreRegistry.integratedCore("nes", "game.nes").androidLibraryName)) throw new AssertionError("NES deveria usar Nestopia UE");
        if (!"libmednafen_pce_fast_libretro.so".equals(CoreRegistry.integratedCore("pce", "game.pce").androidLibraryName)) throw new AssertionError("PC Engine deveria usar Beetle PCE Fast");
        if (!"libbsnes_mercury_performance_libretro.so".equals(CoreRegistry.integratedCore("sfc", "game.sfc").androidLibraryName)) throw new AssertionError("SNES deveria usar bsnes-mercury Performance");
        if (!CoreRegistry.supportsIntegrated("smc", "game.smc")) throw new AssertionError("Super Famicom .smc deveria usar o BRUM Core");
        if (!"libmednafen_wswan_libretro.so".equals(CoreRegistry.integratedCore("wsc", "game.wsc").androidLibraryName)) throw new AssertionError("WonderSwan Color deveria usar Beetle WonderSwan");
        if (com.brumclassics.mobile.emulation.RetroAchievementsConsole.idForSystem("ws") != 53) throw new AssertionError("Console RA do WonderSwan incorreto");

        // Verify all 19 integrated cores and the 8 newly added Wave 3A cores
        List<CoreRegistry.Descriptor> allCores = CoreRegistry.integratedCores();
        if (allCores.size() != 19) throw new AssertionError("Total de núcleos integrados deveria ser 19 (atual=" + allCores.size() + ")");
        assertCore(CoreRegistry.integratedCore("n64", "mario.z64"), "mupen64plus-next", "12edd2c74a517ff86dfa8cfc71ad75e4c10486d5", "GPL-2.0-or-later", "libmupen64plus_next_libretro.so");
        assertCore(CoreRegistry.integratedCore("ps1", "crash.cue"), "beetle-psx", "5ec9909f2654fb2041315a13fac0b704c5065c0e", "GPL-2.0-or-later", "libmednafen_psx_libretro.so");
        assertCore(CoreRegistry.integratedCore("psx", "crash.chd"), "beetle-psx", "5ec9909f2654fb2041315a13fac0b704c5065c0e", "GPL-2.0-or-later", "libmednafen_psx_libretro.so");
        assertCore(CoreRegistry.integratedCore("saturn", "nights.chd"), "beetle-saturn", "65f05fa66f83e65e33be83aa433d883b4fd9509a", "GPL-2.0-or-later", "libmednafen_saturn_libretro.so");
        assertCore(CoreRegistry.integratedCore("atari2600", "pitfall.a26"), "stella2014", "7d1361e407e63f29e52892655069e5fb4096e691", "GPL-2.0-or-later", "libstella2014_libretro.so");
        assertCore(CoreRegistry.integratedCore("md", "sonic.md"), "blastem", "1e0de94dc7e669c0925a22c0fccf6cdc837af0a0", "GPL-3.0-or-later", "libblastem_libretro.so");
        assertCore(CoreRegistry.integratedCore("segacd", "sonic.cue"), "blastem", "1e0de94dc7e669c0925a22c0fccf6cdc837af0a0", "GPL-3.0-or-later", "libblastem_libretro.so");
        assertCore(CoreRegistry.integratedCore("32x", "knuckles.32x"), "blastem", "1e0de94dc7e669c0925a22c0fccf6cdc837af0a0", "GPL-3.0-or-later", "libblastem_libretro.so");
        assertCore(CoreRegistry.integratedCore("dreamcast", "crazy.gdi"), "flycast", "59ed35a7ea7c1940d4c8ac221a662d0e6d6dc9ea", "GPL-2.0-or-later", "libflycast_libretro.so");
        assertCore(CoreRegistry.integratedCore("gamecube", "melee.rvz"), "dolphin", "4d23cf151640eb810cb1b8e9d9fc922cf59c0b87", "GPL-2.0-or-later", "libdolphin_libretro.so");
        assertCore(CoreRegistry.integratedCore("arcade", "mslug.zip"), "mame2016", "ae07c2f88ff2482ba9f50ffc8c9e7e6fbfe97d0a", "GPL-2.0-or-later", "libmamearcade2016_libretro.so");
        if (!"libmednafen_psx_libretro.so".equals(CoreRegistry.integratedCore("", "PS1/Crash.cue").androidLibraryName)) throw new AssertionError("Pasta PS1 deveria rotear para Beetle PSX");
        if (!"libmednafen_saturn_libretro.so".equals(CoreRegistry.integratedCore("", "Saturn/Nights.chd").androidLibraryName)) throw new AssertionError("Pasta Saturn deveria rotear para Beetle Saturn");
        if (!"libmamearcade2016_libretro.so".equals(CoreRegistry.integratedCore("", "Arcade/mslug.zip").androidLibraryName)) throw new AssertionError("Pasta Arcade deveria rotear para MAME 2016");
        if (CoreRegistry.integratedCore("", "ambiguous.zip") != null) throw new AssertionError("ZIP ambíguo na raiz não pode assumir Arcade");

        // Verify GameCube disc magic + new extensions + BIOS/firmware filtering (zero false positives)
        byte[] gcIso = new byte[64];
        gcIso[0x1C] = (byte) 0xC2; gcIso[0x1D] = 0x33; gcIso[0x1E] = (byte) 0x9F; gcIso[0x1F] = 0x3D;
        EmulationIdentity gcIdentity = EmulationIdentity.inspect(new ByteArrayInputStream(gcIso), "game.iso");
        if (!"gamecube".equals(gcIdentity.systemId) || !"header".equals(gcIdentity.detectionSource)) throw new AssertionError("Magic GameCube não detectado");
        if (!"dreamcast".equals(EmulationIdentity.inspect(new ByteArrayInputStream(new byte[]{1, 2, 3}), "game.cdi").systemId)) throw new AssertionError("CDI Dreamcast não detectado");
        if (!"atari2600".equals(EmulationIdentity.inspect(new ByteArrayInputStream(new byte[]{1, 2, 3}), "pitfall.a26").systemId)) throw new AssertionError("A26 Atari 2600 não detectado");
        if (!"32x".equals(EmulationIdentity.inspect(new ByteArrayInputStream(new byte[]{1, 2, 3}), "chaotix.32x").systemId)) throw new AssertionError("32X não detectado");
        if (!"md".equals(EmulationIdentity.inspect(new ByteArrayInputStream(new byte[]{1, 2, 3}), "sonic.smd").systemId)) throw new AssertionError("SMD Mega Drive não detectado");
        if (!"3ds".equals(EmulationIdentity.inspect(new ByteArrayInputStream(new byte[]{1, 2, 3}), "homebrew.z3dsx").systemId)) throw new AssertionError("Z3DSX 3DS não detectado");
        if (!"arcade".equals(EmulationIdentity.inspect(new ByteArrayInputStream(new byte[]{1, 2, 3}), "Arcade/mslug.zip").systemId)) throw new AssertionError("Arcade ZIP na pasta Arcade não detectado");

        for (String bios : new String[] {
            "scph1001.bin", "PS1/scph5501.bin", "dc_boot.bin", "dc_flash.bin",
            "bios_cd_u.bin", "32x_g_bios.bin", "mpr-17933.bin", "sega_101.bin",
            "neogeo.zip", "aes_keys.txt", "seeddb.bin"
        }) {
            if (!ClassicsRules.isFirmwareOrBiosFile(bios)) throw new AssertionError("BIOS não reconhecida: " + bios);
            if (ClassicsRules.accepts(bios)) throw new AssertionError("BIOS não pode ser aceita como ROM: " + bios);
        }
        if (!ClassicsRules.accepts("Game (USA).bin")) throw new AssertionError("ROM .bin comum deveria ser aceita");
        if (!"bios_CD_E.bin".equals(ClassicsRules.canonicalFirmwareFilename("bios_cd_e.bin"))) throw new AssertionError("Casing canônico Sega CD incorreto");
        if (!"32X_G_BIOS.bin".equals(ClassicsRules.canonicalFirmwareFilename("32x_g_bios.bin"))) throw new AssertionError("Casing canônico 32X incorreto");
        if (!"Atari_-_2600".equals(ClassicsRules.artworkRepository("pitfall.a26"))) throw new AssertionError("Artwork Atari 2600 incorreto");
        if (!"Sega_-_Saturn".equals(ClassicsRules.artworkRepository("saturn", "nights.chd"))) throw new AssertionError("Artwork Saturn incorreto");

        SaveManifest manifest = SaveManifest.next(null, first, "mgba", "save-a", 32, 1000, "phone");
        SaveManifest same = SaveManifest.next(manifest, first, "mgba", "save-a", 32, 2000, "phone");
        SaveManifest changed = SaveManifest.next(same, first, "mgba", "save-b", 32, 3000, "phone");
        if (manifest.generation != 1 || same.generation != 1 || changed.generation != 2) throw new AssertionError("Geração de save incorreta");
        if (!"nds".equals(ClassicsRules.normalizedPlatform("Nintendo DS"))) throw new AssertionError("Plataforma DS não normalizada");
        if (!"wiiu".equals(ClassicsRules.normalizedPlatform("Wii U"))) throw new AssertionError("Plataforma Wii U não normalizada");
        if (!"atari2600".equals(ClassicsRules.normalizedPlatform("a26"))) throw new AssertionError("Plataforma Atari 2600 não normalizada");
        if (!"arcade".equals(ClassicsRules.normalizedPlatform("MAME"))) throw new AssertionError("Plataforma Arcade não normalizada");
        if (!ClassicsRules.platformMatches("nds", "DS")) throw new AssertionError("Plataformas DS deveriam coincidir");
        if (!ClassicsRules.sameClassicGame("Pokemon Diamond", "nds", "Pokémon Diamond (USA)", "Nintendo DS")) throw new AssertionError("Jogo DS local/PC deveria coincidir para evitar duplicação");
        if (!ClassicsRules.sameClassicGame("Mario Kart 8", "wiiu", "Mario Kart 8", "Wii U")) throw new AssertionError("Jogo Wii U deveria coincidir");
        if (ClassicsRules.sameClassicGame("Sonic", "megadrive", "Sonic", "snes")) throw new AssertionError("Plataformas diferentes não podem coincidir");

        System.out.println("ClassicsRulesTest: OK (19 cores, BIOS/firmware guard, GameCube/PS1/Saturn/DC/Arcade/A2600/32X)");
    }

    private static void assertCore(CoreRegistry.Descriptor d, String id, String commit, String license, String so) {
        if (d == null) throw new AssertionError("Core nulo para " + id);
        if (!id.equals(d.id)) throw new AssertionError("ID esperado " + id + ", obtido " + d.id);
        if (!commit.equals(d.version)) throw new AssertionError("Commit incorreto para " + id + ": " + d.version);
        if (!license.equals(d.license)) throw new AssertionError("Licença incorreta para " + id + ": " + d.license);
        if (!so.equals(d.androidLibraryName)) throw new AssertionError(".so incorreta para " + id + ": " + d.androidLibraryName);
    }
}
