package com.brumclassics.mobile.emulation;

/** Pure three-way policy, no Android or network substitution. */
public final class PspAutoSaveSyncTest {
    private static int checks;
    private static void expect(String local, String remote, String base, PspAutoSaveSync.Action action) {
        if (PspAutoSaveSync.classify(local, remote, base) != action) throw new AssertionError("Unsafe decision for " + local + "/" + remote + "/" + base);
        checks++;
    }
    public static void main(String[] args) throws Exception {
        expect(null, null, null, PspAutoSaveSync.Action.EMPTY);
        expect("A", "A", null, PspAutoSaveSync.Action.IN_SYNC);
        expect("A", "A", "B", PspAutoSaveSync.Action.IN_SYNC);
        expect("A", null, null, PspAutoSaveSync.Action.UPLOAD);
        expect(null, "A", null, PspAutoSaveSync.Action.DOWNLOAD);
        expect("A", "B", null, PspAutoSaveSync.Action.CONFLICT);
        expect("A", "B", "A", PspAutoSaveSync.Action.DOWNLOAD);
        expect("B", "A", "A", PspAutoSaveSync.Action.UPLOAD);
        expect("B", "C", "A", PspAutoSaveSync.Action.CONFLICT);
        expect(null, "A", "A", PspAutoSaveSync.Action.CONFLICT);
        expect("A", null, "A", PspAutoSaveSync.Action.CONFLICT);
        expect(null, "B", "A", PspAutoSaveSync.Action.CONFLICT);
        expect("B", null, "A", PspAutoSaveSync.Action.CONFLICT);
        expect(null, null, "A", PspAutoSaveSync.Action.CONFLICT);
        expect("", "", null, PspAutoSaveSync.Action.EMPTY);
        expect("A", "", "A", PspAutoSaveSync.Action.CONFLICT);
        String pcA = String.join("", java.util.Collections.nCopies(64, "a"));
        String pcB = String.join("", java.util.Collections.nCopies(64, "b"));
        java.util.Set<String> pending = new java.util.LinkedHashSet<>(); pending.add("legacy-game");
        pending = PspAutoSaveSync.updatePending(pending, pcA, "same-game", true);
        pending = PspAutoSaveSync.updatePending(pending, pcB, "same-game", true);
        pending = PspAutoSaveSync.updatePending(pending, pcB, "same-game", false);
        if (!pending.contains(PspAutoSaveSync.pendingKey(pcA, "same-game"))) throw new AssertionError("PC B acknowledged PC A's pending save"); checks++;
        if (!pending.contains("legacy-game")) throw new AssertionError("Legacy pending save removed"); checks++;
        if (PspAutoSaveSync.pendingGame("legacy-game", pcB) != null) throw new AssertionError("Legacy save acquired by new PC"); checks++;
        if (PspAutoSaveSync.pendingGame(PspAutoSaveSync.pendingKey(pcA, "same-game"), pcB) != null) throw new AssertionError("Wrong PC retry"); checks++;
        if (!"same-game".equals(PspAutoSaveSync.pendingGame(PspAutoSaveSync.pendingKey(pcA, "same-game"), pcA))) throw new AssertionError("Owner cannot retry"); checks++;
        pending = PspAutoSaveSync.updatePending(pending, "", "legacy-game", false);
        if (!pending.contains("legacy-game")) throw new AssertionError("Unowned acknowledgment removed legacy"); checks++;
        pending = PspAutoSaveSync.updatePending(pending, pcA.toUpperCase(java.util.Locale.ROOT), "same-game", false);
        if (pending.contains(PspAutoSaveSync.pendingKey(pcA, "same-game"))) throw new AssertionError("Case-normalized owner acknowledgment failed"); checks++;
        java.util.concurrent.CountDownLatch aborted = new java.util.concurrent.CountDownLatch(1);
        try (PspAutoSaveSync.RequestDeadline deadline = PspAutoSaveSync.deadline(30, aborted::countDown)) {
            if (!aborted.await(2, java.util.concurrent.TimeUnit.SECONDS) || !deadline.expired()) throw new AssertionError("Deadline did not abort real worker wait"); checks++;
        }
        java.util.concurrent.atomic.AtomicBoolean unexpectedAbort = new java.util.concurrent.atomic.AtomicBoolean();
        PspAutoSaveSync.RequestDeadline cancelled = PspAutoSaveSync.deadline(100, () -> unexpectedAbort.set(true));
        cancelled.close(); Thread.sleep(150);
        if (unexpectedAbort.get() || cancelled.expired()) throw new AssertionError("Completed request deadline was not cancelled"); checks++;
        System.out.println("PspAutoSaveSyncTest: " + checks + " checks OK");
    }
}
