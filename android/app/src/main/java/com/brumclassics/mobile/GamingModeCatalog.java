package com.brumclassics.mobile;

import com.brumclassics.mobile.classics.ClassicsRules;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure-JVM Gaming Mode catalog unification across Local, PC, Google Drive and multi-disc sets. */
public final class GamingModeCatalog {
    private static final Pattern M3U_EXTENSION_PATTERN = Pattern.compile("(?i)\\.m3u$");
    private static final Pattern DISC_NUMBER_PATTERN = Pattern.compile(
        "(?:^|[\\s(\\[_.:|\\-\u2013])(?:disco?|disk|cd|gd)[-_\\s.]*(0?[1-9]|1[0-9])(?:\\s+(?:of|de)\\s+\\d{1,2})?(?=$|[\\s)\\]_.,:|\\-\u2013])",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern N_OF_M_PATTERN = Pattern.compile(
        "[(\\[]\\s*(?:(?:disco?|disk|cd|gd)[-_\\s.]*)?(0?[1-9]|1[0-9])\\s+(?:of|de)\\s+\\d{1,2}\\s*[)\\]]",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SIDE_PATTERN = Pattern.compile(
        "(?:^|[\\s(\\[_.:|\\-\u2013])side[-_\\s.]*([ab])(?=$|[\\s)\\]_.,:|\\-\u2013])",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern STRIP_BRACKETED_DISC_PATTERN = Pattern.compile(
        "(?:\\s*[\\-\u2013:|]\\s*)?[(\\[]\\s*(?:(?:disco?|disk|cd|gd)[-_\\s.]*(?:0?[1-9]|1[0-9])(?:\\s+(?:of|de)\\s+\\d{1,2})?|(?:0?[1-9]|1[0-9])\\s+(?:of|de)\\s+\\d{1,2}|side[-_\\s.]*[ab])\\s*[)\\]]",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern STRIP_UNBRACKETED_DISC_PATTERN = Pattern.compile(
        "(?:^|[\\s_.:|\\-\u2013])(?:\\s*[\\-\u2013:|]\\s*)?(?:(?:disco?|disk|cd|gd)[-_\\s.]*(?:0?[1-9]|1[0-9])(?:\\s+(?:of|de)\\s+\\d{1,2})?|side[-_\\s.]*[ab])(?=$|[\\s_.,:|\\-\u2013])",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TRAILING_SPACE_BEFORE_EXT = Pattern.compile("\\s+(\\.[a-zA-Z0-9]{2,5})$");

    private static final Comparator<Descriptor> TITLE_ASC_COMPARATOR = new Comparator<Descriptor>() {
        @Override
        public int compare(Descriptor a, Descriptor b) {
            int cmp = GamingModeRules.normalizeSearch(a.title)
                .compareTo(GamingModeRules.normalizeSearch(b.title));
            if (cmp != 0) return cmp;
            cmp = a.title.compareToIgnoreCase(b.title);
            if (cmp != 0) return cmp;
            cmp = a.title.compareTo(b.title);
            if (cmp != 0) return cmp;
            cmp = a.consoleKey.compareTo(b.consoleKey);
            if (cmp != 0) return cmp;
            return a.key.compareTo(b.key);
        }
    };

    private GamingModeCatalog() {}

    /** Immutable catalog source item coming from local storage, PC launcher, or Google Drive. */
    public static final class Source {
        public final String kind;
        public final String id;
        public final String title;
        public final String systemId;
        public final String fileName;
        public final String relativePath;
        public final long lastPlayedAtMs;
        public final long sizeBytes;

        public Source(String kind, String id, String title, String systemId,
                      String fileName, String relativePath, long lastPlayedAtMs, long sizeBytes) {
            this.kind = kind == null ? "" : kind.trim().toLowerCase(Locale.ROOT);
            this.id = id == null ? "" : id;
            this.title = title == null ? "" : title;
            this.systemId = systemId == null ? "" : systemId;
            this.fileName = fileName == null ? "" : fileName;
            this.relativePath = relativePath == null ? "" : relativePath;
            this.lastPlayedAtMs = Math.max(0L, lastPlayedAtMs);
            this.sizeBytes = Math.max(0L, sizeBytes);
        }
    }

    /** Represents one logical disc (or unnumbered single-disc entry) unified across sources. */
    public static final class Disc {
        public final int number;
        public final Source local;
        public final Source drive;
        public final Source pc;
        public final String label;

        public Disc(int number, Source local, Source drive, Source pc, String label) {
            this.number = Math.max(0, number);
            this.local = local;
            this.drive = drive;
            this.pc = pc;
            this.label = label == null ? "" : label;
        }
    }

    /** Unified game descriptor grouping Local, PC, Drive and Discs 1..N under one canonical key. */
    public static final class Descriptor {
        public final String key;
        public final String title;
        public final String consoleKey;
        public final List<Source> local;
        public final List<Source> pc;
        public final List<Source> drive;
        public final List<Disc> discs;
        public final long lastPlayedAtMs;
        public final boolean playableLocally;
        public final boolean multiDisc;

        public Descriptor(String key, String title, String consoleKey,
                          List<Source> local, List<Source> pc, List<Source> drive,
                          List<Disc> discs, long lastPlayedAtMs,
                          boolean playableLocally, boolean multiDisc) {
            this.key = key == null ? "" : key;
            this.title = title == null ? "" : title;
            this.consoleKey = consoleKey == null ? "unidentified" : consoleKey;
            this.local = local == null ? Collections.<Source>emptyList() : Collections.unmodifiableList(new ArrayList<>(local));
            this.pc = pc == null ? Collections.<Source>emptyList() : Collections.unmodifiableList(new ArrayList<>(pc));
            this.drive = drive == null ? Collections.<Source>emptyList() : Collections.unmodifiableList(new ArrayList<>(drive));
            this.discs = discs == null ? Collections.<Disc>emptyList() : Collections.unmodifiableList(new ArrayList<>(discs));
            this.lastPlayedAtMs = Math.max(0L, lastPlayedAtMs);
            this.playableLocally = playableLocally;
            this.multiDisc = multiDisc;
        }
    }

    /** Immutable favorites set with lossless line-escaped serialization and JSON-array fallback parsing. */
    public static final class Favorites {
        public static final Favorites EMPTY = new Favorites(Collections.<String>emptySet());

        public final Set<String> keys;

        public Favorites() {
            this(Collections.<String>emptySet());
        }

        public Favorites(Collection<String> keys) {
            TreeSet<String> clean = new TreeSet<>();
            if (keys != null) {
                for (String key : keys) {
                    if (key != null && !key.trim().isEmpty()) {
                        clean.add(key);
                    }
                }
            }
            this.keys = Collections.unmodifiableSet(clean);
        }

        public boolean contains(String key) {
            return key != null && keys.contains(key);
        }

        public Favorites toggled(String key) {
            if (key == null || key.trim().isEmpty()) return this;
            TreeSet<String> next = new TreeSet<>(keys);
            if (!next.remove(key)) {
                next.add(key);
            }
            return new Favorites(next);
        }

        public String serialize() {
            if (keys.isEmpty()) return "";
            StringBuilder out = new StringBuilder();
            boolean first = true;
            for (String key : keys) {
                if (!first) out.append('\n');
                first = false;
                out.append(escapeLine(key));
            }
            return out.toString();
        }

        public static Favorites parse(String raw) {
            if (raw == null) return EMPTY;
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || "null".equals(trimmed)) return EMPTY;
            if (trimmed.startsWith("[")) {
                return new Favorites(parseJsonArray(trimmed));
            }
            if (trimmed.startsWith("{")) {
                return EMPTY;
            }
            String[] lines = raw.split("\\r?\\n");
            TreeSet<String> parsed = new TreeSet<>();
            for (String line : lines) {
                String value = unescapeLine(line);
                if (!value.trim().isEmpty()) {
                    parsed.add(value);
                }
            }
            return parsed.isEmpty() ? EMPTY : new Favorites(parsed);
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof Favorites)) return false;
            return Objects.equals(keys, ((Favorites) obj).keys);
        }

        @Override
        public int hashCode() {
            return keys.hashCode();
        }

        private static String escapeLine(String value) {
            StringBuilder sb = new StringBuilder(value.length());
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (i == 0 && (c == '[' || c == '{')) {
                    sb.append('\\').append(c);
                } else if (c == '\\') {
                    sb.append("\\\\");
                } else if (c == '\n') {
                    sb.append("\\n");
                } else if (c == '\r') {
                    sb.append("\\r");
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private static String unescapeLine(String line) {
            if (line == null || line.isEmpty()) return "";
            StringBuilder sb = new StringBuilder(line.length());
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (c == '\\' && i + 1 < line.length()) {
                    char next = line.charAt(++i);
                    if (next == 'n') sb.append('\n');
                    else if (next == 'r') sb.append('\r');
                    else if (next == '\\') sb.append('\\');
                    else if (next == '[' || next == '{') sb.append(next);
                    else {
                        sb.append('\\').append(next);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private static List<String> parseJsonArray(String trimmed) {
            if (!trimmed.endsWith("]")) return Collections.emptyList();
            List<String> out = new ArrayList<>();
            int i = 1;
            int end = trimmed.length() - 1;
            boolean expectValueOrEnd = true;
            while (i < end) {
                i = skipWhitespace(trimmed, i, end);
                if (i >= end) break;
                char c = trimmed.charAt(i);
                if (!expectValueOrEnd) {
                    if (c == ',') {
                        i++;
                        i = skipWhitespace(trimmed, i, end);
                        if (i >= end) return Collections.emptyList(); // Trailing comma
                        expectValueOrEnd = true;
                        continue;
                    }
                    return Collections.emptyList();
                }
                if (c == '"') {
                    int[] nextIdx = new int[1];
                    String str = readJsonString(trimmed, i, end, nextIdx);
                    if (str == null) return Collections.emptyList();
                    if (!str.trim().isEmpty()) {
                        out.add(str);
                    }
                    i = nextIdx[0];
                    expectValueOrEnd = false;
                } else if (c == '[' || c == '{') {
                    int next = skipBalancedJson(trimmed, i, end);
                    if (next < 0) return Collections.emptyList();
                    i = next;
                    expectValueOrEnd = false;
                } else {
                    int next = skipJsonScalar(trimmed, i, end);
                    if (next < 0) return Collections.emptyList();
                    i = next;
                    expectValueOrEnd = false;
                }
            }
            if (expectValueOrEnd && !out.isEmpty()) {
                return Collections.emptyList();
            }
            return out;
        }

        private static int skipWhitespace(String s, int i, int end) {
            while (i < end) {
                char c = s.charAt(i);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') i++;
                else break;
            }
            return i;
        }

        private static String readJsonString(String s, int startQuote, int end, int[] nextIdx) {
            StringBuilder sb = new StringBuilder();
            int i = startQuote + 1;
            while (i < end) {
                char c = s.charAt(i++);
                if (c == '"') {
                    nextIdx[0] = i;
                    return sb.toString();
                }
                if (c == '\\') {
                    if (i >= end) return null;
                    char esc = s.charAt(i++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (i + 4 > end) return null;
                            String hex = s.substring(i, i + 4);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException e) {
                                return null;
                            }
                            i += 4;
                            break;
                        default:
                            return null;
                    }
                } else if (c < 0x20) {
                    return null;
                } else {
                    sb.append(c);
                }
            }
            return null;
        }

        private static int skipBalancedJson(String s, int start, int end) {
            int depth = 0;
            int i = start;
            while (i < end) {
                char c = s.charAt(i);
                if (c == '"') {
                    int[] next = new int[1];
                    if (readJsonString(s, i, end, next) == null) return -1;
                    i = next[0];
                    continue;
                }
                if (c == '[' || c == '{') depth++;
                else if (c == ']' || c == '}') {
                    depth--;
                    if (depth == 0) return i + 1;
                }
                i++;
            }
            return -1;
        }

        private static int skipJsonScalar(String s, int start, int end) {
            int i = start;
            while (i < end) {
                char c = s.charAt(i);
                if (c == ',' || c == ' ' || c == '\t' || c == '\n' || c == '\r') break;
                i++;
            }
            if (i == start) return -1;
            String token = s.substring(start, i);
            if ("true".equals(token) || "false".equals(token) || "null".equals(token)) return i;
            if (token.matches("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")) return i;
            return -1;
        }
    }

    /** Extracts a 1-based disc number from a title or filename; returns null for .m3u or single-disc titles. */
    public static Integer extractDiscNumber(String titleOrFilename) {
        if (titleOrFilename == null) return null;
        String trimmed = titleOrFilename.trim();
        if (trimmed.isEmpty() || isM3uPlaylist(trimmed)) return null;

        Matcher discMatcher = DISC_NUMBER_PATTERN.matcher(trimmed);
        if (discMatcher.find()) {
            return parseDiscInt(discMatcher.group(1));
        }
        Matcher nOfMMatcher = N_OF_M_PATTERN.matcher(trimmed);
        if (nOfMMatcher.find()) {
            return parseDiscInt(nOfMMatcher.group(1));
        }
        Matcher sideMatcher = SIDE_PATTERN.matcher(trimmed);
        if (sideMatcher.find()) {
            String side = sideMatcher.group(1).toUpperCase(Locale.ROOT);
            if ("A".equals(side)) return 1;
            if ("B".equals(side)) return 2;
        }
        return null;
    }

    /** Strips disc/side markers and .m3u playlist extension while preserving the base title cleanly. */
    public static String stripDiscSuffix(String title) {
        if (title == null) return "";
        String value = title.trim();
        if (value.isEmpty()) return "";
        value = M3U_EXTENSION_PATTERN.matcher(value).replaceFirst("");
        value = STRIP_BRACKETED_DISC_PATTERN.matcher(value).replaceAll(" ");
        value = STRIP_UNBRACKETED_DISC_PATTERN.matcher(value).replaceAll(" ");
        value = TRAILING_SPACE_BEFORE_EXT.matcher(value).replaceAll("$1");
        value = value.replaceAll("\\s+", " ").trim();
        value = value.replaceAll("^[\\s\\-\u2013:|_]+|[\\s\\-\u2013:|_]+$", "").trim();
        return value;
    }

    /** Groups Local, PC, Drive and multi-disc sources into unified sorted descriptors. */
    public static List<Descriptor> build(List<Source> sources) {
        if (sources == null || sources.isEmpty()) return Collections.emptyList();

        Map<String, GroupAccumulator> groups = new LinkedHashMap<>();
        for (Source source : sources) {
            if (source == null) continue;
            if (!"local".equals(source.kind) && !"pc".equals(source.kind) && !"drive".equals(source.kind)) {
                continue;
            }
            String titleOrFilename = !source.title.trim().isEmpty() ? source.title : source.fileName;
            String baseTitle = ClassicsRules.normalizedTitle(stripDiscSuffix(titleOrFilename));
            if (baseTitle.isEmpty() && !source.fileName.trim().isEmpty()) {
                baseTitle = ClassicsRules.normalizedTitle(stripDiscSuffix(source.fileName));
            }
            if (baseTitle.isEmpty()) {
                baseTitle = GamingModeRules.normalizeSearch(stripDiscSuffix(titleOrFilename));
            }
            if (baseTitle.isEmpty()) {
                baseTitle = "id:" + source.id;
            }
            String consoleKey = GamingModeRules.canonicalConsoleKey(source.systemId);
            String key = baseTitle + "|" + consoleKey;

            GroupAccumulator group = groups.get(key);
            if (group == null) {
                group = new GroupAccumulator(key, consoleKey);
                groups.put(key, group);
            }
            group.add(source);
        }

        List<Descriptor> descriptors = new ArrayList<>(groups.size());
        for (GroupAccumulator group : groups.values()) {
            descriptors.add(group.buildDescriptor());
        }
        Collections.sort(descriptors, TITLE_ASC_COMPARATOR);
        return Collections.unmodifiableList(descriptors);
    }

    /** Returns ONLY favorited items first, followed by played items (lastPlayedAtMs > 0), capped at limit. */
    public static List<Descriptor> recent(List<Descriptor> all, Set<String> favoriteKeys, int limit) {
        if (all == null || all.isEmpty() || limit <= 0) return Collections.emptyList();

        List<Descriptor> favorites = new ArrayList<>();
        List<Descriptor> played = new ArrayList<>();
        for (Descriptor item : all) {
            if (item == null) continue;
            if (isFavorite(item, favoriteKeys)) {
                favorites.add(item);
            } else if (item.lastPlayedAtMs > 0L) {
                played.add(item);
            }
        }

        Comparator<Descriptor> recentOrder = new Comparator<Descriptor>() {
            @Override
            public int compare(Descriptor a, Descriptor b) {
                int cmp = Long.compare(b.lastPlayedAtMs, a.lastPlayedAtMs);
                return cmp != 0 ? cmp : TITLE_ASC_COMPARATOR.compare(a, b);
            }
        };

        Collections.sort(favorites, recentOrder);
        Collections.sort(played, recentOrder);

        List<Descriptor> result = new ArrayList<>(Math.min(limit, favorites.size() + played.size()));
        for (Descriptor fav : favorites) {
            if (result.size() >= limit) break;
            result.add(fav);
        }
        for (Descriptor item : played) {
            if (result.size() >= limit) break;
            result.add(item);
        }
        return Collections.unmodifiableList(result);
    }

    /** Returns all descriptors sorted deterministically by title ascending. */
    public static List<Descriptor> library(List<Descriptor> all) {
        if (all == null || all.isEmpty()) return Collections.emptyList();
        List<Descriptor> copy = new ArrayList<>(all.size());
        for (Descriptor item : all) {
            if (item != null) copy.add(item);
        }
        Collections.sort(copy, TITLE_ASC_COMPARATOR);
        return Collections.unmodifiableList(copy);
    }

    public static boolean isFavorite(Descriptor descriptor, Set<String> favoriteKeys) {
        if (descriptor == null || favoriteKeys == null || favoriteKeys.isEmpty()) return false;
        if (favoriteKeys.contains(descriptor.key) || favoriteKeys.contains("canon:" + descriptor.key)) {
            return true;
        }
        return containsAnySourceKey(descriptor.local, favoriteKeys)
            || containsAnySourceKey(descriptor.pc, favoriteKeys)
            || containsAnySourceKey(descriptor.drive, favoriteKeys);
    }

    private static boolean containsAnySourceKey(List<Source> sources, Set<String> favoriteKeys) {
        for (Source s : sources) {
            if (favoriteKeys.contains(s.kind + ":" + s.id)) return true;
            if (s.id.indexOf(':') >= 0 && favoriteKeys.contains(s.id)) return true;
        }
        return false;
    }

    private static boolean isM3uPlaylist(String text) {
        return text != null && text.trim().toLowerCase(Locale.ROOT).endsWith(".m3u");
    }

    private static Integer parseDiscInt(String raw) {
        try {
            int parsed = Integer.parseInt(raw);
            return parsed > 0 ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static int discNumberOf(Source source) {
        if (isM3uPlaylist(source.fileName) || isM3uPlaylist(source.title)) {
            return 0;
        }
        Integer fromFile = extractDiscNumber(source.fileName);
        if (fromFile != null) return fromFile;
        Integer fromTitle = extractDiscNumber(source.title);
        return fromTitle != null ? fromTitle : 0;
    }

    private static int formatPriorityRank(Source source) {
        String ext = ClassicsRules.extension(source.fileName);
        switch (ext) {
            case "m3u": return 0;
            case "cue": return 1;
            case "chd": return 2;
            case "pbp": return 3;
            case "iso": return 4;
            default: return 5;
        }
    }

    private static final Comparator<Source> SOURCE_ORDER_COMPARATOR = new Comparator<Source>() {
        @Override
        public int compare(Source a, Source b) {
            int cmp = Integer.compare(discNumberOf(a), discNumberOf(b));
            if (cmp != 0) return cmp;
            cmp = Integer.compare(formatPriorityRank(a), formatPriorityRank(b));
            if (cmp != 0) return cmp;
            cmp = a.fileName.compareToIgnoreCase(b.fileName);
            if (cmp != 0) return cmp;
            cmp = a.title.compareToIgnoreCase(b.title);
            if (cmp != 0) return cmp;
            return a.id.compareTo(b.id);
        }
    };

    private static final class GroupAccumulator {
        final String key;
        final String consoleKey;
        final List<Source> local = new ArrayList<>();
        final List<Source> pc = new ArrayList<>();
        final List<Source> drive = new ArrayList<>();
        long maxLastPlayedMs = 0L;

        GroupAccumulator(String key, String consoleKey) {
            this.key = key;
            this.consoleKey = consoleKey;
        }

        void add(Source source) {
            if ("local".equals(source.kind)) local.add(source);
            else if ("pc".equals(source.kind)) pc.add(source);
            else if ("drive".equals(source.kind)) drive.add(source);
            if (source.lastPlayedAtMs > maxLastPlayedMs) {
                maxLastPlayedMs = source.lastPlayedAtMs;
            }
        }

        Descriptor buildDescriptor() {
            Collections.sort(local, SOURCE_ORDER_COMPARATOR);
            Collections.sort(pc, SOURCE_ORDER_COMPARATOR);
            Collections.sort(drive, SOURCE_ORDER_COMPARATOR);

            String displayTitle = resolveDisplayTitle();
            List<Disc> discs = buildDiscs();
            boolean multiDisc = isMultiDisc(discs);
            return new Descriptor(
                key,
                displayTitle,
                consoleKey,
                local,
                pc,
                drive,
                discs,
                maxLastPlayedMs,
                !local.isEmpty(),
                multiDisc
            );
        }

        private String resolveDisplayTitle() {
            Source primary = !local.isEmpty() ? local.get(0) : (!pc.isEmpty() ? pc.get(0) : (!drive.isEmpty() ? drive.get(0) : null));
            if (primary == null) return "";
            String candidate = stripDiscSuffix(primary.title);
            if (!candidate.isEmpty()) return candidate;
            String cleanedFile = ClassicsRules.cleanTitle(stripDiscSuffix(primary.fileName));
            if (!cleanedFile.isEmpty()) return cleanedFile;
            String rawFile = stripDiscSuffix(primary.fileName);
            return !rawFile.isEmpty() ? rawFile : primary.id;
        }

        private List<Disc> buildDiscs() {
            Map<Integer, List<Source>> localByDisc = new HashMap<>();
            Map<Integer, List<Source>> driveByDisc = new HashMap<>();
            Map<Integer, List<Source>> pcByDisc = new HashMap<>();
            TreeSet<Integer> discNumbers = new TreeSet<>();

            for (Source s : local) {
                int num = discNumberOf(s);
                discNumbers.add(num);
                localByDisc.computeIfAbsent(num, k -> new ArrayList<Source>()).add(s);
            }
            for (Source s : drive) {
                int num = discNumberOf(s);
                discNumbers.add(num);
                driveByDisc.computeIfAbsent(num, k -> new ArrayList<Source>()).add(s);
            }
            for (Source s : pc) {
                int num = discNumberOf(s);
                discNumbers.add(num);
                pcByDisc.computeIfAbsent(num, k -> new ArrayList<Source>()).add(s);
            }

            List<Disc> discs = new ArrayList<>();
            for (int num : discNumbers) {
                List<Source> lList = localByDisc.getOrDefault(num, Collections.<Source>emptyList());
                List<Source> dList = driveByDisc.getOrDefault(num, Collections.<Source>emptyList());
                List<Source> pList = pcByDisc.getOrDefault(num, Collections.<Source>emptyList());
                int count = Math.max(lList.size(), Math.max(dList.size(), pList.size()));
                for (int i = 0; i < count; i++) {
                    Source lSrc = i < lList.size() ? lList.get(i) : null;
                    Source dSrc = i < dList.size() ? dList.get(i) : null;
                    Source pSrc = i < pList.size() ? pList.get(i) : null;
                    String label = resolveDiscLabel(num, lSrc, dSrc, pSrc);
                    discs.add(new Disc(num, lSrc, dSrc, pSrc, label));
                }
            }
            return discs;
        }

        private String resolveDiscLabel(int num, Source localSrc, Source driveSrc, Source pcSrc) {
            if (num > 0) return "Disco " + num;
            Source chosen = localSrc != null ? localSrc : (driveSrc != null ? driveSrc : pcSrc);
            if (chosen == null) return "";
            if (!chosen.fileName.trim().isEmpty()) return chosen.fileName;
            return chosen.title;
        }

        private boolean isMultiDisc(List<Disc> discs) {
            Set<Integer> positiveDiscNumbers = new HashSet<>();
            int playableOrCloudDiscs = 0;
            for (Disc disc : discs) {
                if (disc.number > 0) {
                    positiveDiscNumbers.add(disc.number);
                }
                if (disc.local != null || disc.drive != null) {
                    playableOrCloudDiscs++;
                }
            }
            return positiveDiscNumbers.size() > 1 || playableOrCloudDiscs > 1;
        }
    }
}
