package com.brumclassics.mobile.extensions;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Pure-JDK regression tests for KantoPokedexPresenter strict redaction and scope cycling. */
public final class KantoPokedexPresenterTest {
    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAIL: " + message);
        }
    }

    public static void main(String[] args) {
        // 1. Scope cycling forward/backward & pilot/unknown normalization
        check("gen1".equals(KantoPokedexPresenter.nextScope("all", 1)), "all -> gen1");
        check("gen2".equals(KantoPokedexPresenter.nextScope("gen1", 1)), "gen1 -> gen2");
        check("gen7".equals(KantoPokedexPresenter.nextScope("all", -1)), "all - 1 wraps to gen7");
        check("all".equals(KantoPokedexPresenter.nextScope("gen7", 1)), "gen7 + 1 wraps to all");
        check("gen1".equals(KantoPokedexPresenter.nextScope("pilot", 1)), "pilot normalizes to all then steps to gen1");
        check("gen7".equals(KantoPokedexPresenter.nextScope("unexpected", -1)), "unknown normalizes to all then wraps to gen7");

        // 2. Mini-LCD labels and region names
        check("G1–G7 · TODAS".equals(KantoPokedexPresenter.miniLcdRegionLabel("all")), "all label");
        check("PILOTO · KANTO".equals(KantoPokedexPresenter.miniLcdRegionLabel("pilot")), "pilot label");
        check("G1 · KANTO".equals(KantoPokedexPresenter.miniLcdRegionLabel("gen1")), "gen1 label");
        check("G2 · JOHTO".equals(KantoPokedexPresenter.miniLcdRegionLabel("gen2")), "gen2 label");
        check("G3 · HOENN".equals(KantoPokedexPresenter.miniLcdRegionLabel("gen3")), "gen3 label");
        check("G4 · SINNOH".equals(KantoPokedexPresenter.miniLcdRegionLabel("gen4")), "gen4 label");
        check("G5 · UNOVA".equals(KantoPokedexPresenter.miniLcdRegionLabel("gen5")), "gen5 label");
        check("G6 · KALOS".equals(KantoPokedexPresenter.miniLcdRegionLabel("gen6")), "gen6 label");
        check("G7 · ALOLA".equals(KantoPokedexPresenter.miniLcdRegionLabel("gen7")), "gen7 label");
        check("Alola".equals(KantoPokedexPresenter.regionNameForGeneration(7)), "gen 7 name");
        check("Geração 8".equals(KantoPokedexPresenter.regionNameForGeneration(8)), "fallback gen name");

        // 3. Strict redaction for undiscovered species (traits/abilities/genus/types must NEVER leak)
        PokedexUniversalEngine.SpeciesDefinition bulbasaurDef = new PokedexUniversalEngine.SpeciesDefinition(
                1,
                1,
                "Bulbasaur",
                "Seed Pokémon",
                "There is a plant seed on its back.",
                Arrays.asList("Grass", "Poison"),
                0.7,
                6.9,
                Arrays.asList("Overgrow", "Chlorophyll")
        );
        PokedexUniversalEngine.ProjectedEntry redacted = new PokedexUniversalEngine.ProjectedEntry(
                1,
                1,
                false,
                true,
                PokedexUniversalEngine.CATEGORY_NORMAL,
                PokedexUniversalEngine.UNKNOWN_TEXT,
                PokedexUniversalEngine.UNKNOWN_TEXT,
                "pokedex/silhouette/001",
                null,
                bulbasaurDef
        );
        check("".equals(KantoPokedexPresenter.formatGenusAndRegion(redacted)), "undiscovered genus must be empty");
        check(KantoPokedexPresenter.visibleTypes(redacted).isEmpty(), "undiscovered types must be empty");
        check("".equals(KantoPokedexPresenter.formatTraitsSummary(redacted)), "undiscovered traits must be empty");
        check("".equals(KantoPokedexPresenter.formatAbilitiesSummary(redacted)), "undiscovered abilities must be empty");
        check("".equals(KantoPokedexPresenter.formatGenusAndRegion(null)), "null safe genus");

        // 4. Discovered entry exposes full enriched metadata
        PokedexUniversalEngine.SpeciesDefinition pikachuDef = new PokedexUniversalEngine.SpeciesDefinition(
                25,
                1,
                "Pikachu",
                "Mouse Pokémon",
                "Electric cheeks.",
                Collections.singletonList("Electric"),
                0.4,
                6.0,
                Arrays.asList("Static", "Lightning Rod")
        );
        PokedexUniversalEngine.CaptureRecord cap = new PokedexUniversalEngine.CaptureRecord(
                "cap-25", "primary", 25, 1, "Pikachu", "Electric cheeks.",
                PokedexUniversalEngine.CATEGORY_NORMAL, "Pokémon FireRed Version", "bpre", "gba",
                "2026-12-06T12:00:00Z", "Viridian Forest", "android-test"
        );
        PokedexUniversalEngine.ProjectedEntry discovered = new PokedexUniversalEngine.ProjectedEntry(
                25,
                1,
                true,
                false,
                PokedexUniversalEngine.CATEGORY_NORMAL,
                "Pikachu",
                "Electric cheeks.",
                "pokedex/normal/025",
                cap,
                pikachuDef
        );
        check("Mouse Pokémon · G1 (Kanto)".equals(KantoPokedexPresenter.formatGenusAndRegion(discovered)), "discovered genus & region");
        check(Arrays.asList("Electric").equals(KantoPokedexPresenter.visibleTypes(discovered)), "discovered types");
        check("0.4m · 6.0kg".equals(KantoPokedexPresenter.formatTraitsSummary(discovered)), "discovered height/weight");
        check("Habilidades: Static, Lightning Rod".equals(KantoPokedexPresenter.formatAbilitiesSummary(discovered)), "discovered abilities");

        System.out.println("KANTO_POKEDEX_PRESENTER_OK checks=21");
    }
}
