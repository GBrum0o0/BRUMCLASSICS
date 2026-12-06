package com.brumclassics.mobile.emulation;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-JVM persistent offline retry queue for native battery saves (.srm).
 * Backed by atomic temp-file writes so interrupted syncs never drop pending progress.
 */
public final class NativeAutoSaveQueue {
    private static final String FILE_HEADER = "#BRUM-NATIVE-AUTO-SAVE-QUEUE-V1";
    private static final int FIELD_COUNT = 15;

    public static final class Entry {
        public final String canonicalGameId;
        public final String linkedGameId;
        public final String title;
        public final String systemId;
        public final String coreId;
        public final String coreVersion;
        public final String saveFilePath;
        public final String manifestFilePath;
        public final String saveSha256;
        public final long enqueuedAtMs;
        public final int attemptCount;
        public final long nextRetryAtMs;
        public final long lastAttemptAtMs;
        public final boolean conflict;
        public final String lastError;

        public Entry(
                String canonicalGameId,
                String linkedGameId,
                String systemId,
                String saveFilePath,
                String manifestFilePath
        ) {
            this(
                    canonicalGameId,
                    linkedGameId,
                    "",
                    systemId,
                    "",
                    "",
                    saveFilePath,
                    manifestFilePath,
                    "",
                    System.currentTimeMillis(),
                    0,
                    0L,
                    0L,
                    false,
                    ""
            );
        }

        public Entry(
                String canonicalGameId,
                String linkedGameId,
                String title,
                String systemId,
                String coreId,
                String coreVersion,
                String saveFilePath,
                String manifestFilePath,
                String saveSha256,
                long enqueuedAtMs,
                int attemptCount,
                long nextRetryAtMs,
                long lastAttemptAtMs,
                boolean conflict,
                String lastError
        ) {
            String normalizedId = canonicalGameId == null ? "" : canonicalGameId.trim();
            String normalizedSavePath = saveFilePath == null ? "" : saveFilePath.trim();
            if (normalizedId.isEmpty()) {
                throw new IllegalArgumentException("canonicalGameId é obrigatório na fila de saves.");
            }
            if (normalizedSavePath.isEmpty()) {
                throw new IllegalArgumentException("saveFilePath é obrigatório na fila de saves.");
            }
            this.canonicalGameId = normalizedId;
            this.linkedGameId = nonNullTrimmed(linkedGameId);
            this.title = nonNull(title);
            this.systemId = nonNullTrimmed(systemId);
            this.coreId = nonNullTrimmed(coreId);
            this.coreVersion = nonNullTrimmed(coreVersion);
            this.saveFilePath = normalizedSavePath;
            this.manifestFilePath = nonNullTrimmed(manifestFilePath);
            this.saveSha256 = nonNullTrimmed(saveSha256);
            this.enqueuedAtMs = Math.max(0L, enqueuedAtMs);
            this.attemptCount = Math.max(0, attemptCount);
            this.nextRetryAtMs = Math.max(0L, nextRetryAtMs);
            this.lastAttemptAtMs = Math.max(0L, lastAttemptAtMs);
            this.conflict = conflict;
            this.lastError = nonNull(lastError);
        }

        private Entry withRetryState(int attemptCount, long nextRetryAtMs, long lastAttemptAtMs, boolean conflict, String lastError) {
            return new Entry(
                    canonicalGameId,
                    linkedGameId,
                    title,
                    systemId,
                    coreId,
                    coreVersion,
                    saveFilePath,
                    manifestFilePath,
                    saveSha256,
                    enqueuedAtMs,
                    attemptCount,
                    nextRetryAtMs,
                    lastAttemptAtMs,
                    conflict,
                    lastError
            );
        }
    }

    private final File queueFile;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public NativeAutoSaveQueue(File queueFile) {
        if (queueFile == null) {
            throw new IllegalArgumentException("Arquivo da fila de saves não pode ser nulo.");
        }
        this.queueFile = queueFile.getAbsoluteFile();
        load();
    }

