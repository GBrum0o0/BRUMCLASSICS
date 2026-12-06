package com.brumclassics.mobile.murb;

import java.util.Locale;

/**
 * Pure-JDK decision rules for migrating legacy plaintext MURB tokens to Keystore-backed storage.
 * Intentionally free of Android framework or JSON imports so contract tests run under plain javac.
 */
public final class MurbTokenMigrationRules {
    public enum Decision {
        MIGRATE,
        KEEP_ENCRYPTED,
        NONE
    }

    private MurbTokenMigrationRules() {}

    public static Decision decide(String legacyPlaintextToken, boolean encryptedTokenPresent) {
        if (encryptedTokenPresent) {
            return Decision.KEEP_ENCRYPTED;
        }
        if (!normalizeToken(legacyPlaintextToken).isEmpty()) {
            return Decision.MIGRATE;
        }
        return Decision.NONE;
    }

    public static boolean shouldPurgeLegacyPlaintext(String legacyPlaintextToken) {
        return legacyPlaintextToken != null && !legacyPlaintextToken.trim().isEmpty();
    }

    public static String normalizeToken(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean isValidTarget(String host, int port, String token) {
        String cleanHost = host == null ? "" : host.trim();
        return !cleanHost.isEmpty() && port >= 1 && port <= 65535 && !normalizeToken(token).isEmpty();
    }
}
