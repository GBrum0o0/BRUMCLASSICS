package com.brumclassics.mobile.extensions;

import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Host contract test. File I/O shims do not certify Android AtomicFile/device behavior. */
public final class PokedexCatalogSyncTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private interface Checked { void run() throws Exception; }
    private static void rejects(Checked work, String message) throws Exception {
        try { work.run(); } catch (Exception expected) { checks++; return; }
        throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        List<PokedexUniversalEngine.SpeciesDefinition> catalog = PokedexUniversalStore.parseCatalogJson(Files.readString(Path.of(args[0])));
        PokedexUniversalEngine engine = new PokedexUniversalEngine("primary", catalog);
        check(catalog.size() == 809 && engine.projectView().pokemonTab.size() == 809, "default 809");
        check(engine.projectView("pilot").pokemonTab.size() == 151, "explicit pilot");
        int[] sizes = {151, 100, 135, 107, 156, 72, 88};
        for (int gen = 1; gen <= 7; gen++) {
            List<PokedexUniversalEngine.ProjectedEntry> entries = engine.projectView("gen" + gen).pokemonTab;
            check(entries.size() == sizes[gen - 1], "region count " + gen);
            for (PokedexUniversalEngine.ProjectedEntry entry : entries) {
                check(entry.generation == gen && !entry.discovered && entry.silhouetteOnly && "???".equals(entry.name)
                    && "???".equals(entry.genus) && "???".equals(entry.description) && entry.types.isEmpty()
                    && entry.abilities.isEmpty() && entry.heightMeters == null && entry.weightKg == null && entry.capture == null,
                    "hidden metadata " + entry.nationalDexNumber);
            }
        }
        engine.recordCapture(1, false, "FireRed", "fr", "gba", "2026-12-03T10:00:00Z", "Pallet Town", "test");
        PokedexUniversalEngine.ProjectedEntry bulbasaur = engine.copy().projectView().pokemonTab.get(0);
        check(bulbasaur.discovered && "Seed Pokémon".equals(bulbasaur.genus) && bulbasaur.types.equals(Arrays.asList("Grass", "Poison"))
            && bulbasaur.heightMeters == 0.7 && bulbasaur.weightKg == 6.9 && bulbasaur.abilities.contains("Overgrow"), "enriched metadata survives transactions");
        check(engine.projectView().shiniesTab.isEmpty(), "normal does not unlock shiny; Android discovered-only shiny contract");
        PokedexUniversalEngine regional = new PokedexUniversalEngine("primary", catalog);
        regional.recordCapture(1, false, "Fixture", "fixture", "gba", "2026-12-04T10:00:00Z", "Fixture", "test");
        regional.recordCapture(1, true, "Fixture", "fixture", "gba", "2026-12-04T10:00:00Z", "Fixture", "test");
        for (String scope : Arrays.asList("all", "gen1", "gen2")) {
            PokedexUniversalEngine.ProjectedView view = regional.projectView(scope);
            int expected = "gen2".equals(scope) ? 0 : 1;
            check(view.normalDiscovered == expected, "normal count scoped to " + scope);
            check(view.shinyDiscovered == expected, "shiny count scoped to " + scope);
        }
        for (String version : Arrays.asList("1.0.0", "1.1.0", "1.10.20")) check(PokedexUniversalEngine.isSupportedCatalogVersion(version), "compatible " + version);
        for (String version : Arrays.asList("1.", "1.1", "1.x.0", "1.01.0", "01.0.0", "1.1.0\n", "1.1.0-extra", "1.1.0.0", "99.0.0"))
            check(!PokedexUniversalEngine.isSupportedCatalogVersion(version), "reject " + version);

        Path sandbox = Path.of(args[1]);
        PokedexUniversalStore sender = new PokedexUniversalStore(sandbox.resolve("sender").toFile(), "primary", catalog);
        int[] dexes = {25, 152, 252, 387, 494, 650, 809};
        for (int dex : dexes) for (boolean shiny : new boolean[]{false, true})
            sender.recordCapture(dex, shiny, "Synthetic source " + dex, "fixture-" + dex, "fixture", "2026-12-03T07:00:00.123456789-03:00", "Fixture location");
        JSONObject payload = sender.toSyncStateJson();
        Files.writeString(sandbox.resolve("wire-v1.json"), payload.toString(2));
        check("1.1.0".equals(payload.getString("catalogVersion")), "emit 1.1.0");
        PokedexUniversalStore receiver = new PokedexUniversalStore(sandbox.resolve("receiver").toFile(), "primary", catalog);
        check(receiver.mergeSyncPayload(payload).addedCount == 14, "Gen1-7 normal/shiny sync");
        check(receiver.mergeSyncPayload(payload).addedCount == 0, "idempotent sync");
        check(payload.getString("contentSha256").equals(receiver.toSyncStateJson().getString("contentSha256")), "wire hash preserved");
        for (String version : Arrays.asList("1.0.0", "1.12.34")) {
            JSONObject compatible = new JSONObject(payload.toString()).put("catalogVersion", version);
            check(receiver.mergeSyncPayload(compatible).totalRecords == 14, "compatible wire " + version);
        }
        String before = receiver.toSyncStateJson().toString();
        for (String version : Arrays.asList("1.", "1.x.0", "1.01.0", "1.1.0\n", "99.0.0"))
            rejects(() -> receiver.mergeSyncPayload(new JSONObject(payload.toString()).put("catalogVersion", version)), "invalid header");
        JSONObject tampered = new JSONObject(payload.toString());
        tampered.getJSONArray("records").getJSONObject(0).put("captureLocation", "Tampered");
        rejects(() -> receiver.mergeSyncPayload(tampered), "tampered hash");
        rejects(() -> receiver.mergeSyncPayload(new JSONObject(payload.toString()).put("ownerProfileId", "other")), "foreign profile");
        rejects(() -> receiver.mergeSyncPayload(new JSONObject(payload.toString()).put("records", new JSONArray().put(7))), "invalid record");
        check(before.equals(receiver.toSyncStateJson().toString()), "failed sync leaves state unchanged");
        JSONObject backup = receiver.exportBackupJson();
        check("1.1.0".equals(backup.getString("catalogVersion")), "backup current header");
        PokedexUniversalStore restored = new PokedexUniversalStore(sandbox.resolve("restored").toFile(), "primary", catalog);
        check(restored.restoreBackupJson(backup).totalRecords == 14, "backup roundtrip");
        PokedexUniversalStore reopened = new PokedexUniversalStore(sandbox.resolve("restored").toFile(), "primary", catalog);
        check(reopened.toSyncStateJson().getString("contentSha256").equals(payload.getString("contentSha256")), "disk reopen hash");
        JSONObject nativeJson = PokedexCapturePayload.parse(Files.readString(Path.of(args[2])).trim());
        check(nativeJson.getInt("nationalDexNumber") == 809 && nativeJson.getBoolean("isShiny"), "C++ JSON to Java");
        check(nativeJson.getString("captureLocation").equals("Route \"A\"\\B\n\t"), "JSON escaping roundtrip");
        JSONObject legacy = PokedexCapturePayload.parse("25|1|Viridian Forest|party|BPRE|1");
        check(legacy.getInt("nationalDexNumber") == 25 && legacy.getBoolean("isShiny"), "legacy native payload");
        for (String malformed : Arrays.asList("25|1|a|party|BPRE", "999|0|a|party|BPRE|0", "25|true|a|party|BPRE|0", "{\"nationalDexNumber\":25.5}", "{\"nationalDexNumber\":25,\"isShiny\":\"true\"}"))
            rejects(() -> PokedexCapturePayload.parse(malformed), "malformed native payload");
        System.out.println("POKEDEX_CATALOG_SYNC_OK checks=" + checks);
    }
}