    public synchronized void enqueue(Entry entry) {
        if (entry == null) {
            throw new IllegalArgumentException("Entrada da fila de saves não pode ser nula.");
        }
        Map<String, Entry> next = new LinkedHashMap<>(entries);
        next.put(entry.canonicalGameId, entry);
        persist(next);
        replaceEntries(next);
    }

    public synchronized boolean remove(String canonicalGameId) {
        String key = normalizeKey(canonicalGameId);
        if (key.isEmpty() || !entries.containsKey(key)) {
            return false;
        }
        Map<String, Entry> next = new LinkedHashMap<>(entries);
        next.remove(key);
        persist(next);
        replaceEntries(next);
        return true;
    }

    public synchronized boolean markFailed(String canonicalGameId, String reason, long nowMs) {
        String key = normalizeKey(canonicalGameId);
        Entry existing = entries.get(key);
        if (existing == null) {
            return false;
        }
        long safeNow = Math.max(0L, nowMs);
        int nextAttempts = existing.attemptCount + 1;
        long delay = NativeSaveSync.retryBackoffMs(nextAttempts);
        long nextRetryAt = safeNow > Long.MAX_VALUE - delay ? Long.MAX_VALUE : safeNow + delay;
        Entry updated = existing.withRetryState(
                nextAttempts,
                nextRetryAt,
                safeNow,
                existing.conflict,
                nonNull(reason)
        );
        Map<String, Entry> next = new LinkedHashMap<>(entries);
        next.put(key, updated);
        persist(next);
        replaceEntries(next);
        return true;
    }

    public synchronized boolean markConflict(String canonicalGameId, String reason, long nowMs) {
        String key = normalizeKey(canonicalGameId);
        Entry existing = entries.get(key);
        if (existing == null) {
            return false;
        }
        long safeNow = Math.max(0L, nowMs);
        Entry updated = existing.withRetryState(
                existing.attemptCount,
                existing.nextRetryAtMs,
                safeNow,
                true,
                nonNull(reason)
        );
        Map<String, Entry> next = new LinkedHashMap<>(entries);
        next.put(key, updated);
        persist(next);
        replaceEntries(next);
        return true;
    }

    public synchronized boolean clearConflictAndRetry(String canonicalGameId) {
        String key = normalizeKey(canonicalGameId);
        Entry existing = entries.get(key);
        if (existing == null) {
            return false;
        }
        Entry updated = existing.withRetryState(
                0,
                0L,
                existing.lastAttemptAtMs,
                false,
                ""
        );
        Map<String, Entry> next = new LinkedHashMap<>(entries);
        next.put(key, updated);
        persist(next);
        replaceEntries(next);
        return true;
    }

    public synchronized List<Entry> dueEntries(long nowMs) {
        List<Entry> due = new ArrayList<>();
        for (Entry entry : entries.values()) {
            if (!entry.conflict && entry.nextRetryAtMs <= nowMs) {
                due.add(entry);
            }
        }
        sortDeterministically(due);
        return Collections.unmodifiableList(due);
    }

    public synchronized List<Entry> allEntries() {
        List<Entry> list = new ArrayList<>(entries.values());
        sortDeterministically(list);
        return Collections.unmodifiableList(list);
    }

    public synchronized int pendingCount() {
        return entries.size();
    }

    public synchronized int conflictCount() {
        int count = 0;
        for (Entry entry : entries.values()) {
            if (entry.conflict) count++;
        }
        return count;
    }

    public synchronized Entry get(String canonicalGameId) {
        String key = normalizeKey(canonicalGameId);
        return key.isEmpty() ? null : entries.get(key);
    }

    private void load() {
        if (!queueFile.isFile()) {
            return;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(queueFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                Entry parsed = parseLine(line);
                if (parsed != null) {
                    entries.put(parsed.canonicalGameId, parsed);
                }
            }
        } catch (IOException ignored) {
        }
    }

