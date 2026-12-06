package com.brumclassics.mobile.emulation;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

public final class NativeAutoSaveQueueTest {
    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("brum-auto-save-queue-").toFile();
        try {
            File queueFile = new File(dir, "nested/native-auto-save-queue.dat");
            NativeAutoSaveQueue queue = new NativeAutoSaveQueue(queueFile);
            check(queue.pendingCount() == 0, "Empty queue must start with 0 pending entries");
            check(queue.allEntries().isEmpty(), "Empty queue must return no entries");
            check(queue.dueEntries(1_000L).isEmpty(), "Empty queue must have no due entries");

            String gameA = "classic:gba:sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
            String gameB = "classic:nds:sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
            String pathA = "C:\\saves\\gba\\Pokémon\\FireRed|v1.srm";
            String manifestA = "C:\\saves\\gba\\Pokémon\\FireRed|v1.save.json";

            NativeAutoSaveQueue.Entry entryA = new NativeAutoSaveQueue.Entry(
                    gameA,
                    "game-pc-1",
                    "Pokémon FireRed | Version",
                    "gba",
                    "mgba",
                    "0.10",
                    pathA,
                    manifestA,
                    "deadbeef",
                    10_000L,
                    0,
                    0L,
                    0L,
                    false,
                    ""
            );
            NativeAutoSaveQueue.Entry entryB = new NativeAutoSaveQueue.Entry(
                    gameB,
                    "game-pc-2",
                    "nds",
                    "/data/user/0/com.brumclassics.mobile/files/saves/platinum.srm",
                    "/data/user/0/com.brumclassics.mobile/files/saves/platinum.save.json"
            );

            queue.enqueue(entryA);
            queue.enqueue(entryB);
            check(queue.pendingCount() == 2, "Expected 2 queued entries");
            check(queue.dueEntries(10_000L).size() == 2, "Both entries should be immediately due");
            check(!new File(queueFile.getParentFile(), queueFile.getName() + ".tmp").exists(),
                    "Atomic write must not leave leftover .tmp file");

            // Reload from disk and verify exact round-trip including escaped delimiters and Unicode
            NativeAutoSaveQueue reloaded = new NativeAutoSaveQueue(queueFile);
            check(reloaded.pendingCount() == 2, "Reloaded queue must retain both entries");
            NativeAutoSaveQueue.Entry loadedA = reloaded.get(gameA);
            check(loadedA != null, "Entry A must exist after reload");
            check(pathA.equals(loadedA.saveFilePath), "Escaped Windows path and pipe must round-trip");
            check(manifestA.equals(loadedA.manifestFilePath), "Manifest path must round-trip");
            check("Pokémon FireRed | Version".equals(loadedA.title), "UTF-8 title with pipe must round-trip");
            check("mgba".equals(loadedA.coreId), "Core ID must round-trip");

            // Bounded backoff progression: 30s -> 60s -> 120s -> 300s (capped)
            long t0 = 1_000_000L;
            check(reloaded.markFailed(gameA, "Offline\nLinha 2 | erro", t0), "markFailed must update existing entry");
            check(reloaded.dueEntries(t0 + 29_999L).size() == 1, "Game A must wait 30s after first failure");
            check(reloaded.dueEntries(t0 + 30_000L).size() == 2, "Game A must be due at +30s");

            NativeAutoSaveQueue reloadedAfterFail1 = new NativeAutoSaveQueue(queueFile);
            NativeAutoSaveQueue.Entry failed1 = reloadedAfterFail1.get(gameA);
            check(failed1 != null && failed1.attemptCount == 1, "Attempt count must persist across reload");
            check(failed1.nextRetryAtMs == t0 + 30_000L, "Next retry timestamp must persist");
            check("Offline\nLinha 2 | erro".equals(failed1.lastError), "Newlines and pipes in error reason must round-trip");

            long t1 = t0 + 30_000L;
            reloadedAfterFail1.markFailed(gameA, "timeout 2", t1);
            check(reloadedAfterFail1.get(gameA).nextRetryAtMs == t1 + 60_000L, "Attempt 2 backoff must be 60s");
            check(containsGame(reloadedAfterFail1.dueEntries(t1 + 59_999L), gameA) == false, "Not due before 60s");
            check(containsGame(reloadedAfterFail1.dueEntries(t1 + 60_000L), gameA), "Due at 60s");

            long t2 = t1 + 60_000L;
            reloadedAfterFail1.markFailed(gameA, "timeout 3", t2);
            check(reloadedAfterFail1.get(gameA).nextRetryAtMs == t2 + 120_000L, "Attempt 3 backoff must be 120s");

            long t3 = t2 + 120_000L;
            reloadedAfterFail1.markFailed(gameA, "timeout 4", t3);
            check(reloadedAfterFail1.get(gameA).nextRetryAtMs == t3 + 300_000L, "Attempt 4 backoff must be 300s");

            long t4 = t3 + 300_000L;
            reloadedAfterFail1.markFailed(gameA, "timeout 5", t4);
            check(reloadedAfterFail1.get(gameA).attemptCount == 5, "Attempt count must increment");
            check(reloadedAfterFail1.get(gameA).nextRetryAtMs == t4 + 300_000L, "Attempt 5+ backoff must cap at 300s");

            // Conflict pauses retries indefinitely until manual resolution
            long t5 = t4 + 300_000L;
            check(reloadedAfterFail1.markConflict(gameA, "PC e celular divergentes", t5), "markConflict must update entry");
            NativeAutoSaveQueue afterConflict = new NativeAutoSaveQueue(queueFile);
            check(afterConflict.get(gameA).conflict, "Conflict state must persist");
            check(afterConflict.conflictCount() == 1, "Conflict count must be 1");
            check(!containsGame(afterConflict.dueEntries(Long.MAX_VALUE), gameA),
                    "Conflicted entry must never be returned by dueEntries even at far future");
            check(afterConflict.pendingCount() == 2, "Conflicted entry must remain in queue until resolved");

            // Manual clearConflictAndRetry resumes immediate eligibility
            check(afterConflict.clearConflictAndRetry(gameA), "clearConflictAndRetry must succeed");
            NativeAutoSaveQueue afterClear = new NativeAutoSaveQueue(queueFile);
            check(!afterClear.get(gameA).conflict && afterClear.get(gameA).attemptCount == 0,
                    "Cleared conflict must reset attempts and conflict flag");
            check(containsGame(afterClear.dueEntries(t5), gameA), "Cleared conflict must be immediately due");

            // Re-enqueue replaces without duplicating
            afterClear.enqueue(entryA);
            check(afterClear.pendingCount() == 2, "Re-enqueueing same canonicalGameId must replace in place");

            // Remove after sync
            check(afterClear.remove(gameA), "remove must return true for existing entry");
            check(!afterClear.remove(gameA), "remove must return false when already removed");
            check(afterClear.remove(gameB), "remove B must succeed");
            NativeAutoSaveQueue emptyReloaded = new NativeAutoSaveQueue(queueFile);
            check(emptyReloaded.pendingCount() == 0, "Empty queue must persist after removals");
            check(emptyReloaded.allEntries().isEmpty(), "Empty reloaded queue must have no entries");

            // Corrupt line tolerance
            try (FileOutputStream out = new FileOutputStream(queueFile)) {
                out.write(("#BRUM-NATIVE-AUTO-SAVE-QUEUE-V1\ncorrupt|line\n").getBytes(StandardCharsets.UTF_8));
            }
            NativeAutoSaveQueue corruptSafe = new NativeAutoSaveQueue(queueFile);
            check(corruptSafe.pendingCount() == 0, "Corrupt lines must be skipped safely");

            System.out.println("NativeAutoSaveQueueTest: OK");
        } finally {
            deleteRecursively(dir);
        }
    }

    private static boolean containsGame(List<NativeAutoSaveQueue.Entry> list, String canonicalGameId) {
        for (NativeAutoSaveQueue.Entry item : list) {
            if (canonicalGameId.equals(item.canonicalGameId)) return true;
        }
        return false;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAIL: " + message);
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
