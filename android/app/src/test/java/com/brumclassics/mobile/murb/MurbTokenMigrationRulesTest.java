package com.brumclassics.mobile.murb;

public final class MurbTokenMigrationRulesTest {
    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        // 1-4: Decision matrix
        check(MurbTokenMigrationRules.decide("ab12cd", false) == MurbTokenMigrationRules.Decision.MIGRATE,
                "Plaintext legacy token without encrypted token must MIGRATE");
        check(MurbTokenMigrationRules.decide("ab12cd", true) == MurbTokenMigrationRules.Decision.KEEP_ENCRYPTED,
                "Present encrypted token must KEEP_ENCRYPTED even when legacy token exists");
        check(MurbTokenMigrationRules.decide(null, true) == MurbTokenMigrationRules.Decision.KEEP_ENCRYPTED,
                "Present encrypted token with null legacy token must KEEP_ENCRYPTED");
        check(MurbTokenMigrationRules.decide("", false) == MurbTokenMigrationRules.Decision.NONE,
                "Empty legacy token without encrypted token must be NONE");
        check(MurbTokenMigrationRules.decide("   \t\n ", false) == MurbTokenMigrationRules.Decision.NONE,
                "Whitespace legacy token without encrypted token must be NONE");
        check(MurbTokenMigrationRules.decide(null, false) == MurbTokenMigrationRules.Decision.NONE,
                "Null legacy token without encrypted token must be NONE");

        // 5-8: shouldPurgeLegacyPlaintext
        check(MurbTokenMigrationRules.shouldPurgeLegacyPlaintext("tok123"),
                "Non-empty legacy token must be flagged for purge");
        check(MurbTokenMigrationRules.shouldPurgeLegacyPlaintext("  ab12  "),
                "Padded non-empty legacy token must be flagged for purge");
        check(!MurbTokenMigrationRules.shouldPurgeLegacyPlaintext(null),
                "Null legacy token should not report purge needed");
        check(!MurbTokenMigrationRules.shouldPurgeLegacyPlaintext("   "),
                "Blank legacy token should not report purge needed");

        // 9-11: normalizeToken
        check("".equals(MurbTokenMigrationRules.normalizeToken(null)),
                "Null token normalizes to empty string");
        check("".equals(MurbTokenMigrationRules.normalizeToken("  \r\n ")),
                "Whitespace token normalizes to empty string");
        check("AB12CD".equals(MurbTokenMigrationRules.normalizeToken("  ab12Cd \t")),
                "Token normalizes by trimming and uppercasing with Locale.ROOT");

        // 12-19: isValidTarget host / port / token bounds
        check(MurbTokenMigrationRules.isValidTarget("192.168.1.10", 8089, "ab12cd"),
                "Standard LAN target must be valid");
        check(MurbTokenMigrationRules.isValidTarget("  meu-pc.local ", 1, "XYZ9"),
                "Lower port bound 1 with trimmed hostname must be valid");
        check(MurbTokenMigrationRules.isValidTarget("10.0.0.5", 65535, "abcd"),
                "Upper port bound 65535 must be valid");
        check(!MurbTokenMigrationRules.isValidTarget("192.168.1.10", 0, "AB12CD"),
                "Port 0 must be rejected");
        check(!MurbTokenMigrationRules.isValidTarget("192.168.1.10", -1, "AB12CD"),
                "Negative port must be rejected");
        check(!MurbTokenMigrationRules.isValidTarget("192.168.1.10", 65536, "AB12CD"),
                "Port 65536 must be rejected");
        check(!MurbTokenMigrationRules.isValidTarget("   ", 8089, "AB12CD"),
                "Blank host must be rejected");
        check(!MurbTokenMigrationRules.isValidTarget(null, 8089, "AB12CD"),
                "Null host must be rejected");
        check(!MurbTokenMigrationRules.isValidTarget("192.168.1.10", 8089, "  "),
                "Blank token must be rejected");
        check(!MurbTokenMigrationRules.isValidTarget("192.168.1.10", 8089, null),
                "Null token must be rejected");

        System.out.println("MurbTokenMigrationRulesTest: OK (23 checks passed)");
    }
}
