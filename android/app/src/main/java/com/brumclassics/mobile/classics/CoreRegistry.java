package com.brumclassics.mobile.classics;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class CoreRegistry {
    public static final class Descriptor {
        public final String id;
        public final String displayName;
        public final String version;
        public final String license;
        public final String androidLibraryName;
        private final String[] systems;

        Descriptor(String id, String displayName, String version, String license,
                   String androidLibraryName, String... systems) {
            this.id = id;
            this.displayName = displayName;
            this.version = version;
            this.license = license;
            this.androidLibraryName = androidLibraryName;
            this.systems = systems;
        }

        boolean supports(String systemId) {
            for (String system : systems) if (system.equals(systemId)) return true;
            return false;
        }
    }

    public static final Descriptor MGBA = new Descriptor(
        "mgba", "mGBA", "7a12d6d4b9acb14c0ae62c9166b6a2f3d08007f6", "MPL-2.0",
        "libmgba_libretro.so", "gb", "gbc", "gba"
    );
    public static final Descriptor SKYEMU = new Descriptor(
        "skyemu", "SkyEmu", "36771a16bfde7eb5c1c0315877b5e465e6f38858", "MIT",
        "libskyemu_libretro.so", "nds"
    );
    public static final Descriptor PLAY = new Descriptor(
        "play", "Play!", "83700b2c31e593bc94e845b4b31b797be84dda59", "BSD-2-Clause",
        "play_libretro_android.so", "ps2"
    );
    public static final Descriptor PPSSPP = new Descriptor(
        "ppsspp", "PPSSPP", "7b4ddb426bbe9e287bb7f19b0cfaebb4ea0d41d8", "GPL-2.0-or-later",
        "ppsspp_libretro_android.so", "psp", "cso"
    );
    public static final Descriptor GEOLITH = new Descriptor(
        "geolith", "Geolith", "194024931935eff2092e36fc4f8e53e62ed11097", "BSD-3-Clause",
        "libgeolith_libretro.so", "neogeo"
    );
    public static final Descriptor GEARSYSTEM = new Descriptor(
        "gearsystem", "Gearsystem", "2d9106f2063d1a6e0661cc8938bb7f8eb737bcae", "GPL-3.0-or-later",
        "libgearsystem_libretro.so", "sms", "gg"
    );
    public static final Descriptor NESTOPIA = new Descriptor(
        "nestopia", "Nestopia UE", "8f00f500912a847062de432e38765c7285483e62", "GPL-2.0-or-later",
        "libnestopia_libretro.so", "nes"
    );
    public static final Descriptor BEETLE_PCE_FAST = new Descriptor(
        "beetle-pce-fast", "Beetle PCE Fast", "3f946f277aef3aa99a95551618bbcd1dd2bda0d9", "GPL-2.0-or-later",
        "libmednafen_pce_fast_libretro.so", "pce"
    );
    public static final Descriptor BEETLE_WSWAN = new Descriptor(
        "beetle-wswan", "Beetle WonderSwan", "4b01295838ea89e3f1355bbe4cb5cf98aa6108cd", "GPL-2.0-or-later",
        "libmednafen_wswan_libretro.so", "ws", "wsc"
    );
    public static final Descriptor BSNES_MERCURY = new Descriptor(
        "bsnes-mercury-performance", "bsnes-mercury Performance", "79d7f9de218b6ffa65a80bbdc5828532bc239232", "GPL-3.0",
        "libbsnes_mercury_performance_libretro.so", "sfc", "smc"
    );
    public static final Descriptor AZAHAR = new Descriptor(
        "azahar", "Azahar", "9e6f523a57fac9564ac0bf8286db3c3702d301ec", "GPL-2.0-or-later",
        "libazahar_libretro.so", "3ds", "cci", "cxi", "app", "3dsx"
    );
    public static final Descriptor MUPEN64PLUS_NEXT = new Descriptor(
        "mupen64plus-next", "Mupen64Plus-Next", "12edd2c74a517ff86dfa8cfc71ad75e4c10486d5", "GPL-2.0-or-later",
        "libmupen64plus_next_libretro.so", "n64", "z64", "v64"
    );
    public static final Descriptor BEETLE_PSX = new Descriptor(
        "beetle-psx", "Beetle PSX", "5ec9909f2654fb2041315a13fac0b704c5065c0e", "GPL-2.0-or-later",
        "libmednafen_psx_libretro.so", "ps1", "psx"
    );
    public static final Descriptor BEETLE_SATURN = new Descriptor(
        "beetle-saturn", "Beetle Saturn", "65f05fa66f83e65e33be83aa433d883b4fd9509a", "GPL-2.0-or-later",
        "libmednafen_saturn_libretro.so", "saturn"
    );
    public static final Descriptor STELLA2014 = new Descriptor(
        "stella2014", "Stella 2014", "7d1361e407e63f29e52892655069e5fb4096e691", "GPL-2.0-or-later",
        "libstella2014_libretro.so", "atari2600", "a2600", "a26"
    );
    public static final Descriptor BLASTEM = new Descriptor(
        "blastem", "BlastEm", "1e0de94dc7e669c0925a22c0fccf6cdc837af0a0", "GPL-3.0-or-later",
        "libblastem_libretro.so", "md", "gen", "megadrive", "genesis", "segacd", "32x"
    );
    public static final Descriptor FLYCAST = new Descriptor(
        "flycast", "Flycast", "59ed35a7ea7c1940d4c8ac221a662d0e6d6dc9ea", "GPL-2.0-or-later",
        "libflycast_libretro.so", "dreamcast", "dc", "cdi", "gdi"
    );
    public static final Descriptor DOLPHIN = new Descriptor(
        "dolphin", "Dolphin", "4d23cf151640eb810cb1b8e9d9fc922cf59c0b87", "GPL-2.0-or-later",
        "libdolphin_libretro.so", "gamecube", "gc", "rvz", "gcz", "gcm"
    );
    public static final Descriptor MAME2016 = new Descriptor(
        "mame2016", "MAME 2016", "ae07c2f88ff2482ba9f50ffc8c9e7e6fbfe97d0a", "GPL-2.0-or-later",
        "libmamearcade2016_libretro.so", "arcade", "mame"
    );

    private static final Descriptor[] INTEGRATED = {
        MGBA, SKYEMU, PLAY, PPSSPP, AZAHAR, GEOLITH, GEARSYSTEM, NESTOPIA,
        BEETLE_PCE_FAST, BEETLE_WSWAN, BSNES_MERCURY,
        MUPEN64PLUS_NEXT, BEETLE_PSX, BEETLE_SATURN, STELLA2014, BLASTEM, FLYCAST, DOLPHIN, MAME2016
    };

    private CoreRegistry() {}

    public static List<Descriptor> integratedCores() {
        return Collections.unmodifiableList(Arrays.asList(INTEGRATED));
    }

    public static String retroArchCore(String systemId, String filename) {
        if ("psp".equals(systemId)) return "ppsspp";
        if ("gba".equals(systemId)) return "mgba";
        if ("gb".equals(systemId) || "gbc".equals(systemId)) return "gambatte";
        if ("ps1".equals(systemId) || "psx".equals(systemId)) return "mednafen_psx";
        if ("saturn".equals(systemId)) return "mednafen_saturn";
        if ("atari2600".equals(systemId) || "a2600".equals(systemId)) return "stella2014";
        if ("segacd".equals(systemId)) return "genesis_plus_gx";
        if ("32x".equals(systemId)) return "picodrive";
        if ("dreamcast".equals(systemId) || "dc".equals(systemId)) return "flycast";
        if ("gamecube".equals(systemId) || "gc".equals(systemId)) return "dolphin";
        if ("arcade".equals(systemId) || "mame".equals(systemId) || "fbneo".equals(systemId)) return "mamearcade2016";

        String extension = ClassicsRules.extension(filename);
        if ("cso".equals(extension)) return "ppsspp";
        if ("gba".equals(extension)) return "mgba";
        if ("gb".equals(extension) || "gbc".equals(extension)) return "gambatte";
        if ("nes".equals(extension)) return "mesen";
        if ("sfc".equals(extension) || "smc".equals(extension)) return "snes9x";
        if ("n64".equals(extension) || "z64".equals(extension) || "v64".equals(extension)) return "mupen64plus_next";
        if ("nds".equals(extension)) return "melondsds";
        if ("sms".equals(extension) || "gg".equals(extension)) return "gearsystem";
        if ("md".equals(extension) || "gen".equals(extension) || "smd".equals(extension)) return "genesis_plus_gx";
        if ("32x".equals(extension)) return "picodrive";
        if ("pce".equals(extension)) return "mednafen_pce_fast";
        if ("ws".equals(extension) || "wsc".equals(extension)) return "mednafen_wswan";
        if ("a26".equals(extension)) return "stella2014";
        if ("cdi".equals(extension) || "gdi".equals(extension)) return "flycast";
        if ("rvz".equals(extension) || "gcz".equals(extension) || "gcm".equals(extension)) return "dolphin";
        if ("elf".equals(extension) || "isz".equals(extension) || "ps2".equals(systemId)) return "play";
        if ("neo".equals(extension) || "neogeo".equals(systemId)) return "geolith";
        if ("3ds".equals(systemId) || "3ds".equals(extension) || "cci".equals(extension) || "zcci".equals(extension)
                || "cxi".equals(extension) || "zcxi".equals(extension) || "3dsx".equals(extension) || "z3dsx".equals(extension)) {
            return "azahar";
        }
        return null;
    }

    public static boolean supportsIntegrated(String systemId, String filename) {
        return integratedCore(systemId, filename) != null;
    }

    public static Descriptor integratedCore(String systemId, String filename) {
        String resolved;
        if (systemId != null && !systemId.trim().isEmpty()) {
            resolved = normalizeForLookup(systemId);
        } else {
            String ext = ClassicsRules.extension(filename);
            String folderHint = folderHintForExtension(filename, ext);
            if (!folderHint.isEmpty()) {
                resolved = folderHint;
            } else {
                resolved = normalizeForLookup(ext);
            }
        }
        for (Descriptor descriptor : INTEGRATED) {
            if (descriptor.supports(resolved)) return descriptor;
        }
        return null;
    }

    private static String normalizeForLookup(String value) {
        if (value == null) return "";
        String lower = value.trim().toLowerCase(Locale.ROOT);
        switch (lower) {
            case "snes": return "sfc";
            case "smd": return "md";
            case "gamegear": return "gg";
            case "ds": return "nds";
            case "n3ds": case "z3dsx": case "zcci": case "zcxi": return "3ds";
            case "fbneo": case "fba": return "arcade";
            case "atari 2600": return "atari2600";
            case "sega cd": case "megacd": case "mega cd": return "segacd";
            case "sega 32x": case "sega32x": return "32x";
            default: return lower;
        }
    }

    private static String folderHintForExtension(String filename, String ext) {
        if (filename == null || filename.isEmpty()) return "";
        String normalized = filename.replace('\\', '/').toLowerCase(Locale.ROOT);
        String[] parts = normalized.split("/");
        // Inspect from nearest subfolder to root, ignoring the trailing filename segment.
        for (int i = parts.length - 2; i >= 0; i--) {
            String folder = parts[i].trim();
            if (folder.isEmpty()) continue;
            String candidate = EmulationIdentity.folderSystemFor(folder, ext);
            if (!candidate.isEmpty()) return candidate;
        }
        return "";
    }
}
