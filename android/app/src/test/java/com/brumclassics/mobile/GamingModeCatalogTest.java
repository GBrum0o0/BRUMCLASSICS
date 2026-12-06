package com.brumclassics.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class GamingModeCatalogTest {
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

    private static GamingModeCatalog.Source src(String kind, String id, String title, String systemId,
                                                String fileName, String relPath, long lastPlayedMs, long sizeBytes) {
        return new GamingModeCatalog.Source(kind, id, title, systemId, fileName, relPath, lastPlayedMs, sizeBytes);
    }

    public static void main(String[] args) {
        // 1. Disc number extraction & suffix stripping
        checkEquals(Integer.valueOf(1), GamingModeCatalog.extractDiscNumber("Final Fantasy VII (Disc 1)"), "(Disc 1)");
        checkEquals(Integer.valueOf(2), GamingModeCatalog.extractDiscNumber("Final Fantasy VII (Disco 2)"), "(Disco 2)");
        checkEquals(Integer.valueOf(3), GamingModeCatalog.extractDiscNumber("Final Fantasy VII [Disc 3]"), "[Disc 3]");
        checkEquals(Integer.valueOf(1), GamingModeCatalog.extractDiscNumber("Metal Gear Solid CD1"), "CD1");
        checkEquals(Integer.valueOf(2), GamingModeCatalog.extractDiscNumber("Xenogears Disk 2"), "Disk 2");
        checkEquals(Integer.valueOf(2), GamingModeCatalog.extractDiscNumber("Resident Evil 2 - Disc 2"), "- Disc 2");
        checkEquals(Integer.valueOf(1), GamingModeCatalog.extractDiscNumber("Parasite Eve (1 of 2)"), "(1 of 2)");
        checkEquals(Integer.valueOf(2), GamingModeCatalog.extractDiscNumber("Panzer Dragoon Saga [2 of 4]"), "[2 of 4]");
        checkEquals(Integer.valueOf(1), GamingModeCatalog.extractDiscNumber("The Legend of Zelda (Side A)"), "Side A");
        checkEquals(Integer.valueOf(2), GamingModeCatalog.extractDiscNumber("Metroid - Side B.fds"), "Side B");
        checkEquals(Integer.valueOf(2), GamingModeCatalog.extractDiscNumber("chrono cross (dIsCo 02).chd"), "case-insensitive Disco 02");
        checkEquals(null, GamingModeCatalog.extractDiscNumber("Resident Evil 2"), "sequel number ignored");
        checkEquals(null, GamingModeCatalog.extractDiscNumber("Sonic CD"), "Sonic CD ignored");
        checkEquals(null, GamingModeCatalog.extractDiscNumber("Sega CD 32X"), "Sega CD 32X ignored");
        checkEquals(null, GamingModeCatalog.extractDiscNumber("Final Fantasy VII (Disc 1).m3u"), ".m3u returns null disc");
        checkEquals(null, GamingModeCatalog.extractDiscNumber(null), "null disc");

        checkEquals("Final Fantasy VII", GamingModeCatalog.stripDiscSuffix("Final Fantasy VII (Disc 1)"), "strip (Disc 1)");
        checkEquals("Final Fantasy VII", GamingModeCatalog.stripDiscSuffix("Final Fantasy VII (Disco 2)"), "strip (Disco 2)");
        checkEquals("Final Fantasy VII", GamingModeCatalog.stripDiscSuffix("Final Fantasy VII [Disc 3]"), "strip [Disc 3]");
        checkEquals("Metal Gear Solid", GamingModeCatalog.stripDiscSuffix("Metal Gear Solid CD1"), "strip CD1");
        checkEquals("Xenogears", GamingModeCatalog.stripDiscSuffix("Xenogears Disk 2"), "strip Disk 2");
        checkEquals("Resident Evil 2", GamingModeCatalog.stripDiscSuffix("Resident Evil 2 - Disc 2"), "strip - Disc 2 keeping sequel 2");
        checkEquals("Parasite Eve", GamingModeCatalog.stripDiscSuffix("Parasite Eve (1 of 2)"), "strip (1 of 2)");
        checkEquals("The Legend of Zelda", GamingModeCatalog.stripDiscSuffix("The Legend of Zelda - Side A"), "strip Side A");
        checkEquals("Metroid", GamingModeCatalog.stripDiscSuffix("Metroid (Side B)"), "strip (Side B)");
        checkEquals("Policenauts (USA)", GamingModeCatalog.stripDiscSuffix("Policenauts (USA).m3u"), "strip .m3u cleanly");

        // 2. Multi-disc grouping across Local + Drive + PC + Console isolation
        List<GamingModeCatalog.Source> sources = Arrays.asList(
            src("local", "l-ff7-1", "Final Fantasy VII", "psx", "Final Fantasy VII (USA) (Disc 1).chd", "PS1/FF7D1.chd", 1000L, 400L),
            src("local", "l-ff7-2", "Final Fantasy VII", "ps1", "Final Fantasy VII (USA) (Disc 2).chd", "PS1/FF7D2.chd", 2000L, 410L),
            src("drive", "d-ff7-1", "Final Fantasy VII (USA) (Disc 1)", "PlayStation", "Final Fantasy VII (USA) (Disc 1).chd", "PS1/FF7D1.chd", 0L, 400L),
            src("drive", "d-ff7-2", "Final Fantasy VII (USA) (Disc 2)", "psx", "Final Fantasy VII (USA) (Disc 2).chd", "PS1/FF7D2.chd", 0L, 410L),
            src("drive", "d-ff7-3", "Final Fantasy VII (USA) (Disc 3)", "ps1", "Final Fantasy VII (USA) (Disc 3).chd", "PS1/FF7D3.chd", 0L, 420L),
            src("pc", "p-ff7", "Final Fantasy VII", "PlayStation 1", "", "", 5000L, 1230L),

            // Same title on different consoles must stay separate (PS1 vs N64)
            src("pc", "p-re2-ps1", "Resident Evil 2", "PlayStation", "", "", 4000L, 900L),
            src("drive", "d-re2-ps1-2", "Resident Evil 2 - Disc 2", "psx", "RE2_D2.chd", "PS1/RE2_D2.chd", 0L, 450L),
            src("pc", "p-re2-n64", "Resident Evil 2", "Nintendo 64", "", "", 0L, 64L),

            // Side A / Side B grouping
            src("local", "l-zelda-a", "Legend of Zelda - Side A", "nes", "Legend of Zelda - Side A.fds", "NES/ZeldaA.fds", 0L, 128L),
            src("drive", "d-zelda-b", "Legend of Zelda (Side B)", "nes", "Legend of Zelda (Side B).fds", "NES/ZeldaB.fds", 0L, 128L),

            // .m3u playlist unifies with discs & standalone .m3u is single-entry
            src("local", "l-cc-m3u", "Chrono Cross.m3u", "ps1", "Chrono Cross.m3u", "PS1/Chrono Cross.m3u", 0L, 32L),
            src("local", "l-cc-d1", "Chrono Cross (Disc 1)", "ps1", "Chrono Cross (Disc 1).chd", "PS1/Chrono Cross (Disc 1).chd", 0L, 500L),
            src("drive", "d-cc-d2", "Chrono Cross (Disc 2)", "ps1", "Chrono Cross (Disc 2).chd", "PS1/Chrono Cross (Disc 2).chd", 0L, 500L),
            src("local", "l-poly-m3u", "Policenauts.m3u", "ps1", "Policenauts.m3u", "PS1/Policenauts.m3u", 0L, 16L),

            // Single-disc Local + PC + Drive merged (NOT multiDisc)
            src("local", "l-smw", "Super Mario World", "sfc", "Super Mario World (USA).sfc", "SNES/SMW.sfc", 0L, 512L),
            src("pc", "p-smw", "Super Mario World (Rev 1)", "Super Nintendo", "", "", 0L, 512L),
            src("drive", "d-smw", "Super Mario World (Europe)", "snes", "SMW_EU.sfc", "SNES/SMW_EU.sfc", 0L, 512L),

            // Single local disc + unnumbered PC must NOT be multiDisc
            src("local", "l-pe-d1", "Parasite Eve (Disc 1)", "ps1", "Parasite Eve (Disc 1).chd", "PS1/PE1.chd", 0L, 300L),
            src("pc", "p-pe", "Parasite Eve", "psx", "", "", 0L, 600L)
        );

        List<GamingModeCatalog.Descriptor> catalog = GamingModeCatalog.build(sources);
        checkEquals(8, catalog.size(), "Expected 8 unified game descriptors");

        GamingModeCatalog.Descriptor ff7 = findByKey(catalog, "final fantasy vii|ps1");
        check(ff7 != null, "FF7 unified descriptor present");
        checkEquals("Final Fantasy VII", ff7.title, "FF7 display title");
        checkEquals("ps1", ff7.consoleKey, "FF7 canonical console");
        checkEquals(2, ff7.local.size(), "FF7 has 2 local discs");
        checkEquals(3, ff7.drive.size(), "FF7 has 3 drive discs");
        checkEquals(1, ff7.pc.size(), "FF7 has 1 PC entry");
        checkEquals(5000L, ff7.lastPlayedAtMs, "FF7 max lastPlayedAtMs");
        check(ff7.playableLocally, "FF7 playableLocally true");
        check(ff7.multiDisc, "FF7 multiDisc true");
        checkEquals(4, ff7.discs.size(), "FF7 has Disc 0(PC) + Disc 1,2,3");
        checkEquals(0, ff7.discs.get(0).number, "FF7 first disc bucket is PC (0)");
        checkEquals("p-ff7", ff7.discs.get(0).pc.id, "FF7 Disc 0 pc source");
        checkEquals(1, ff7.discs.get(1).number, "FF7 Disc 1 number");
        checkEquals("Disco 1", ff7.discs.get(1).label, "FF7 Disc 1 label");
        checkEquals("l-ff7-1", ff7.discs.get(1).local.id, "FF7 Disc 1 local");
        checkEquals("d-ff7-1", ff7.discs.get(1).drive.id, "FF7 Disc 1 drive");
        checkEquals(3, ff7.discs.get(3).number, "FF7 Disc 3 number");
        check(ff7.discs.get(3).local == null && ff7.discs.get(3).drive != null, "FF7 Disc 3 is cloud-only");

        GamingModeCatalog.Descriptor re2Ps1 = findByKey(catalog, "resident evil 2|ps1");
        GamingModeCatalog.Descriptor re2N64 = findByKey(catalog, "resident evil 2|n64");
        check(re2Ps1 != null && re2N64 != null, "RE2 PS1 and N64 kept separate");
        check(!re2Ps1.playableLocally, "RE2 PS1 is PC+Drive only, not playableLocally");

        GamingModeCatalog.Descriptor zelda = findByKey(catalog, "legend of zelda|nes");
        check(zelda != null && zelda.multiDisc, "Side A + Side B grouped as multiDisc");
        checkEquals(2, zelda.discs.size(), "Zelda Side A/B yields 2 discs");
        checkEquals(1, zelda.discs.get(0).number, "Side A maps to disc 1");
        checkEquals(2, zelda.discs.get(1).number, "Side B maps to disc 2");

        GamingModeCatalog.Descriptor chrono = findByKey(catalog, "chrono cross|ps1");
        check(chrono != null && chrono.multiDisc, "Chrono Cross .m3u + discs grouped");
        checkEquals("l-cc-m3u", chrono.local.get(0).id, ".m3u prioritized first among local files");

        GamingModeCatalog.Descriptor poly = findByKey(catalog, "policenauts|ps1");
        check(poly != null && !poly.multiDisc, "Standalone .m3u is single unified entry");
        checkEquals(1, poly.discs.size(), "Standalone .m3u has 1 disc entry");

        GamingModeCatalog.Descriptor smw = findByKey(catalog, "super mario world|snes");
        check(smw != null && !smw.multiDisc, "Single-disc Local+PC+Drive is NOT multiDisc");
        checkEquals(1, smw.discs.size(), "SMW merges into 1 Disc(0)");
        check(smw.discs.get(0).local != null && smw.discs.get(0).drive != null && smw.discs.get(0).pc != null,
            "SMW Disc(0) has local, drive and pc");

        GamingModeCatalog.Descriptor pe = findByKey(catalog, "parasite eve|ps1");
        check(pe != null && !pe.multiDisc, "1 local disc + 1 unnumbered PC is NOT multiDisc");

        // 3. recent != library, favorites first (lastPlayedAtMs desc, title asc), unplayed non-favorites excluded
        List<GamingModeCatalog.Descriptor> lib = GamingModeCatalog.library(catalog);
        checkEquals(catalog.size(), lib.size(), "library contains all descriptors");
        for (int i = 1; i < lib.size(); i++) {
            check(GamingModeRules.normalizeSearch(lib.get(i - 1).title)
                    .compareTo(GamingModeRules.normalizeSearch(lib.get(i).title)) <= 0,
                "library sorted ascending by title");
        }

        Set<String> favKeys = new HashSet<>(Arrays.asList("legend of zelda|nes", "chrono cross|ps1", "super mario world|snes"));
        // Favorites: Chrono Cross (0L), Legend of Zelda (0L), Super Mario World (0L)
        // Played non-favorites: FF7 (5000L), Resident Evil 2 PS1 (4000L)
        // Unplayed non-favorites (must NOT appear in recent): Parasite Eve, Policenauts, Resident Evil 2 N64
        List<GamingModeCatalog.Descriptor> rec = GamingModeCatalog.recent(lib, favKeys, 10);
        checkEquals(5, rec.size(), "recent excludes unplayed non-favorites");
        checkEquals(Arrays.asList(
                "chrono cross|ps1",
                "legend of zelda|nes",
                "super mario world|snes",
                "final fantasy vii|ps1",
                "resident evil 2|ps1"
            ), keysOf(rec), "recent places favorites first (title asc on 0ms tie), then played desc");

        // Capped limit + played favorite beats unplayed favorite
        Set<String> mixedFavs = new HashSet<>(Arrays.asList("legend of zelda|nes", "resident evil 2|ps1"));
        List<GamingModeCatalog.Descriptor> recMixed = GamingModeCatalog.recent(lib, mixedFavs, 2);
        checkEquals(Arrays.asList("resident evil 2|ps1", "legend of zelda|nes"), keysOf(recMixed),
            "played favorite sorts before unplayed favorite and honors limit");

        // Empty recent when nothing played and no favorites (never dumps library!)
        List<GamingModeCatalog.Descriptor> unplayedOnly = GamingModeCatalog.build(Arrays.asList(
            src("local", "u1", "Unplayed One", "gba", "u1.gba", "GBA/u1.gba", 0L, 100L),
            src("drive", "u2", "Unplayed Two", "gba", "u2.gba", "GBA/u2.gba", 0L, 100L)
        ));
        checkEquals(2, GamingModeCatalog.library(unplayedOnly).size(), "library keeps unplayed games");
        check(GamingModeCatalog.recent(unplayedOnly, Collections.<String>emptySet(), 12).isEmpty(),
            "recent must stay empty when nothing is favorited or played");

        // 4. Favorites immutability, serialize/parse roundtrip, JSON fallback, malformed input
        GamingModeCatalog.Favorites emptyFavs = GamingModeCatalog.Favorites.EMPTY;
        GamingModeCatalog.Favorites f1 = emptyFavs.toggled("final fantasy vii|ps1");
        check(!emptyFavs.contains("final fantasy vii|ps1"), "Favorites.toggled does not mutate original");
        check(f1.contains("final fantasy vii|ps1"), "Favorites.toggled adds key");
        check(!f1.toggled("final fantasy vii|ps1").contains("final fantasy vii|ps1"), "second toggle removes key");

        GamingModeCatalog.Favorites specialFavs = new GamingModeCatalog.Favorites(Arrays.asList(
            "final fantasy vii|ps1",
            "[bracketed]|nes",
            "{braced}|snes",
            "slash\\and\nnewline\rreturn|gba"
        ));
        String serialized = specialFavs.serialize();
        check(!serialized.isEmpty(), "serialize produces non-empty output");
        GamingModeCatalog.Favorites roundtripped = GamingModeCatalog.Favorites.parse(serialized);
        checkEquals(specialFavs, roundtripped, "Favorites serialize/parse roundtrip preserves special characters");

        // JSON-array fallback (iOS compatibility)
        GamingModeCatalog.Favorites fromJson = GamingModeCatalog.Favorites.parse(
            "[\"canon:ps1|final fantasy vii\", \"local:gba/minish.gba\", 42, \"escaped\\\\key\\n2\"]"
        );
        checkEquals(3, fromJson.keys.size(), "JSON array fallback skips non-strings and unescapes strings");
        check(fromJson.contains("canon:ps1|final fantasy vii"), "JSON key 1 parsed");
        check(fromJson.contains("local:gba/minish.gba"), "JSON key 2 parsed");
        check(fromJson.contains("escaped\\key\n2"), "JSON escaped string parsed");

        // Null / blank / malformed inputs never throw
        check(GamingModeCatalog.Favorites.parse(null).keys.isEmpty(), "null parse -> empty");
        check(GamingModeCatalog.Favorites.parse("   \n ").keys.isEmpty(), "blank parse -> empty");
        check(GamingModeCatalog.Favorites.parse("null").keys.isEmpty(), "literal null parse -> empty");
        check(GamingModeCatalog.Favorites.parse("[]").keys.isEmpty(), "empty JSON array -> empty");
        check(GamingModeCatalog.Favorites.parse("[\"unclosed").keys.isEmpty(), "malformed JSON unclosed -> empty");
        check(GamingModeCatalog.Favorites.parse("[\"trailing\",]").keys.isEmpty(), "malformed JSON trailing comma -> empty");
        check(GamingModeCatalog.Favorites.parse("{broken:json}").keys.isEmpty(), "malformed JSON object -> empty");
        checkEquals("dangling\\", GamingModeCatalog.Favorites.parse("dangling\\").keys.iterator().next(),
            "dangling escape in line format handled safely without throwing");

        System.out.println("GamingModeCatalogTest: PASS (" + checks + " checks)");
    }

    private static GamingModeCatalog.Descriptor findByKey(List<GamingModeCatalog.Descriptor> list, String key) {
        for (GamingModeCatalog.Descriptor d : list) {
            if (key.equals(d.key)) return d;
        }
        return null;
    }

    private static List<String> keysOf(List<GamingModeCatalog.Descriptor> list) {
        List<String> keys = new ArrayList<>(list.size());
        for (GamingModeCatalog.Descriptor d : list) {
            keys.add(d.key);
        }
        return keys;
    }
}
