package com.brumclassics.mobile;

import com.brumclassics.mobile.MobileUiRules.LibraryScope;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class MobileUiRulesTest {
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

    private static final class AchievementEntry {
        final String title;
        final int progress;

        AchievementEntry(String title, int progress) {
            this.title = title;
            this.progress = progress;
        }
    }

    public static void main(String[] args) {
        // 1. Feature flag parity
        check(!MobileUiRules.SHOW_NOTIFICATION_CENTER, "SHOW_NOTIFICATION_CENTER must be false");

        // 2. Greeting boundaries 0..23 + wraparound
        for (int h = 0; h < 24; h++) {
            String expected = h < 12 ? "Bom dia." : (h < 18 ? "Boa tarde." : "Boa noite.");
            checkEquals(expected, MobileUiRules.greetingForHour(h), "greeting for hour " + h);
        }
        checkEquals("Bom dia.", MobileUiRules.greetingForHour(24), "hour 24 wraps to 0");
        checkEquals("Boa tarde.", MobileUiRules.greetingForHour(40), "hour 40 wraps to 16");
        checkEquals("Boa noite.", MobileUiRules.greetingForHour(-1), "hour -1 wraps to 23");
        checkEquals("Bom dia.", MobileUiRules.greetingForHour(-13), "hour -13 wraps to 11");

        // 3. ISO timestamp parsing
        long baseUtc = MobileUiRules.parseIsoTimestampMs("2026-10-10T12:00:00Z");
        long fracUtc = MobileUiRules.parseIsoTimestampMs("2026-10-10T12:00:00.250Z");
        long offsetUtc = MobileUiRules.parseIsoTimestampMs("2026-10-10T09:00:00-03:00");
        long localDateTime = MobileUiRules.parseIsoTimestampMs("2026-10-10T12:00:00");
        long dateOnly = MobileUiRules.parseIsoTimestampMs("2026-10-10");
        long spaceDateTime = MobileUiRules.parseIsoTimestampMs("2026-10-10 12:00:00");
        check(baseUtc > 0L, "UTC instant parsed");
        checkEquals(baseUtc + 250L, fracUtc, "fractional milliseconds preserved");
        checkEquals(baseUtc, offsetUtc, "offset normalized to UTC epoch ms");
        checkEquals(baseUtc, localDateTime, "local datetime defaults to UTC");
        check(dateOnly > 0L && dateOnly < baseUtc, "date-only parses as start of day UTC");
        checkEquals(baseUtc, spaceDateTime, "space-separated datetime parsed");
        checkEquals(0L, MobileUiRules.parseIsoTimestampMs(null), "null timestamp -> 0L");
        checkEquals(0L, MobileUiRules.parseIsoTimestampMs("   "), "blank timestamp -> 0L");
        checkEquals(0L, MobileUiRules.parseIsoTimestampMs("not-a-date"), "invalid timestamp -> 0L");
        checkEquals(0L, MobileUiRules.parseIsoTimestampMs("999999999-01-01T00:00:00Z"), "overflow timestamp -> 0L");

        // 4. latestPlayedSource
        checkEquals("none", MobileUiRules.latestPlayedSource(0L, 0L), "none when neither played");
        checkEquals("none", MobileUiRules.latestPlayedSource(-10L, -1L), "none on negative timestamps");
        checkEquals("local", MobileUiRules.latestPlayedSource(1000L, 0L), "local only");
        checkEquals("pc", MobileUiRules.latestPlayedSource(0L, 1000L), "pc only");
        checkEquals("local", MobileUiRules.latestPlayedSource(5000L, 2000L), "local newer than pc");
        checkEquals("pc", MobileUiRules.latestPlayedSource(2000L, 5000L), "pc newer than local");
        checkEquals("pc", MobileUiRules.latestPlayedSource(3000L, 3000L), "tie defaults to pc like iOS");

        // 5. LibraryScope labels & matchesScope
        checkEquals("TODOS", LibraryScope.ALL.label, "ALL label");
        checkEquals("JOGOS", LibraryScope.GAMES.label, "GAMES label");
        checkEquals("CLASSICS", LibraryScope.CLASSICS.label, "CLASSICS label");
        checkEquals("FAVORITOS", LibraryScope.FAVORITES.label, "FAVORITES label");
        checkEquals("INSTALADOS", LibraryScope.INSTALLED.label, "INSTALLED label");

        check(MobileUiRules.matchesScope(LibraryScope.ALL, "classic", false, false), "ALL matches classic");
        check(MobileUiRules.matchesScope(LibraryScope.ALL, "modern", false, false), "ALL matches modern");
        check(MobileUiRules.matchesScope(LibraryScope.GAMES, "modern", false, false), "GAMES matches modern");
        check(MobileUiRules.matchesScope(LibraryScope.GAMES, null, false, false), "GAMES matches null category");
        check(!MobileUiRules.matchesScope(LibraryScope.GAMES, "classic", true, true), "GAMES excludes classic");
        check(!MobileUiRules.matchesScope(LibraryScope.GAMES, "CLASSIC", true, true), "GAMES excludes CLASSIC case-insensitively");
        check(MobileUiRules.matchesScope(LibraryScope.CLASSICS, "classic", false, false), "CLASSICS matches classic");
        check(MobileUiRules.matchesScope(LibraryScope.CLASSICS, "Classic", false, false), "CLASSICS matches Classic");
        check(!MobileUiRules.matchesScope(LibraryScope.CLASSICS, "modern", true, true), "CLASSICS excludes modern");
        check(MobileUiRules.matchesScope(LibraryScope.FAVORITES, "modern", true, false), "FAVORITES matches true");
        check(!MobileUiRules.matchesScope(LibraryScope.FAVORITES, "classic", false, true), "FAVORITES excludes false");
        check(MobileUiRules.matchesScope(LibraryScope.INSTALLED, "modern", false, true), "INSTALLED matches true");
        check(!MobileUiRules.matchesScope(LibraryScope.INSTALLED, "classic", true, false), "INSTALLED excludes false");
        check(MobileUiRules.matchesScope(null, "modern", false, false), "null scope defaults to true");

        // 6. sortAchievements both orders & immutability
        List<AchievementEntry> input = Arrays.asList(
            new AchievementEntry("Zelda", 40),
            new AchievementEntry("Águia", 40),
            new AchievementEntry("Chrono Trigger", 90),
            new AchievementEntry("Pokémon FireRed", 10),
            new AchievementEntry("Portal", 100)
        );
        List<AchievementEntry> snapshot = new ArrayList<>(input);

        List<AchievementEntry> closest = MobileUiRules.sortAchievements(
            input, true, a -> a.progress, a -> a.title
        );
        checkEquals(Arrays.asList("Portal", "Chrono Trigger", "Águia", "Zelda", "Pokémon FireRed"),
            titlesOf(closest), "closestFirst sorts by progress desc, then accent-insensitive title asc");

        List<AchievementEntry> alpha = MobileUiRules.sortAchievements(
            input, false, a -> a.progress, a -> a.title
        );
        checkEquals(Arrays.asList("Águia", "Chrono Trigger", "Pokémon FireRed", "Portal", "Zelda"),
            titlesOf(alpha), "closestFirst=false sorts strictly by title asc");

        checkEquals(titlesOf(snapshot), titlesOf(input), "sortAchievements does not mutate caller list");
        check(MobileUiRules.sortAchievements(Collections.<AchievementEntry>emptyList(), true, a -> a.progress, a -> a.title).isEmpty(),
            "empty list returns empty");
        check(MobileUiRules.sortAchievements(null, true, null, null).isEmpty(),
            "null list handled safely");

        // 7. shouldAnimate truth table
        check(MobileUiRules.shouldAnimate(true, true), "animate when pref and system enabled");
        check(!MobileUiRules.shouldAnimate(true, false), "do not animate when system animators disabled");
        check(!MobileUiRules.shouldAnimate(false, true), "do not animate when pref disabled");
        check(!MobileUiRules.shouldAnimate(false, false), "do not animate when both disabled");

        // 8. appendCompanionNoteStamp formatting & 6000-char clamp
        checkEquals("[ ] ", MobileUiRules.appendCompanionNoteStamp("", "checklist", java.time.LocalTime.of(21, 5)), "empty checklist stamp");
        checkEquals("Chefe norte\n• ", MobileUiRules.appendCompanionNoteStamp("Chefe norte", "checkpoint", java.time.LocalTime.of(21, 5)), "newline inserted before checkpoint");
        checkEquals("Linha 1\n[21:05] ", MobileUiRules.appendCompanionNoteStamp("Linha 1\n", "timestamp", java.time.LocalTime.of(21, 5)), "timestamp formatted HH:mm");
        StringBuilder maxed = new StringBuilder(6000);
        for (int i = 0; i < 6000; i++) maxed.append('Z');
        checkEquals(6000, MobileUiRules.appendCompanionNoteStamp(maxed.toString(), "checklist", java.time.LocalTime.of(21, 5)).length(), "clamp preserves 6000 max length");

        System.out.println("MobileUiRulesTest: PASS (" + checks + " checks)");
    }

    private static List<String> titlesOf(List<AchievementEntry> entries) {
        List<String> out = new ArrayList<>(entries.size());
        for (AchievementEntry e : entries) {
            out.add(e.title);
        }
        return out;
    }
}
