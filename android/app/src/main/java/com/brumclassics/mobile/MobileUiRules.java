package com.brumclassics.mobile;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

/** Pure-JVM mobile UI feature flags, greeting, timestamps, library scopes, sorting and animation rules. */
public final class MobileUiRules {
    public static final boolean SHOW_NOTIFICATION_CENTER = false;

    private static final Pattern SPACE_DATETIME_PATTERN = Pattern.compile(
        "^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,9})?$"
    );

    public enum LibraryScope {
        ALL("TODOS"),
        GAMES("JOGOS"),
        CLASSICS("CLASSICS"),
        FAVORITES("FAVORITOS"),
        INSTALLED("INSTALADOS");

        public final String label;

        LibraryScope(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private MobileUiRules() {}

    /** Returns Portuguese time-of-day greeting matching iOS HomeView, normalizing hour modulo 24. */
    public static String greetingForHour(int hourOfDay) {
        int hour = Math.floorMod(hourOfDay, 24);
        if (hour < 12) return "Bom dia.";
        if (hour < 18) return "Boa tarde.";
        return "Boa noite.";
    }

    /** Parses ISO-8601 timestamps (Instant, offset, local date/time) into epoch ms, or 0L on invalid input. */
    public static long parseIsoTimestampMs(String iso) {
        if (iso == null) return 0L;
        String trimmed = iso.trim();
        if (trimmed.isEmpty()) return 0L;
        try {
            return Instant.parse(trimmed).toEpochMilli();
        } catch (Exception ignored) {}
        try {
            return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli();
        } catch (Exception ignored) {}
        try {
            if (SPACE_DATETIME_PATTERN.matcher(trimmed).matches()) {
                return LocalDateTime.parse(trimmed.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli();
            }
            return LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (Exception ignored) {}
        try {
            return LocalDate.parse(trimmed).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        } catch (Exception ignored) {}
        return 0L;
    }

    /** Chooses whether local mobile play or PC play is latest, returning "local", "pc", or "none". */
    public static String latestPlayedSource(long localLastPlayedMs, long pcLastPlayedMs) {
        long local = Math.max(0L, localLastPlayedMs);
        long pc = Math.max(0L, pcLastPlayedMs);
        if (local == 0L && pc == 0L) return "none";
        if (local > pc) return "local";
        return "pc";
    }

    /** Evaluates whether a library item matches the selected LibraryScope chip. */
    public static boolean matchesScope(LibraryScope scope, String category, boolean favorite, boolean installed) {
        if (scope == null || scope == LibraryScope.ALL) return true;
        String cleanCategory = category == null ? "" : category.trim();
        switch (scope) {
            case GAMES:
                return !"classic".equalsIgnoreCase(cleanCategory);
            case CLASSICS:
                return "classic".equalsIgnoreCase(cleanCategory);
            case FAVORITES:
                return favorite;
            case INSTALLED:
                return installed;
            case ALL:
            default:
                return true;
        }
    }

    /** Sorts achievement entries matching iOS AchievementsView: highest progress first when closestFirst, then title asc. */
    public static <T> List<T> sortAchievements(
            List<T> items,
            boolean closestFirst,
            ToIntFunction<T> progressPercent,
            Function<T, String> titleFn) {
        if (items == null || items.isEmpty()) return Collections.emptyList();
        List<T> copy = new ArrayList<>(items.size());
        for (T item : items) {
            if (item != null) copy.add(item);
        }
        if (copy.isEmpty()) return Collections.emptyList();

        Collections.sort(copy, new Comparator<T>() {
            @Override
            public int compare(T a, T b) {
                if (closestFirst && progressPercent != null) {
                    int pA = progressPercent.applyAsInt(a);
                    int pB = progressPercent.applyAsInt(b);
                    if (pA != pB) {
                        return Integer.compare(pB, pA);
                    }
                }
                String titleA = safeTitle(titleFn, a);
                String titleB = safeTitle(titleFn, b);
                int cmp = GamingModeRules.normalizeSearch(titleA).compareTo(GamingModeRules.normalizeSearch(titleB));
                if (cmp != 0) return cmp;
                cmp = titleA.compareToIgnoreCase(titleB);
                if (cmp != 0) return cmp;
                return titleA.compareTo(titleB);
            }
        });
        return Collections.unmodifiableList(copy);
    }

    /** Returns true only when both the user preference and system animators are enabled. */
    public static boolean shouldAnimate(boolean smoothAnimationsPref, boolean systemAnimatorsEnabled) {
        return smoothAnimationsPref && systemAnimatorsEnabled;
    }

    /** Appends a quick tactical stamp token to Companion notes, clamping at 6000 chars. */
    public static String appendCompanionNoteStamp(String current, String stampToken) {
        return appendCompanionNoteStamp(current, stampToken, LocalTime.now());
    }

    static String appendCompanionNoteStamp(String current, String stampToken, LocalTime now) {
        String base = current == null ? "" : current;
        if (base.length() >= 6000) {
            return base.substring(0, 6000);
        }
        String prefix;
        if ("checklist".equals(stampToken)) {
            prefix = "[ ] ";
        } else if ("checkpoint".equals(stampToken)) {
            prefix = "• ";
        } else if ("timestamp".equals(stampToken)) {
            LocalTime t = now == null ? LocalTime.NOON : now;
            prefix = "[" + t.format(DateTimeFormatter.ofPattern("HH:mm")) + "] ";
        } else {
            return base;
        }
        String separator = (base.isEmpty() || base.endsWith("\n")) ? "" : "\n";
        String combined = base + separator + prefix;
        return combined.length() > 6000 ? combined.substring(0, 6000) : combined;
    }

    private static <T> String safeTitle(Function<T, String> titleFn, T item) {
        if (titleFn == null || item == null) return "";
        String value = titleFn.apply(item);
        return value == null ? "" : value;
    }
}
