package com.brumclassics.mobile.emulation;

import java.util.Locale;

/** Console identifiers defined by the official rcheevos rc_consoles.h API. */
public final class RetroAchievementsConsole {
    private RetroAchievementsConsole() {}

    public static int idForSystem(String systemId) {
        if (systemId == null) return 0;
        switch (systemId.trim().toLowerCase(Locale.ROOT)) {
            case "md":
            case "gen":
            case "smd":
            case "megadrive":
            case "genesis":
            case "sega genesis":
            case "mega drive":
                return 1;
            case "n64":
            case "z64":
            case "v64":
            case "nintendo 64":
                return 2;
            case "sfc":
            case "smc":
            case "snes":
            case "super nintendo":
            case "super famicom":
                return 3;
            case "gb":
            case "game boy":
            case "gameboy":
                return 4;
            case "gba":
            case "game boy advance":
            case "gameboy advance":
                return 5;
            case "gbc":
            case "game boy color":
            case "gameboy color":
                return 6;
            case "nes":
            case "famicom":
            case "nintendo entertainment system":
                return 7;
            case "pce":
            case "tg16":
            case "turbografx":
            case "pc engine":
                return 8;
            case "segacd":
            case "sega cd":
            case "megacd":
            case "mega cd":
                return 9;
            case "32x":
            case "sega 32x":
            case "sega32x":
                return 10;
            case "sms":
            case "master system":
                return 11;
            case "psx":
            case "ps1":
            case "psone":
            case "playstation":
            case "playstation 1":
                return 12;
            case "lynx":
                return 13;
            case "ngp":
            case "ngpc":
                return 14;
            case "gg":
            case "gamegear":
            case "game gear":
                return 15;
            case "gamecube":
            case "gc":
            case "rvz":
            case "gcz":
            case "gcm":
            case "nintendo gamecube":
                return 16;
            case "jaguar":
                return 17;
            case "nds":
            case "ds":
            case "nintendo ds":
                return 18;
            case "wii":
            case "nintendo wii":
                return 19;
            case "wiiu":
            case "wii u":
            case "nintendo wii u":
                return 20;
            case "ps2":
            case "elf":
            case "isz":
            case "playstation 2":
                return 21;
            case "atari2600":
            case "a2600":
            case "a26":
            case "atari 2600":
                return 25;
            case "neogeo":
            case "neo geo":
            case "neo-geo":
            case "neo":
            case "arcade":
            case "mame":
            case "fbneo":
            case "fba":
                return 27;
            case "virtualboy":
                return 28;
            case "msx":
                return 29;
            case "sg1000":
                return 33;
            case "saturn":
            case "sega saturn":
                return 39;
            case "dreamcast":
            case "dc":
            case "cdi":
            case "gdi":
            case "sega dreamcast":
                return 40;
            case "psp":
            case "cso":
            case "ppsspp":
            case "playstation portable":
                return 41;
            case "3do":
                return 43;
            case "atari5200":
            case "a5200":
                return 50;
            case "atari7800":
            case "a7800":
                return 51;
            case "ws":
            case "wsc":
            case "wonderswan":
            case "wonderswan color":
                return 53;
            case "pcecd":
                return 76;
            // RetroAchievements has no official memory/achievement runtime for Nintendo 3DS.
            case "3ds":
            case "n3ds":
            case "3dsx":
            case "z3dsx":
            case "cci":
            case "zcci":
            case "cxi":
            case "zcxi":
            case "app":
            default:
                return 0;
        }
    }
}
