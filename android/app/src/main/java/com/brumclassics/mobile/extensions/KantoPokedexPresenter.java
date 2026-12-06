package com.brumclassics.mobile.extensions;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure-JDK presentation and strict redaction rules for the Classic Kanto Gen-1 Pokédex UI.
 * Free of Android framework imports so it runs directly inside javac/java contract suites.
 */
public final class KantoPokedexPresenter {
    public static final List<String> SCOPE_ORDER = Collections.unmodifiableList(
            Arrays.asList("all", "gen1", "gen2", "gen3", "gen4", "gen5", "gen6", "gen7")
    );

    private KantoPokedexPresenter() {}

    public static String nextScope(String currentScope, int delta) {
        String normalized = currentScope == null ? "all" : currentScope.trim().toLowerCase(Locale.ROOT);
        int idx = SCOPE_ORDER.indexOf(normalized);
        if (idx < 0) idx = 0;
        int size = SCOPE_ORDER.size();
        int nextIdx = ((idx + delta) % size + size) % size;
        return SCOPE_ORDER.get(nextIdx);
    }

    public static String regionNameForGeneration(int generation) {
        if (generation >= 1 && generation <= PokedexUniversalEngine.CATALOG_REGION_NAMES.size()) {
            return PokedexUniversalEngine.CATALOG_REGION_NAMES.get(generation - 1);
        }
        return "Geração " + generation;
    }

    public static String miniLcdRegionLabel(String scope) {
        String normalized = scope == null ? "all" : scope.trim().toLowerCase(Locale.ROOT);
        if ("pilot".equals(normalized)) {
            return "PILOTO · KANTO";
        }
        if ("all".equals(normalized) || normalized.isEmpty()) {
            return "G1–G7 · TODAS";
        }
        if (normalized.startsWith("gen") && normalized.length() == 4) {
            char digit = normalized.charAt(3);
            if (digit >= '1' && digit <= '7') {
                int gen = digit - '0';
                return "G" + gen + " · " + regionNameForGeneration(gen).toUpperCase(Locale.ROOT);
            }
        }
        return "G1–G7 · TODAS";
    }

    public static String formatGenusAndRegion(PokedexUniversalEngine.ProjectedEntry entry) {
        if (entry == null || !entry.discovered) {
            return "";
        }
        String genus = (entry.genus == null || entry.genus.trim().isEmpty()) ? "Pokémon" : entry.genus.trim();
        return genus + " · G" + entry.generation + " (" + regionNameForGeneration(entry.generation) + ")";
    }

    public static List<String> visibleTypes(PokedexUniversalEngine.ProjectedEntry entry) {
        if (entry == null || !entry.discovered || entry.types == null) {
            return Collections.emptyList();
        }
        return entry.types;
    }

    public static String formatTraitsSummary(PokedexUniversalEngine.ProjectedEntry entry) {
        if (entry == null || !entry.discovered || entry.heightMeters == null || entry.weightKg == null) {
            return "";
        }
        return String.format(Locale.ROOT, "%.1fm · %.1fkg", entry.heightMeters, entry.weightKg);
    }

    public static String formatAbilitiesSummary(PokedexUniversalEngine.ProjectedEntry entry) {
        if (entry == null || !entry.discovered || entry.abilities == null || entry.abilities.isEmpty()) {
            return "";
        }
        return "Habilidades: " + String.join(", ", entry.abilities);
    }
}
