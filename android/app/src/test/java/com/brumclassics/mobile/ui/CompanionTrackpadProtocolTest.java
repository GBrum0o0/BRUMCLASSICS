package com.brumclassics.mobile.ui;

public final class CompanionTrackpadProtocolTest {
    public static void main(String[] args) {
        // Move clamping [-256, 256]
        check(CompanionTrackpadProtocol.clampMoveDelta(500.4f) == 256, "clampMoveDelta upper bound");
        check(CompanionTrackpadProtocol.clampMoveDelta(-500.4f) == -256, "clampMoveDelta lower bound");
        check(CompanionTrackpadProtocol.clampMoveDelta(Float.NaN) == 0, "clampMoveDelta NaN");
        check(CompanionTrackpadProtocol.clampMoveDelta(14.6f) == 15, "clampMoveDelta normal");

        // Scroll clamping [-600, 600]
        check(CompanionTrackpadProtocol.clampScrollDelta(1200) == 600, "clampScrollDelta upper bound");
        check(CompanionTrackpadProtocol.clampScrollDelta(-1200) == -600, "clampScrollDelta lower bound");
        check(CompanionTrackpadProtocol.clampScrollDelta(-120) == -120, "clampScrollDelta normal");

        // Strict key allowlist
        for (String key : new String[]{"enter", "escape", "backspace", "tab", "up", "down", "left", "right", "space"}) {
            check(CompanionTrackpadProtocol.isAllowedKey(key), "allowed key " + key);
        }
        check(!CompanionTrackpadProtocol.isAllowedKey("win"), "reject win key");
        check(!CompanionTrackpadProtocol.isAllowedKey("exec"), "reject exec key");
        check(!CompanionTrackpadProtocol.isAllowedKey(null), "reject null key");

        // Text truncation to <= 256 codepoints (surrogate-safe)
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append('a');
        String truncated = CompanionTrackpadProtocol.truncateToMaxCodepoints(sb.toString());
        check(truncated.length() == 256, "truncate ASCII to 256");

        StringBuilder emojiSb = new StringBuilder();
        for (int i = 0; i < 260; i++) emojiSb.append("\uD83D\uDE00");
        String truncatedEmoji = CompanionTrackpadProtocol.truncateToMaxCodepoints(emojiSb.toString());
        check(truncatedEmoji.codePointCount(0, truncatedEmoji.length()) == 256, "truncate emoji to 256 codepoints");
        check(truncatedEmoji.length() == 512, "surrogate pairs preserved intact");

        // Error mapping never leaks text and maps Windows security states cleanly
        check(CompanionTrackpadProtocol.errorMessageForCode("INPUT_BLOCKED_ELEVATED_WINDOW").contains("UIPI"), "UIPI message");
        check(CompanionTrackpadProtocol.errorMessageForCode("SECURE_DESKTOP_ACTIVE").contains("bloqueio"), "Secure desktop message");
        check(CompanionTrackpadProtocol.errorMessageForCode("REMOTE_INPUT_DISABLED").contains("Desativado")
                || CompanionTrackpadProtocol.errorMessageForCode("REMOTE_INPUT_DISABLED").contains("desativado"), "Disabled message");

        System.out.println("CompanionTrackpadProtocolTest: PASS");
    }

    private static void check(boolean condition, String msg) {
        if (!condition) throw new AssertionError(msg);
    }
}
