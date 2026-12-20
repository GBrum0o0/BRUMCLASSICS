package com.brumclassics.mobile.sync;

public final class SnapshotResilienceRulesTest {
    private static int checks = 0;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void checkEquals(Object expected, Object actual, String message) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    public static void main(String[] args) {
        // 1. Cold snapshot HTTP read timeout increased to 25_000 ms
        checkEquals(25_000, SnapshotResilienceRules.SNAPSHOT_READ_TIMEOUT_MS,
                "Cold snapshot timeout must be 25_000 ms");

        // 2. Empty-snapshot cache guard
        check(SnapshotResilienceRules.shouldPreserveCachedLibrary(0, true, false),
                "Empty snapshot without libraryAuthoritativeEmpty must preserve prior cached games");
        check(!SnapshotResilienceRules.shouldPreserveCachedLibrary(0, true, true),
                "Empty snapshot WITH libraryAuthoritativeEmpty=true must clear cache");
        check(!SnapshotResilienceRules.shouldPreserveCachedLibrary(0, false, false),
                "Empty snapshot with no prior cache does not trigger preserve guard");
        check(!SnapshotResilienceRules.shouldPreserveCachedLibrary(12, true, false),
                "Non-empty snapshot replaces cache");

        // 3. HTTP 423 PROFILE_LOCKED handling without clearing pairing/cache
        SnapshotResilienceRules.HttpErrorDecision locked = SnapshotResilienceRules.interpretSnapshotHttpError(
                423, "PROFILE_LOCKED", "");
        check(locked.profileLocked, "423 PROFILE_LOCKED must be flagged as profileLocked");
        check(!locked.clearPairing, "423 PROFILE_LOCKED must NOT clear pairing");
        checkEquals(SnapshotResilienceRules.PROFILE_LOCKED_STATUS, locked.status,
                "423 PROFILE_LOCKED status token");
        check(locked.message.toLowerCase(java.util.Locale.ROOT).contains("desbloqueie"),
                "423 PROFILE_LOCKED message must instruct user to unlock PC profile");

        SnapshotResilienceRules.HttpErrorDecision customLocked = SnapshotResilienceRules.interpretSnapshotHttpError(
                423, "PROFILE_LOCKED", "Perfil protegido por PIN no PC.");
        check(customLocked.profileLocked && !customLocked.clearPairing, "Custom 423 keeps pairing");
        checkEquals("Perfil protegido por PIN no PC.", customLocked.message, "Server message preserved");

        SnapshotResilienceRules.HttpErrorDecision unauthorized = SnapshotResilienceRules.interpretSnapshotHttpError(
                401, "UNAUTHORIZED", "");
        check(!unauthorized.profileLocked && unauthorized.clearPairing, "401 must clear pairing");

        MobileSyncState.Summary lockedSummary = MobileSyncState.summarize(
                SnapshotResilienceRules.PROFILE_LOCKED_STATUS, true, 18, 2, 5_000L);
        checkEquals("Perfil bloqueado no computador", lockedSummary.title, "Profile locked summary title");
        check(lockedSummary.detail.contains("18 jogos offline"), "Profile locked preserves cached count");
        check(!lockedSummary.healthy, "Profile locked summary is not healthy");
        checkEquals(MobileSyncState.ConnectionDotState.RED,
                MobileSyncState.resolveConnectionDot(SnapshotResilienceRules.PROFILE_LOCKED_STATUS, true),
                "Profile locked dot state");

        // 4. Persisted ETag restoration rules across cold restarts
        checkEquals("W/\"snap-v2-42\"",
                SnapshotResilienceRules.restoredSnapshotEtag("  W/\"snap-v2-42\"  ", true),
                "Persisted ETag restored when cached snapshot exists");
        checkEquals(null,
                SnapshotResilienceRules.restoredSnapshotEtag("W/\"snap-v2-42\"", false),
                "Persisted ETag ignored when cached snapshot file is absent/empty");
        checkEquals(null,
                SnapshotResilienceRules.restoredSnapshotEtag("   ", true),
                "Blank ETag normalized to null");

        // 5. X-Brum-Snapshot-Version, compact=1, and pagination helpers
        checkEquals("2", SnapshotResilienceRules.parseSnapshotVersion(" 2 "), "Snapshot version parsed");
        check(SnapshotResilienceRules.shouldRetryCompact(413, ""), "413 triggers compact=1 fallback");
        check(SnapshotResilienceRules.shouldRetryCompact(400, "SNAPSHOT_TOO_LARGE"), "SNAPSHOT_TOO_LARGE triggers compact=1");
        checkEquals("/v1/snapshot", SnapshotResilienceRules.snapshotPagePath(null, false), "Default snapshot path");
        checkEquals("/v1/snapshot?compact=1", SnapshotResilienceRules.snapshotPagePath(null, true), "Compact snapshot path");
        checkEquals("/v1/snapshot?compact=1&cursor=abc%3A1",
                SnapshotResilienceRules.snapshotPagePath("abc:1", true), "Paginated compact snapshot path");

        System.out.println("SnapshotResilienceRulesTest: PASS (" + checks + " checks)");
    }
}
