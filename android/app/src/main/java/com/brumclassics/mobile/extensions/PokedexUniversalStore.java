package com.brumclassics.mobile.extensions;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class PokedexUniversalStore {
    private static final String PENDING_CAPTURES_FILENAME = "pokedex-pending-captures.json";
    private final File storageDir;
    private final String ownerProfileId;
    private PokedexUniversalEngine engine;
    private static final java.util.concurrent.ConcurrentHashMap<String, Object> FILE_LOCKS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.Map<String, PokedexUniversalEngine.CaptureRecord>> IN_MEMORY_PENDING = new java.util.concurrent.ConcurrentHashMap<>();

    private Object fileLock() { return FILE_LOCKS.computeIfAbsent(storageDir.getAbsolutePath(), key -> new Object()); }

    private java.util.Map<String, PokedexUniversalEngine.CaptureRecord> memoryPendingMap() {
        return IN_MEMORY_PENDING.computeIfAbsent(storageDir.getAbsolutePath(), key -> new java.util.LinkedHashMap<>());
    }

    private interface Mutation<T> { T apply(PokedexUniversalEngine candidate) throws Exception; }

    private <T> T transact(Mutation<T> mutation) throws Exception {
        synchronized (fileLock()) {
            loadFromDisk();
            List<PokedexUniversalEngine.CaptureRecord> pending = collectPendingCapturesLocked();
            PokedexUniversalEngine candidate = engine.copy();
            if (!pending.isEmpty()) {
                candidate.mergeRecords(pending, ownerProfileId);
            }
            T result = mutation.apply(candidate);
            if (candidate.getSyncRevision() != engine.getSyncRevision()) saveStateAtomic(candidate);
            engine = candidate;
            if (!pending.isEmpty()) {
                clearPendingCapturesLocked();
            }
            return result;
        }
    }

    public PokedexUniversalStore(Context context, String ownerProfileId) {
        this(new File(context.getFilesDir(), "extensions/brum.ext.pokedex"), ownerProfileId, loadBundledCatalog(context));
    }

    public PokedexUniversalStore(File baseDir, String ownerProfileId) {
        this(baseDir, ownerProfileId, null);
    }

    public PokedexUniversalStore(File baseDir, String ownerProfileId, List<PokedexUniversalEngine.SpeciesDefinition> catalog) {
        this.ownerProfileId = PokedexUniversalEngine.validateProfileId(ownerProfileId);
        this.storageDir = new File(new File(baseDir, "profiles"), this.ownerProfileId);
        if (!this.storageDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            this.storageDir.mkdirs();
        }
        this.engine = new PokedexUniversalEngine(this.ownerProfileId, catalog);
        loadFromDisk();
    }

    private static List<PokedexUniversalEngine.SpeciesDefinition> loadBundledCatalog(Context context) {
        try (InputStream in = context.getAssets().open("extensions/pokedex-species-catalog-v1.json")) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) buffer.write(chunk, 0, read);
            return parseCatalogJson(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception error) {
            android.util.Log.w("BrumPokedex", "Bundled catalog unavailable; using offline fallback", error);
            return null;
        }
    }

    public static List<PokedexUniversalEngine.SpeciesDefinition> parseCatalogJson(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        if (root.getInt("schemaVersion") != 1 || !PokedexUniversalEngine.isSupportedCatalogVersion(root.getString("catalogVersion")))
            throw new IllegalArgumentException("Catálogo incompatível.");
        JSONArray species = root.getJSONArray("species");
        if (species.length() != 809) throw new IllegalArgumentException("Catálogo incompleto.");
        java.util.Set<Integer> dexNumbers = new java.util.HashSet<>();
        List<PokedexUniversalEngine.SpeciesDefinition> result = new ArrayList<>();
        for (int i = 0; i < species.length(); i++) {
            JSONObject item = species.getJSONObject(i);
            int dex = item.getInt("nationalDexNumber");
            int gen = item.getInt("generation");
            int expectedGen = dex <= 151 ? 1 : dex <= 251 ? 2 : dex <= 386 ? 3 : dex <= 493 ? 4 : dex <= 649 ? 5 : dex <= 721 ? 6 : 7;
            if (dex < 1 || dex > 809 || gen != expectedGen || !dexNumbers.add(dex))
                throw new IllegalArgumentException("Espécie inválida ou duplicada no catálogo.");
            result.add(new PokedexUniversalEngine.SpeciesDefinition(dex, gen, item.getString("name"),
                item.getString("genus"), item.getString("description"), strings(item.optJSONArray("types")),
                item.has("heightMeters") && !item.isNull("heightMeters") ? item.getDouble("heightMeters") : null,
                item.has("weightKg") && !item.isNull("weightKg") ? item.getDouble("weightKg") : null,
                strings(item.optJSONArray("abilities"))));
        }
        return result;
    }

    private static List<String> strings(JSONArray array) throws Exception {
        List<String> result = new ArrayList<>();
        if (array != null) for (int i = 0; i < array.length(); i++) result.add(array.getString(i));
        return result;
    }

    private File collectionFile() {
        return new File(storageDir, "collection-v1.json");
    }

    private File pendingCapturesFile() {
        return new File(storageDir, PENDING_CAPTURES_FILENAME);
    }

    private File enabledFile() {
        return new File(storageDir, "enabled.json");
    }

    public synchronized boolean isExtensionEnabled() {
        File file = enabledFile();
        if (!file.isFile()) return true;
        try {
            AtomicFile atomic = new AtomicFile(file);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (FileInputStream in = atomic.openRead()) {
                byte[] chunk = new byte[1024];
                int read;
                while ((read = in.read(chunk)) >= 0) {
                    buffer.write(chunk, 0, read);
                }
            }
            JSONObject root = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
            return root.optBoolean("enabled", true);
        } catch (Exception ignored) {
            return true;
        }
    }

    public synchronized void setExtensionEnabled(boolean enabled) {
        try {
            JSONObject root = new JSONObject();
            root.put("extensionId", BrumExtensionContract.POKEDEX_EXTENSION_ID);
            root.put("profileId", ownerProfileId);
            root.put("enabled", enabled);
            AtomicFile atomic = new AtomicFile(enabledFile());
            FileOutputStream out = null;
            try {
                out = atomic.startWrite();
                out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
                atomic.finishWrite(out);
            } catch (Exception e) {
                if (out != null) atomic.failWrite(out);
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized void loadFromDisk() {
        synchronized (fileLock()) {
            loadCollectionFromDiskLocked();
            try {
                drainPendingCapturesLocked();
            } catch (Exception ignored) {
            }
        }
    }

    public synchronized int flushPendingCaptures() {
        synchronized (fileLock()) {
            loadCollectionFromDiskLocked();
            try {
                return drainPendingCapturesLocked();
            } catch (Exception ignored) {
                return 0;
            }
        }
    }

    private void loadCollectionFromDiskLocked() {
        File file = collectionFile();
        File bakFile = new File(file.getPath() + ".bak");
        if (!file.isFile() && !bakFile.isFile()) return;
        try {
            AtomicFile atomic = new AtomicFile(file);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (FileInputStream in = atomic.openRead()) {
                byte[] chunk = new byte[8192];
                int read;
                while ((read = in.read(chunk)) >= 0) {
                    buffer.write(chunk, 0, read);
                }
            }
            JSONObject root = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
            JSONArray arr = root.optJSONArray("records");
            if (arr != null) {
                List<PokedexUniversalEngine.CaptureRecord> list = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    list.add(recordFromJson(obj, ownerProfileId));
                }
                engine.mergeRecords(list, ownerProfileId);
            }
        } catch (Exception ignored) {
        }
    }

    private int drainPendingCapturesLocked() throws Exception {
        List<PokedexUniversalEngine.CaptureRecord> pending = collectPendingCapturesLocked();
        if (pending.isEmpty()) {
            return 0;
        }
        PokedexUniversalEngine candidate = engine.copy();
        PokedexUniversalEngine.MergeOutcome outcome = candidate.mergeRecords(pending, ownerProfileId);
        if (candidate.getSyncRevision() != engine.getSyncRevision()) {
            saveStateAtomic(candidate);
            engine = candidate;
        }
        clearPendingCapturesLocked();
        return outcome.addedCount + outcome.replacedWithEarlierCount;
    }

    private List<PokedexUniversalEngine.CaptureRecord> collectPendingCapturesLocked() {
        java.util.Map<String, PokedexUniversalEngine.CaptureRecord> merged = new java.util.LinkedHashMap<>();
        File pendingFile = pendingCapturesFile();
        File pendingBak = new File(pendingFile.getPath() + ".bak");
        if (pendingFile.isFile() || pendingBak.isFile()) {
            try {
                AtomicFile atomic = new AtomicFile(pendingFile);
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                try (FileInputStream in = atomic.openRead()) {
                    byte[] chunk = new byte[4096];
                    int read;
                    while ((read = in.read(chunk)) >= 0) {
                        buffer.write(chunk, 0, read);
                    }
                }
                JSONObject root = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
                JSONArray arr = root.optJSONArray("records");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject obj = arr.optJSONObject(i);
                        if (obj == null) continue;
                        try {
                            PokedexUniversalEngine.CaptureRecord rec = recordFromJson(obj, ownerProfileId);
                            if (ownerProfileId.equals(rec.ownerProfileId)) {
                                putEarlierPending(merged, rec);
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        java.util.Map<String, PokedexUniversalEngine.CaptureRecord> mem = memoryPendingMap();
        for (PokedexUniversalEngine.CaptureRecord rec : mem.values()) {
            if (rec != null && ownerProfileId.equals(rec.ownerProfileId)) {
                putEarlierPending(merged, rec);
            }
        }
        if (!merged.isEmpty()) {
            mem.clear();
            mem.putAll(merged);
        }
        return new ArrayList<>(merged.values());
    }

    private static void putEarlierPending(
            java.util.Map<String, PokedexUniversalEngine.CaptureRecord> target,
            PokedexUniversalEngine.CaptureRecord candidate) {
        String key = candidate.key();
        PokedexUniversalEngine.CaptureRecord existing = target.get(key);
        if (existing == null || PokedexUniversalEngine.isEarlier(candidate, existing)) {
            target.put(key, candidate);
        }
    }

    private void enqueuePendingCaptureLocked(PokedexUniversalEngine.CaptureRecord record) {
        java.util.Map<String, PokedexUniversalEngine.CaptureRecord> merged = new java.util.LinkedHashMap<>();
        for (PokedexUniversalEngine.CaptureRecord existing : collectPendingCapturesLocked()) {
            putEarlierPending(merged, existing);
        }
        putEarlierPending(merged, record);
        java.util.Map<String, PokedexUniversalEngine.CaptureRecord> mem = memoryPendingMap();
        mem.clear();
        mem.putAll(merged);
        writePendingCapturesBestEffort(merged);
    }

    private void clearPendingCapturesLocked() {
        memoryPendingMap().clear();
        File file = pendingCapturesFile();
        File bakFile = new File(file.getPath() + ".bak");
        boolean deletedPrimary = !file.exists() || file.delete();
        if (bakFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            bakFile.delete();
        }
        if (!deletedPrimary) {
            writePendingCapturesBestEffort(java.util.Collections.emptyMap());
        }
    }

    private void writePendingCapturesBestEffort(java.util.Map<String, PokedexUniversalEngine.CaptureRecord> pendingMap) {
        try {
            JSONArray arr = new JSONArray();
            for (PokedexUniversalEngine.CaptureRecord r : pendingMap.values()) {
                arr.put(recordToJson(r));
            }
            JSONObject root = new JSONObject();
            root.put("schemaVersion", 1);
            root.put("extensionId", BrumExtensionContract.POKEDEX_EXTENSION_ID);
            root.put("ownerProfileId", ownerProfileId);
            root.put("records", arr);
            AtomicFile atomic = new AtomicFile(pendingCapturesFile());
            FileOutputStream out = null;
            try {
                out = atomic.startWrite();
                out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
                atomic.finishWrite(out);
            } catch (Exception e) {
                if (out != null) atomic.failWrite(out);
            }
        } catch (Exception ignored) {
        }
    }

    private void saveToDisk(PokedexUniversalEngine candidate) throws Exception {
        saveStateAtomic(candidate);
    }

    private void saveStateAtomic(PokedexUniversalEngine candidate) throws Exception {
        JSONObject root = toSyncStateJson(candidate);
        AtomicFile atomic = new AtomicFile(collectionFile());
        FileOutputStream out = null;
        try {
            out = atomic.startWrite();
            out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
            atomic.finishWrite(out);
        } catch (Exception e) {
            if (out != null) atomic.failWrite(out);
            throw e;
        }
    }

    public static PokedexUniversalEngine.CaptureRecord recordFromJson(JSONObject obj, String fallbackProfileId) {
        for (String key : new String[]{"ownerProfileId", "captureId", "speciesName", "firstCapturedGame", "firstCapturedGameId", "systemId", "capturedAt", "captureLocation"}) {
            if (obj.has(key) && !(obj.opt(key) instanceof String)) throw new IllegalArgumentException("Campo de captura deve ser texto: " + key);
        }
        if (!(obj.opt("capturedAt") instanceof String) || obj.optString("capturedAt").trim().isEmpty()) {
            throw new IllegalArgumentException("Data de captura ausente.");
        }
        int dex = obj.optInt("nationalDexNumber", 0);
        int gen = obj.optInt("generation", 1);
        boolean shiny = obj.optBoolean("isShiny", false) || "shiny".equals(obj.optString("category", ""));
        return new PokedexUniversalEngine.CaptureRecord(
                obj.optString("captureId", null),
                obj.optString("ownerProfileId", fallbackProfileId),
                dex,
                gen,
                obj.optString("speciesName", ""),
                obj.optString("speciesDescription", ""),
                shiny ? PokedexUniversalEngine.CATEGORY_SHINY : PokedexUniversalEngine.CATEGORY_NORMAL,
                obj.optString("firstCapturedGame", obj.optString("gameTitle", "Pokémon FireRed Version")),
                obj.optString("firstCapturedGameId", obj.optString("gameId", "")),
                obj.optString("systemId", "gba"),
                obj.optString("capturedAt", ""),
                obj.optString("captureLocation", PokedexUniversalEngine.UNKNOWN_LOCATION),
                obj.optString("sourceDeviceId", "android-mobile")
        );
    }

    public static JSONObject recordToJson(PokedexUniversalEngine.CaptureRecord r) throws Exception {
        JSONObject obj = new JSONObject();
        obj.put("captureId", r.captureId);
        obj.put("ownerProfileId", r.ownerProfileId);
        obj.put("nationalDexNumber", r.nationalDexNumber);
        obj.put("formattedNumber", r.formattedNumber);
        obj.put("generation", r.generation);
        obj.put("speciesName", r.speciesName);
        obj.put("speciesDescription", r.speciesDescription);
        obj.put("category", r.category);
        obj.put("isShiny", r.isShiny);
        obj.put("firstCapturedGame", r.firstCapturedGame);
        obj.put("firstCapturedGameId", r.firstCapturedGameId);
        obj.put("systemId", r.systemId);
        obj.put("capturedAt", r.capturedAt);
        obj.put("captureLocation", r.captureLocation);
        obj.put("sourceDeviceId", r.sourceDeviceId);
        return obj;
    }

    public synchronized JSONObject toSyncStateJson() throws Exception {
        return toSyncStateJson(engine);
    }

    private JSONObject toSyncStateJson(PokedexUniversalEngine source) throws Exception {
        List<PokedexUniversalEngine.CaptureRecord> records = source.sortedRecords();
        JSONArray arr = new JSONArray();
        for (PokedexUniversalEngine.CaptureRecord r : records) {
            arr.put(recordToJson(r));
        }
        JSONObject root = new JSONObject();
        root.put("schemaVersion", 1);
        root.put("extensionId", BrumExtensionContract.POKEDEX_EXTENSION_ID);
        root.put("catalogVersion", PokedexUniversalEngine.CATALOG_VERSION);
        root.put("ownerProfileId", ownerProfileId);
        root.put("syncRevision", source.getSyncRevision());
        root.put("contentSha256", source.contentSha256());
        root.put("records", arr);
        return root;
    }

    public synchronized PokedexUniversalEngine.RecordOutcome recordCapture(
            int nationalDexNumber,
            boolean isShiny,
            String gameTitle,
            String gameId,
            String systemId,
            String capturedAt,
            String captureLocation
    ) throws Exception {
        synchronized (fileLock()) {
            loadCollectionFromDiskLocked();
            List<PokedexUniversalEngine.CaptureRecord> pending = collectPendingCapturesLocked();
            PokedexUniversalEngine candidate = engine.copy();
            if (!pending.isEmpty()) {
                candidate.mergeRecords(pending, ownerProfileId);
            }
            PokedexUniversalEngine.RecordOutcome outcome = candidate.recordCapture(
                    nationalDexNumber, isShiny, gameTitle, gameId, systemId, capturedAt, captureLocation, "android-mobile");
            if (candidate.getSyncRevision() != engine.getSyncRevision()) {
                try {
                    saveStateAtomic(candidate);
                    engine = candidate;
                    if (!pending.isEmpty()) {
                        clearPendingCapturesLocked();
                    }
                } catch (Exception writeError) {
                    if (outcome != null && outcome.recorded && outcome.record != null) {
                        enqueuePendingCaptureLocked(outcome.record);
                    }
                    throw writeError;
                }
            } else {
                engine = candidate;
                if (!pending.isEmpty()) {
                    clearPendingCapturesLocked();
                }
            }
            return outcome;
        }
    }

    public synchronized PokedexUniversalEngine.MergeOutcome mergeSyncPayload(JSONObject incoming) throws Exception {
        if (incoming == null) {
            throw new IllegalArgumentException("Payload de sincronização da Pokédex inválido.");
        }
        if (!(incoming.opt("schemaVersion") instanceof Number) || incoming.getDouble("schemaVersion") != 1
                || !BrumExtensionContract.POKEDEX_EXTENSION_ID.equals(incoming.optString("extensionId"))
                || !PokedexUniversalEngine.isSupportedCatalogVersion(incoming.optString("catalogVersion"))) {
            throw new IllegalArgumentException("Documento de sincronização incompatível.");
        }
        String incomingProfile = incoming.getString("ownerProfileId");
        JSONArray arr = incoming.getJSONArray("records");
        List<PokedexUniversalEngine.CaptureRecord> list = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) list.add(recordFromJson(arr.getJSONObject(i), ownerProfileId));
        if (!PokedexUniversalEngine.canonicalRecordsHash(list).equals(incoming.getString("contentSha256")))
            throw new IllegalArgumentException("SHA-256 da sincronização inválido.");
        return transact(candidate -> candidate.mergeRecords(list, incomingProfile));
    }

    public synchronized JSONObject exportBackupJson() throws Exception {
        PokedexUniversalEngine.BackupBundle b = engine.exportBackup();
        JSONArray arr = new JSONArray();
        for (PokedexUniversalEngine.CaptureRecord r : b.records) {
            arr.put(recordToJson(r));
        }
        JSONObject out = new JSONObject();
        out.put("schemaVersion", b.schemaVersion);
        out.put("backupType", b.backupType);
        out.put("ownerProfileId", b.ownerProfileId);
        out.put("catalogVersion", PokedexUniversalEngine.CATALOG_VERSION);
        out.put("syncRevision", b.syncRevision);
        out.put("recordCount", b.recordCount);
        out.put("contentSha256", b.contentSha256);
        out.put("records", arr);
        return out;
    }

    public synchronized PokedexUniversalEngine.MergeOutcome restoreBackupJson(JSONObject bundleJson) throws Exception {
        if (bundleJson == null) {
            throw new IllegalArgumentException("Arquivo de backup da Pokédex inválido.");
        }
        // Legacy Android backups omitted catalogVersion; explicit unsupported versions are rejected.
        if (bundleJson.has("catalogVersion") && !PokedexUniversalEngine.isSupportedCatalogVersion(bundleJson.optString("catalogVersion")))
            throw new IllegalArgumentException("Versão de catálogo incompatível.");
        JSONArray arr = bundleJson.getJSONArray("records");
        List<PokedexUniversalEngine.CaptureRecord> list = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.getJSONObject(i);
                list.add(recordFromJson(item, ownerProfileId));
            }
        }
        PokedexUniversalEngine.BackupBundle bundle = new PokedexUniversalEngine.BackupBundle(
                bundleJson.optInt("schemaVersion", 0),
                bundleJson.optString("backupType", ""),
                bundleJson.optString("ownerProfileId", ownerProfileId),
                bundleJson.optInt("syncRevision", 1),
                bundleJson.optInt("recordCount", -1),
                bundleJson.optString("contentSha256", ""),
                list
        );
        return transact(candidate -> candidate.restoreBackup(bundle));
    }

    public synchronized PokedexUniversalEngine.ProjectedView projectView() {
        return engine.projectView();
    }

    public synchronized PokedexUniversalEngine.ProjectedView projectView(String scope) {
        return engine.projectView(scope);
    }
}
