package com.brumclassics.mobile.classics;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ClassicsRules {
    private static final Set<String> EXTENSIONS = new HashSet<>(Arrays.asList(
        "gba", "gb", "gbc", "nes", "sfc", "smc", "n64", "z64", "v64", "nds",
        "sms", "gg", "md", "gen", "smd", "32x", "pce", "chd", "pbp", "iso", "cso",
        "cdi", "rvz", "gcz", "ciso", "gcm", "cue", "m3u", "gdi", "wad", "zip", "7z",
        "elf", "isz", "neo", "ws", "wsc", "a26", "bin",
        "3ds", "3dsx", "z3dsx", "cci", "zcci", "cxi", "zcxi", "app", "axf"
    ));

    private static final Set<String> FIRMWARE_FILENAMES = new HashSet<>(Arrays.asList(
        "aes.zip", "neogeo.zip", "neocd.zip", "neocdz.zip",
        "bios_cd_e.bin", "bios_cd_u.bin", "bios_cd_j.bin",
        "32x_g_bios.bin", "32x_m_bios.bin", "32x_s_bios.bin",
        "scph1000.bin", "scph1001.bin", "scph1002.bin",
        "scph5500.bin", "scph5501.bin", "scph5502.bin",
        "scph7001.bin", "psxonpsp660.bin",
        "mpr-17933.bin", "sega_101.bin", "saturn_bios.bin",
        "mpr-17933.rom", "mpr-18811-mx.ic1", "mpr-19367-mx.ic1",
        "dc_boot.bin", "dc_flash.bin", "dc_bios.bin", "naomi.zip", "awbios.zip",
        "aes_keys.txt", "seeddb.bin",
        "syscard1.pce", "syscard2.pce", "syscard3.pce",
        "gba_bios.bin", "gb_bios.bin", "gbc_bios.bin",
        "bios7.bin", "bios9.bin", "firmware.bin", "ipl.bin", "disksys.rom"
    ));

    private static final Map<String, String> FIRMWARE_CANONICAL_NAMES;
    static {
        Map<String, String> map = new HashMap<>();
        map.put("bios_cd_e.bin", "bios_CD_E.bin");
        map.put("bios_cd_u.bin", "bios_CD_U.bin");
        map.put("bios_cd_j.bin", "bios_CD_J.bin");
        map.put("32x_g_bios.bin", "32X_G_BIOS.bin");
        map.put("32x_m_bios.bin", "32X_M_BIOS.bin");
        map.put("32x_s_bios.bin", "32X_S_BIOS.bin");
        FIRMWARE_CANONICAL_NAMES = Collections.unmodifiableMap(map);
    }

    private ClassicsRules() {}

    public static boolean isFirmwareOrBiosFile(String filename) {
        if (filename == null || filename.isEmpty()) return false;
        String base = basename(filename).toLowerCase(Locale.ROOT);
        return FIRMWARE_FILENAMES.contains(base);
    }

    public static String canonicalFirmwareFilename(String filename) {
        if (filename == null || filename.isEmpty()) return "";
        String lower = basename(filename).toLowerCase(Locale.ROOT);
        String mapped = FIRMWARE_CANONICAL_NAMES.get(lower);
        return mapped != null ? mapped : lower;
    }

    private static String basename(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    public static boolean accepts(String filename) {
        if (isFirmwareOrBiosFile(filename)) return false;
        return EXTENSIONS.contains(extension(filename));
    }

    public static String extension(String filename) {
        if (filename == null) return "";
        int dot = filename.lastIndexOf('.');
        return dot < 0 || dot == filename.length() - 1 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static String cleanTitle(String filename) {
        if (filename == null) return "";
        String value = filename.replaceFirst("(?i)\\.[a-z0-9]{2,5}$", "")
            .replaceFirst("^\\s*\\d{1,6}\\s*(?:[-_.:]\\s*)+", "")
            .replaceAll("\\[[^\\]]*]|\\([^)]*\\)", " ")
            .replaceAll("([a-zà-öø-ÿ])([A-Z])", "$1 $2")
            .replace('_', ' ')
            .replaceFirst("(?i)\\s+-\\s+(?:rev(?:ision)?|beta|proto(?:type)?|demo|sample)\\b.*$", "")
            .replaceFirst("(?i)\\s+version\\s*$", "")
            .replaceAll("\\s+", " ")
            .trim();
        return value.replaceAll("^[-_. ]+|[-_. ]+$", "");
    }

    public static String normalizedTitle(String value) {
        String clean = cleanTitle(value);
        clean = Normalizer.normalize(clean, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return clean.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim().replaceAll("\\s+", " ");
    }

    public static String runtimeLogName(String filename) {
        if (filename == null || filename.isEmpty() || filename.contains("/") || filename.contains("\\")) {
            throw new IllegalArgumentException("Nome de ROM inválido.");
        }
        int dot = filename.lastIndexOf('.');
        return (dot > 0 ? filename.substring(0, dot) : filename) + ".lrtl";
    }

    public static long parseRuntimeSeconds(String json) {
        if (json == null || json.length() > 65_536) throw new IllegalArgumentException("Log inválido ou grande demais.");
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\\"runtime\\\"\\s*:\\s*\\\"(\\d+):(\\d{2}):(\\d{2})\\\"").matcher(json);
        if (!matcher.find()) throw new IllegalArgumentException("Formato de tempo do RetroArch não reconhecido.");
        long hours = Long.parseLong(matcher.group(1));
        int minutes = Integer.parseInt(matcher.group(2));
        int seconds = Integer.parseInt(matcher.group(3));
        if (hours > 87_660 || minutes >= 60 || seconds >= 60) throw new IllegalArgumentException("Formato de tempo do RetroArch não reconhecido.");
        return hours * 3600L + minutes * 60L + seconds;
    }

    public static String artworkRepository(String filename) {
        switch (extension(filename)) {
            case "gba": return "Nintendo_-_Game_Boy_Advance";
            case "gb": return "Nintendo_-_Game_Boy";
            case "gbc": return "Nintendo_-_Game_Boy_Color";
            case "nes": return "Nintendo_-_Nintendo_Entertainment_System";
            case "sfc": case "smc": return "Nintendo_-_Super_Nintendo_Entertainment_System";
            case "n64": case "z64": case "v64": return "Nintendo_-_Nintendo_64";
            case "nds": return "Nintendo_-_Nintendo_DS";
            case "3ds": case "3dsx": case "z3dsx": case "cci": case "zcci": case "cxi": case "zcxi":
                return "Nintendo_-_Nintendo_3DS";
            case "rvz": case "gcz": case "gcm": case "ciso": return "Nintendo_-_GameCube";
            case "md": case "gen": case "smd": return "Sega_-_Mega_Drive_-_Genesis";
            case "32x": return "Sega_-_32X";
            case "sms": return "Sega_-_Master_System_-_Mark_III";
            case "gg": return "Sega_-_Game_Gear";
            case "cdi": case "gdi": return "Sega_-_Dreamcast";
            case "pce": return "NEC_-_PC_Engine_-_TurboGrafx_16";
            case "elf": case "isz": return "Sony_-_PlayStation_2";
            case "cso": return "Sony_-_PlayStation_Portable";
            case "neo": return "SNK_-_Neo_Geo";
            case "ws": case "wsc": return "Bandai_-_WonderSwan_Color";
            case "a26": return "Atari_-_2600";
            default: return null;
        }
    }

    public static String artworkRepository(String systemId, String filename) {
        String norm = normalizedPlatform(systemId);
        switch (norm) {
            case "gba": return "Nintendo_-_Game_Boy_Advance";
            case "gb": return "Nintendo_-_Game_Boy";
            case "gbc": return "Nintendo_-_Game_Boy_Color";
            case "nes": return "Nintendo_-_Nintendo_Entertainment_System";
            case "snes": return "Nintendo_-_Super_Nintendo_Entertainment_System";
            case "n64": return "Nintendo_-_Nintendo_64";
            case "nds": return "Nintendo_-_Nintendo_DS";
            case "3ds": return "Nintendo_-_Nintendo_3DS";
            case "gamecube": return "Nintendo_-_GameCube";
            case "wii": return "Nintendo_-_Wii";
            case "wiiu": return "Nintendo_-_Wii_U";
            case "ps1": return "Sony_-_PlayStation";
            case "ps2": return "Sony_-_PlayStation_2";
            case "psp": return "Sony_-_PlayStation_Portable";
            case "megadrive": return "Sega_-_Mega_Drive_-_Genesis";
            case "segacd": return "Sega_-_Mega-CD_-_Sega_CD";
            case "32x": return "Sega_-_32X";
            case "saturn": return "Sega_-_Saturn";
            case "dreamcast": return "Sega_-_Dreamcast";
            case "sms": return "Sega_-_Master_System_-_Mark_III";
            case "gamegear": return "Sega_-_Game_Gear";
            case "pce": return "NEC_-_PC_Engine_-_TurboGrafx_16";
            case "neogeo": return "SNK_-_Neo_Geo";
            case "ws": return "Bandai_-_WonderSwan";
            case "wsc": return "Bandai_-_WonderSwan_Color";
            case "atari2600": return "Atari_-_2600";
            case "arcade": return "MAME";
            default: return artworkRepository(filename);
        }
    }

    public static String matchArtwork(String filename, List<String> paths) {
        String wanted = normalizedTitle(filename); if (wanted.isEmpty() || paths == null) return null;
        List<String> candidates = new ArrayList<>();
        for (String path : paths) {
            if (path == null || !path.startsWith("Named_Boxarts/") || !path.toLowerCase(Locale.ROOT).endsWith(".png") || path.indexOf('/', 14) >= 0) continue;
            String name = path.substring(path.lastIndexOf('/') + 1);
            if (normalizedTitle(name).equals(wanted)) candidates.add(path);
        }
        Collections.sort(candidates); if (candidates.isEmpty()) return null;
        String region = filename != null && filename.matches(".*\\((?:U|USA)(?:\\)|,).*" ) ? "USA" :
            filename != null && filename.matches(".*\\((?:E|Europe)(?:\\)|,).*" ) ? "Europe" :
            filename != null && filename.matches(".*\\((?:J|Japan)(?:\\)|,).*" ) ? "Japan" : null;
        if (region != null) for (String candidate : candidates) if (candidate.contains(region)) return candidate;
        return candidates.get(0);
    }

    public static String normalizedPlatform(String value) {
        if (value == null) return "";
        String lower = value.trim().toLowerCase(Locale.ROOT);
        switch (lower) {
            case "gb": case "game boy": case "gameboy": return "gb";
            case "gbc": case "game boy color": case "gameboy color": return "gbc";
            case "gba": case "game boy advance": case "gameboy advance": return "gba";
            case "ds": case "nds": case "nintendo ds": return "nds";
            case "3ds": case "n3ds": case "nintendo 3ds": case "citra": case "azahar": return "3ds";
            case "nes": case "nintendo": case "famicom": case "nintendo entertainment system": return "nes";
            case "sfc": case "smc": case "snes": case "super nintendo": case "super famicom":
            case "super nintendo entertainment system": return "snes";
            case "n64": case "nintendo 64": case "z64": case "v64": return "n64";
            case "gc": case "gamecube": case "nintendo gamecube": case "dolphin": return "gamecube";
            case "wii": case "nintendo wii": return "wii";
            case "wiiu": case "wii u": case "nintendo wii u": case "cemu": return "wiiu";
            case "psx": case "ps1": case "psone": case "playstation": case "playstation 1": case "sony playstation": return "ps1";
            case "ps2": case "playstation 2": case "sony playstation 2": return "ps2";
            case "psp": case "ppsspp": case "playstation portable": case "sony psp": return "psp";
            case "md": case "gen": case "smd": case "genesis": case "megadrive": case "mega drive":
            case "sega genesis": case "sega mega drive": return "megadrive";
            case "sms": case "master system": case "sega master system": return "sms";
            case "gg": case "gamegear": case "game gear": case "sega game gear": return "gamegear";
            case "segacd": case "sega cd": case "megacd": case "mega cd": case "sega mega cd": return "segacd";
            case "32x": case "sega 32x": case "sega32x": return "32x";
            case "saturn": case "sega saturn": return "saturn";
            case "dreamcast": case "dc": case "sega dreamcast": return "dreamcast";
            case "pce": case "tg16": case "turbografx": case "pc engine": case "turbografx-16": case "turbografx 16": return "pce";
            case "neogeo": case "neo geo": case "neo-geo": return "neogeo";
            case "ws": case "wonderswan": return "ws";
            case "wsc": case "wonderswan color": return "wsc";
            case "a26": case "a2600": case "atari2600": case "atari 2600": return "atari2600";
            case "arcade": case "fbneo": case "fba": case "mame": case "mame2016": return "arcade";
            default: return lower;
        }
    }

    public static boolean platformMatches(String a, String b) {
        String pA = normalizedPlatform(a);
        String pB = normalizedPlatform(b);
        if (pA.isEmpty() || pB.isEmpty()) return false;
        if (pA.equals(pB)) return true;
        if (("gb".equals(pA) || "gbc".equals(pA)) && ("gb".equals(pB) || "gbc".equals(pB))) return true;
        return ("ws".equals(pA) || "wsc".equals(pA)) && ("ws".equals(pB) || "wsc".equals(pB));
    }

    public static boolean sameClassicGame(String titleA, String platformA, String titleB, String platformB) {
        String normA = normalizedTitle(titleA);
        String normB = normalizedTitle(titleB);
        if (normA.isEmpty() || !normA.equals(normB)) return false;
        String pA = normalizedPlatform(platformA);
        String pB = normalizedPlatform(platformB);
        if (pA.isEmpty() || pB.isEmpty()) return true;
        return platformMatches(pA, pB);
    }
}
