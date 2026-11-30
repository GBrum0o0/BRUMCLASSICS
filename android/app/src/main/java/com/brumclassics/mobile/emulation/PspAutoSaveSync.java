package com.brumclassics.mobile.emulation;

import java.util.Objects;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.Locale;

/** Revisions are content identities, never modification timestamps. Missing saves are not deletions to propagate. */
public final class PspAutoSaveSync {
    private PspAutoSaveSync() {}
    private static final java.util.concurrent.ScheduledExecutorService DEADLINES = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "BRUM-PSP-request-deadline"); thread.setDaemon(true); return thread;
    });
    public static final class RequestDeadline implements AutoCloseable {
        private final java.util.concurrent.atomic.AtomicBoolean expired = new java.util.concurrent.atomic.AtomicBoolean();
        private final java.util.concurrent.ScheduledFuture<?> future;
        private RequestDeadline(long timeoutMillis, Runnable abort) {
            if (timeoutMillis <= 0 || abort == null) throw new IllegalArgumentException("Invalid PSP request deadline");
            future = DEADLINES.schedule(() -> { expired.set(true); abort.run(); }, timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
        public boolean expired() { return expired.get(); }
        @Override public void close() { future.cancel(false); }
    }
    public static RequestDeadline deadline(long timeoutMillis, Runnable abort) { return new RequestDeadline(timeoutMillis, abort); }
    public enum Action { EMPTY, IN_SYNC, UPLOAD, DOWNLOAD, CONFLICT }
    public static Action classify(String local, String remote, String base) {
        local = emptyToNull(local); remote = emptyToNull(remote); base = emptyToNull(base);
        if (base != null && (local == null || remote == null)) return Action.CONFLICT;
        if (local == null && remote == null) return Action.EMPTY;
        if (Objects.equals(local, remote)) return Action.IN_SYNC;
        if (local == null) return Action.DOWNLOAD;
        if (remote == null) return Action.UPLOAD;
        if (base != null && base.equals(local)) return Action.DOWNLOAD;
        if (base != null && base.equals(remote)) return Action.UPLOAD;
        return Action.CONFLICT;
    }
    private static String emptyToNull(String value) { return value == null || value.isEmpty() ? null : value; }
    public static String pendingKey(String fingerprint, String gameId) {
        if (gameId == null || gameId.isEmpty()) throw new IllegalArgumentException("Missing pending PSP game");
        if (fingerprint == null || !fingerprint.matches("[a-fA-F0-9]{64}")) return null;
        return fingerprint.toUpperCase(Locale.ROOT) + "|" + gameId;
    }
    /** Legacy unowned IDs are preserved; no new PC silently acquires or acknowledges them. */
    public static Set<String> updatePending(Set<String> original, String fingerprint, String gameId, boolean pending) {
        Set<String> result = new LinkedHashSet<>(original);
        String key = pendingKey(fingerprint, gameId);
        if (key == null) { if (pending) result.add(gameId); return result; }
        if (pending) result.add(key); else result.remove(key);
        return result;
    }
    public static String pendingGame(String entry, String fingerprint) {
        String prefix = pendingKey(fingerprint, "_");
        if (prefix == null || entry == null) return null;
        prefix = prefix.substring(0, prefix.length() - 1);
        return entry.startsWith(prefix) && entry.length() > prefix.length() ? entry.substring(prefix.length()) : null;
    }
}