    private void persist(Map<String, Entry> snapshot) {
        File parent = queueFile.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new UncheckedIOException(new IOException("Não foi possível criar pasta da fila de saves: " + parent));
        }
        File temp = new File(parent, queueFile.getName() + ".tmp");
        try {
            StringBuilder out = new StringBuilder(FILE_HEADER).append('\n');
            for (Entry entry : snapshot.values()) {
                appendEntryLine(out, entry);
            }
            try (FileOutputStream fos = new FileOutputStream(temp)) {
                fos.write(out.toString().getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            }
            moveReplacing(temp, queueFile);
        } catch (IOException error) {
            throw new UncheckedIOException("Falha ao salvar fila offline de saves.", error);
        } finally {
            if (temp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }
    }

    private void replaceEntries(Map<String, Entry> next) {
        entries.clear();
        entries.putAll(next);
    }

    private static void appendEntryLine(StringBuilder out, Entry entry) {
        out.append(escape(entry.canonicalGameId)).append('|')
                .append(escape(entry.linkedGameId)).append('|')
                .append(escape(entry.title)).append('|')
                .append(escape(entry.systemId)).append('|')
                .append(escape(entry.coreId)).append('|')
                .append(escape(entry.coreVersion)).append('|')
                .append(escape(entry.saveFilePath)).append('|')
                .append(escape(entry.manifestFilePath)).append('|')
                .append(escape(entry.saveSha256)).append('|')
                .append(entry.enqueuedAtMs).append('|')
                .append(entry.attemptCount).append('|')
                .append(entry.nextRetryAtMs).append('|')
                .append(entry.lastAttemptAtMs).append('|')
                .append(entry.conflict ? "1" : "0").append('|')
                .append(escape(entry.lastError)).append('\n');
    }

    private static Entry parseLine(String line) {
        List<String> f = splitEscapedLine(line);
        if (f.size() != FIELD_COUNT) {
            return null;
        }
        try {
            long enqueuedAt = Long.parseLong(f.get(9));
            int attempts = Integer.parseInt(f.get(10));
            long nextRetry = Long.parseLong(f.get(11));
            long lastAttempt = Long.parseLong(f.get(12));
            boolean conflict = "1".equals(f.get(13)) || "true".equalsIgnoreCase(f.get(13));
            return new Entry(
                    f.get(0),
                    f.get(1),
                    f.get(2),
                    f.get(3),
                    f.get(4),
                    f.get(5),
                    f.get(6),
                    f.get(7),
                    f.get(8),
                    enqueuedAt,
                    attempts,
                    nextRetry,
                    lastAttempt,
                    conflict,
                    f.get(14)
            );
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String escape(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\') {
                sb.append("\\\\");
            } else if (ch == '|') {
                sb.append("\\|");
            } else if (ch == '\n') {
                sb.append("\\n");
            } else if (ch == '\r') {
                sb.append("\\r");
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static List<String> splitEscapedLine(String line) {
        List<String> fields = new ArrayList<>(FIELD_COUNT);
        StringBuilder current = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (escaped) {
                if (ch == 'n') {
                    current.append('\n');
                } else if (ch == 'r') {
                    current.append('\r');
                } else {
                    current.append(ch);
                }
                escaped = false;
            } else if (ch == '\\') {
                escaped = true;
            } else if (ch == '|') {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        if (escaped) {
            current.append('\\');
        }
        fields.add(current.toString());
        return fields;
    }

    private static void moveReplacing(File source, File destination) throws IOException {
        try {
            Files.move(source.toPath(), destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void sortDeterministically(List<Entry> list) {
        Collections.sort(list, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                int cmp = Long.compare(a.nextRetryAtMs, b.nextRetryAtMs);
                if (cmp != 0) return cmp;
                cmp = Long.compare(a.enqueuedAtMs, b.enqueuedAtMs);
                if (cmp != 0) return cmp;
                return a.canonicalGameId.compareTo(b.canonicalGameId);
            }
        });
    }

    private static String normalizeKey(String canonicalGameId) {
        return canonicalGameId == null ? "" : canonicalGameId.trim();
    }

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }

    private static String nonNullTrimmed(String value) {
        return value == null ? "" : value.trim();
    }
}
