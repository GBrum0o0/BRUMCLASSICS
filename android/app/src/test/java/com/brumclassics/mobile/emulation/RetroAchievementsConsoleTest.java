package com.brumclassics.mobile.emulation;

public final class RetroAchievementsConsoleTest {
    public static void main(String[] args) {
        assertId("md", 1);
        assertId("gen", 1);
        assertId("smd", 1);
        assertId("megadrive", 1);
        assertId("genesis", 1);
        assertId("n64", 2);
        assertId("z64", 2);
        assertId("v64", 2);
        assertId("sfc", 3);
        assertId("smc", 3);
        assertId("snes", 3);
        assertId("gb", 4);
        assertId("gba", 5);
        assertId("gbc", 6);
        assertId("nes", 7);
        assertId("pce", 8);
        assertId("segacd", 9);
        assertId("32x", 10);
        assertId("sms", 11);
        assertId("ps1", 12);
        assertId("psx", 12);
        assertId("lynx", 13);
        assertId("ngp", 14);
        assertId("gg", 15);
        assertId("gamecube", 16);
        assertId("gc", 16);
        assertId("rvz", 16);
        assertId("gcz", 16);
        assertId("gcm", 16);
        assertId("jaguar", 17);
        assertId("nds", 18);
        assertId("ds", 18);
        assertId("wii", 19);
        assertId("wiiu", 20);
        assertId("ps2", 21);
        assertId("elf", 21);
        assertId("isz", 21);
        assertId("atari2600", 25);
        assertId("a2600", 25);
        assertId("a26", 25);
        assertId("arcade", 27);
        assertId("mame", 27);
        assertId("fbneo", 27);
        assertId("neogeo", 27);
        assertId("virtualboy", 28);
        assertId("msx", 29);
        assertId("sg1000", 33);
        assertId("saturn", 39);
        assertId("dreamcast", 40);
        assertId("dc", 40);
        assertId("cdi", 40);
        assertId("gdi", 40);
        assertId("psp", 41);
        assertId("cso", 41);
        assertId("3do", 43);
        assertId("atari5200", 50);
        assertId("atari7800", 51);
        assertId("ws", 53);
        assertId("wsc", 53);
        assertId("pcecd", 76);

        // 3DS and unknown systems must return 0
        assertId("3ds", 0);
        assertId("n3ds", 0);
        assertId("cci", 0);
        assertId("cxi", 0);
        assertId("3dsx", 0);
        assertId("", 0);
        assertId(null, 0);
        assertId("unknown_system", 0);

        System.out.println("RetroAchievementsConsoleTest: OK (PS2=21, GC=16, Arcade=27, Atari2600=25, SNES=3, PS1=12, MD=1, 3DS=0)");
    }

    private static void assertId(String systemId, int expected) {
        int actual = RetroAchievementsConsole.idForSystem(systemId);
        if (actual != expected) {
            throw new AssertionError("RetroAchievementsConsole.idForSystem(" + systemId + ") esperado=" + expected + ", obtido=" + actual);
        }
    }
}
