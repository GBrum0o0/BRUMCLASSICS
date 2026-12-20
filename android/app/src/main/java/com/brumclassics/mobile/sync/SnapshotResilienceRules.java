package com.brumclassics.mobile.sync;

/**
 * Pure-JVM snapshot resilience, cache preservation, ETag, and HTTP 423 PROFILE_LOCKED rules.
 */
public final class SnapshotResilienceRules {
    public static final int SNAPSHOT_READ_TIMEOUT_MS = 25_000;
    public static final int MAX_SNAPSHOT_PAGES = 50;
    public static final String PROFILE_LOCKED_CODE = "PROFILE_LOCKED";
    public static final String PROFILE_LOCKED_STATUS = "profile_locked";
    public static final String PROFILE_LOCKED_STATUS_DETAIL = "Perfil bloqueado no PC";
    public static final String PROFILE_LOCKED_MESSAGE =
            "O perfil ativo está bloqueado no computador. Desbloqueie o perfil no Brum Classics Desktop e tente novamente.";
    public static final String EMPTY_SNAPSHOT_PRESERVED_MESSAGE =
            "A resposta vazia foi ignorada para preservar a biblioteca offline.";
    public static final String EMPTY_SNAPSHOT_NOTICE =
            "Conectado ao PC. Uma biblioteca vazia foi ignorada para preservar a cópia offline.";

    private SnapshotResilienceRules() {}

    public static final class HttpErrorDecision {
        public final boolean profileLocked;
        public final boolean clearPairing;
        public final boolean retryCompact;
        public final String status;
        public final String message;

        HttpErrorDecision(boolean profileLocked, boolean clearPairing, boolean retryCompact,
                          String status, String message) {
            this.profileLocked = profileLocked;
            this.clearPairing = clearPairing;
            this.retryCompact = retryCompact;
            this.status = status;
            this.message = message;
        }
    }

    /**
     * Protects the offline library cache against transient empty snapshots unless the server
     * explicitly declares {@code libraryAuthoritativeEmpty == true}.
     */
    public static boolean shouldPreserveCachedLibrary(
            int freshGamesCount,
            boolean hadCachedGames,
            boolean libraryAuthoritativeEmpty) {
        return freshGamesCount <= 0 && hadCachedGames && !libraryAuthoritativeEmpty;
    }

    public static String normalizeEtag(String etag) {
        if (etag == null) return null;
        String trimmed = etag.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * Restores a persisted snapshot ETag only when a non-empty cached snapshot file is present.
     */
    public static String restoredSnapshotEtag(String savedEtag, boolean hasCachedSnapshot) {
        if (!hasCachedSnapshot) return null;
        return normalizeEtag(savedEtag);
    }

    public static String parseSnapshotVersion(String headerValue) {
        if (headerValue == null) return "";
        String clean = headerValue.trim();
        return clean.length() > 32 ? clean.substring(0, 32) : clean;
    }

    public static boolean shouldRetryCompact(int statusCode, String errorCode) {
        if (statusCode == 413) return true;
        if (errorCode == null) return false;
        String upper = errorCode.trim().toUpperCase(java.util.Locale.ROOT);
        return "SNAPSHOT_TOO_LARGE".equals(upper) || "PAYLOAD_TOO_LARGE".equals(upper) || "COMPACT_REQUIRED".equals(upper);
    }

    public static String snapshotPagePath(String cursor, boolean compact) {
        StringBuilder path = new StringBuilder("/v1/snapshot");
        boolean hasQuery = false;
        if (compact) {
            path.append("?compact=1");
            hasQuery = true;
        }
        if (cursor != null && !cursor.trim().isEmpty()) {
            try {
                String encoded = java.net.URLEncoder.encode(cursor.trim(), "UTF-8");
                path.append(hasQuery ? "&" : "?").append("cursor=").append(encoded);
            } catch (Exception ignored) {
                return path.toString();
            }
        }
        return path.toString();
    }

    public static boolean isProfileLockedError(int statusCode, String errorCode) {
        if (statusCode != 423) return false;
        if (errorCode == null || errorCode.trim().isEmpty()) return true;
        String upper = errorCode.trim().toUpperCase(java.util.Locale.ROOT);
        return PROFILE_LOCKED_CODE.equals(upper) || !"GAME_RUNNING".equals(upper);
    }

    public static String profileLockedMessage(String serverMessage) {
        if (serverMessage != null) {
            String clean = serverMessage.trim();
            if (!clean.isEmpty()) {
                return clean.length() > 180 ? clean.substring(0, 180) : clean;
            }
        }
        return PROFILE_LOCKED_MESSAGE;
    }

    public static HttpErrorDecision interpretSnapshotHttpError(int statusCode, String errorCode, String serverMessage) {
        if (statusCode == 401) {
            return new HttpErrorDecision(false, true, false, "offline", "A autorização foi revogada no launcher.");
        }
        if (statusCode == 423) {
            return new HttpErrorDecision(true, false, false, PROFILE_LOCKED_STATUS, profileLockedMessage(serverMessage));
        }
        if (shouldRetryCompact(statusCode, errorCode)) {
            return new HttpErrorDecision(false, false, true, "syncing", "Solicitando snapshot compacto...");
        }
        String fallback = (serverMessage != null && !serverMessage.trim().isEmpty())
                ? serverMessage.trim()
                : "O launcher respondeu com erro " + statusCode + ".";
        return new HttpErrorDecision(false, false, false, "offline", fallback);
    }
}
