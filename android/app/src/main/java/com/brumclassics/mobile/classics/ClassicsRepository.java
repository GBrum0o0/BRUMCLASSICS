package com.brumclassics.mobile.classics;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.AtomicFile;

import com.brumclassics.mobile.BuildConfig;
import com.brumclassics.mobile.emulation.IntegratedEmulatorLaunch;
import com.brumclassics.mobile.emulation.NativePspSaveTransfer;
import com.brumclassics.mobile.emulation.RetroAchievementsConsole;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ClassicsRepository {
    private static final int MAX_FILES = 10_000;
    private static final long MAX_ROM_BYTES = 8L * 1024L * 1024L * 1024L;
    private static final long MAX_SESSION_SECONDS = 24L * 60L * 60L;
    private static final long MAX_FIRMWARE_BYTES = 64L * 1024L * 1024L;

    public interface HashProvider {
        String computeHash(LocalClassic game, String systemId, File localRomFile) throws Exception;
    }

    public static final class AutoIdentifyResult {
        public final int gameId;
        public final String hash;
        public final boolean identified;
        public final boolean autoIdentified;
        public final String note;

        public AutoIdentifyResult(int gameId, String hash, boolean identified, boolean autoIdentified, String note) {
            this.gameId = Math.max(0, gameId);
            this.hash = hash == null ? "" : hash;
            this.identified = identified;
            this.autoIdentified = autoIdentified;
            this.note = note == null ? "" : note;
        }
    }

    private final Context context;
    private final ContentResolver resolver;
    private final SharedPreferences preferences;
    private final AtomicFile catalogFile;
    private final SecureSecretStore secrets;
    private final List<LocalClassic> games = new ArrayList<>();

    public ClassicsRepository(Context context) {
        this.context = context.getApplicationContext(); resolver = context.getContentResolver();
        preferences = context.getSharedPreferences("brum_classics_android", Context.MODE_PRIVATE);
        catalogFile = new AtomicFile(new File(context.getFilesDir(), "classics-everywhere-android.json"));
        secrets = new SecureSecretStore(context);
        load();
    }

    public synchronized List<LocalClassic> all() { return new ArrayList<>(games); }
    public synchronized LocalClassic find(String id) { for (LocalClassic game : games) if (game.id.equals(id)) return game; return null; }

    public boolean isAccessible(LocalClassic game) {
        if (game == null || game.uri == null || game.uri.isEmpty()) return false;
        File local = localFileFromUri(game.uri);
        if (local != null) {
            return local.isFile() && local.length() > 0;
        }
        if (!romFolderConfigured()) return false;
        try (Cursor cursor = resolver.query(
                Uri.parse(game.uri),
                new String[]{DocumentsContract.Document.COLUMN_SIZE},
                null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return false;
            return cursor.isNull(0) || cursor.getLong(0) > 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    public synchronized List<LocalClassic> accessibleForGaming() {
        List<LocalClassic> accessible = new ArrayList<>();
        boolean hasFolder = romFolderConfigured();
        boolean changed = false;
        String rootName = romFolderName();
        for (LocalClassic game : games) {
            boolean isLocalDriveDownload = localFileFromUri(game.uri) != null;
            if (!isLocalDriveDownload && !hasFolder) continue;
            if (!isAccessible(game)) continue;
            String ext = ClassicsRules.extension(game.filename);
            if ((game.systemId == null || game.systemId.isEmpty()) && needsStreamSystemProbe(ext)) {
                String pathHint = (rootName == null || rootName.isEmpty())
                        ? game.relativePath : rootName + "/" + game.relativePath;
                try (InputStream input = openClassicInputStream(game.uri)) {
                    if (input != null) {
                        String detected = EmulationIdentity.detectSystemFromStream(input, pathHint);
                        if (!detected.isEmpty()) {
                            game.systemId = detected;
                            changed = true;
                        }
                    }
                } catch (Exception ignored) {}
            }
            accessible.add(game);
        }
        if (changed) {
            try { save(); } catch (Exception ignored) {}
        }
        return accessible;
    }

    public boolean romFolderConfigured() { return !preferences.getString("rom_tree", "").isEmpty(); }
    public boolean runtimeFolderConfigured() { return !preferences.getString("runtime_tree", "").isEmpty(); }
    public String romFolderName() { return preferences.getString("rom_tree_name", "ROMs"); }
    public String runtimeFolderName() { return preferences.getString("runtime_tree_name", "Runtime Logs"); }
    public String raUsername() { return secrets.get("ra_username"); }
    public String raKey() { return secrets.get("ra_key"); }
    public String raRuntimeToken() { return secrets.get("ra_runtime_token"); }

    public boolean hasRaRuntimeToken() {
        String token = raRuntimeToken();
        return token != null && !token.trim().isEmpty();
    }

    public boolean hasRaWebApiKeyOnly() {
        String key = raKey();
        return !hasRaRuntimeToken() && key != null && !key.trim().isEmpty();
    }

    public void configureRetroAchievements(String username, String key) throws Exception {
        String cleanUser = username == null ? "" : username.trim(); String cleanKey = key == null ? "" : key.trim();
        if (cleanUser.isEmpty() || (cleanKey.isEmpty() && raRuntimeToken().isEmpty())) throw new IllegalArgumentException("Preencha usuário e Web API Key.");
        secrets.put("ra_username", cleanUser);
        if (!cleanKey.isEmpty()) secrets.put("ra_key", cleanKey);
    }

    public String loginRetroAchievementsRuntime(String username, String password) throws Exception {
        String cleanUser = username == null ? "" : username.trim();
        String pass = password == null ? "" : password;
        if (cleanUser.isEmpty() || pass.isEmpty()) throw new IllegalArgumentException("Informe usuário e senha RetroAchievements.");
        String body = "r=login2&u=" + java.net.URLEncoder.encode(cleanUser, "UTF-8")
            + "&p=" + java.net.URLEncoder.encode(pass, "UTF-8");
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL("https://retroachievements.org/dorequest.php").openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", "BRUMCLASSICSAndroid/" + BuildConfig.VERSION_NAME);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try {
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            try (java.io.OutputStream out = conn.getOutputStream()) { out.write(payload); }
            int code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream();
            String resp = stream == null ? "" : new String(readAll(stream, 1024 * 1024), StandardCharsets.UTF_8);
            JSONObject json = new JSONObject(resp);
            if (code < 200 || code >= 300 || !json.optBoolean("Success", false)) {
                throw new IllegalStateException(json.optString("Error", "Falha no login RetroAchievements."));
            }
            String token = json.optString("Token", "").trim();
            if (token.isEmpty()) throw new IllegalStateException("Servidor não retornou token de sessão.");
            String canonUser = json.optString("User", cleanUser).trim();
            secrets.put("ra_username", canonUser.isEmpty() ? cleanUser : canonUser);
            secrets.put("ra_runtime_token", token);
            return secrets.get("ra_username");
        } finally {
            conn.disconnect();
        }
    }

    public void clearRetroAchievementsRuntimeToken() throws Exception {
        secrets.put("ra_runtime_token", "");
    }

    public synchronized List<LocalClassic> configureRomTree(Uri tree) throws Exception {
        persistTree(tree); preferences.edit().putString("rom_tree", tree.toString()).putString("rom_tree_name", treeName(tree, "ROMs")).commit();
        return scan();
    }

    public synchronized List<LocalClassic> scan() throws Exception {
        String rawTree = preferences.getString("rom_tree", "");
        if (rawTree.isEmpty()) throw new IllegalStateException("Selecione uma pasta de ROMs em Perfil → CLASSICS no Android.");
        Uri tree = Uri.parse(rawTree);
        Map<String, LocalClassic> previous = new HashMap<>(); for (LocalClassic game : games) previous.put(game.id, game);
        List<LocalClassic> found = scanTree(tree, previous);
        Map<String, Integer> filenameCounts = new HashMap<>();
        for (LocalClassic game : found) { String key = game.filename.toLowerCase(Locale.ROOT); filenameCounts.put(key, filenameCounts.containsKey(key) ? filenameCounts.get(key) + 1 : 1); }
        List<LocalClassic> unique = new ArrayList<>();
        for (LocalClassic game : found) if (filenameCounts.get(game.filename.toLowerCase(Locale.ROOT)) == 1) unique.add(game);
        Collections.sort(unique, Comparator.comparing(item -> item.title.toLowerCase(Locale.ROOT)));
        games.clear(); games.addAll(unique); save(); return all();
    }

    public synchronized int duplicateCount() throws Exception {
        String rawTree = preferences.getString("rom_tree", ""); if (rawTree.isEmpty()) return 0;
        List<LocalClassic> found = scanTree(Uri.parse(rawTree), new HashMap<>());
        Map<String, Integer> counts = new HashMap<>(); for (LocalClassic game : found) { String key = game.filename.toLowerCase(Locale.ROOT); counts.put(key, counts.containsKey(key) ? counts.get(key) + 1 : 1); }
        int duplicates = 0; for (LocalClassic game : found) if (counts.get(game.filename.toLowerCase(Locale.ROOT)) > 1) duplicates++;
        return duplicates;
    }

    public synchronized void configureRuntimeTree(Uri tree) throws Exception {
        persistTree(tree); preferences.edit().putString("runtime_tree", tree.toString()).putString("runtime_tree_name", treeName(tree, "Runtime Logs")).commit();
        for (LocalClassic game : games) game.counterReset = true;
        save();
    }

    public synchronized void updateLinks(String id, int raGameId, String launcherGameId) throws Exception {
        LocalClassic game = find(id); if (game == null) return;
        int nextId = Math.max(0, raGameId);
        if (game.raGameId != nextId) {
            game.progressUsername = "";
            game.progressTitle = "";
            game.progressUpdatedAt = 0;
            game.achievements.clear();
            game.raAutoIdentified = false;
        }
        game.raGameId = nextId;
        game.launcherGameId = launcherGameId == null ? "" : launcherGameId;
        save();
    }

    public synchronized boolean recordAutoIdentifiedRaGameId(String idOrFilename, int gameId) throws Exception {
        return recordAutoIdentifiedRaGameId(idOrFilename, gameId, "");
    }

    public synchronized boolean recordAutoIdentifiedRaGameId(String idOrFilename, int gameId, String hash) throws Exception {
        if (gameId <= 0 || idOrFilename == null || idOrFilename.trim().isEmpty()) return false;
        LocalClassic current = find(idOrFilename);
        if (current == null) {
            for (LocalClassic item : games) {
                if (item.filename != null && item.filename.equalsIgnoreCase(idOrFilename.trim())) {
                    current = item;
                    break;
                }
            }
        }
        if (current == null) return false;
        String cleanHash = hash == null ? "" : hash.trim().toLowerCase(Locale.ROOT);
        String nextHash = cleanHash.isEmpty() ? (current.raHash == null ? "" : current.raHash) : cleanHash;
        if (current.raGameId != gameId || !nextHash.equals(current.raHash) || !current.raAutoIdentified) {
            if (current.raGameId != gameId) {
                current.progressUsername = "";
                current.progressTitle = "";
                current.progressUpdatedAt = 0;
                current.achievements.clear();
            }
            current.raGameId = gameId;
            current.raHash = nextHash;
            current.raAutoIdentified = true;
            save();
        }
        return true;
    }

    public AutoIdentifyResult autoIdentifyRetroAchievementsBlocking(LocalClassic game,
                                                                    RetroAchievementsClient client,
                                                                    HashProvider hashProvider) throws Exception {
        return autoIdentifyRetroAchievementsBlocking(game, client, hashProvider, false);
    }

    public AutoIdentifyResult autoIdentifyRetroAchievementsBlocking(LocalClassic game,
                                                                    RetroAchievementsClient client,
                                                                    HashProvider hashProvider,
                                                                    boolean force) throws Exception {
        if (game == null || client == null || hashProvider == null) {
            throw new IllegalArgumentException("Parâmetros obrigatórios para auto-identificação RetroAchievements.");
        }
        LocalClassic stored;
        String systemId;
        synchronized (this) {
            stored = find(game.id);
            if (stored == null) throw new IllegalStateException("Atualize a pasta de ROMs antes de identificar.");
            String prevSys = stored.systemId;
            ensureIdentity(stored);
            if (!stored.systemId.equals(prevSys)) save();
            systemId = stored.systemId;
        }
        if ("3ds".equalsIgnoreCase(systemId)) {
            return new AutoIdentifyResult(0, "", false, false,
                "Nintendo 3DS não possui suporte oficial no RetroAchievements.");
        }
        if (RetroAchievementsConsole.idForSystem(systemId) == 0) {
            return new AutoIdentifyResult(0, "", false, false,
                "Este sistema não possui suporte ao RetroAchievements.");
        }
        if (!force && stored.raGameId > 0) {
            if (stored.achievements.isEmpty()) {
                refreshStoredProgressBestEffort(stored.id, stored.raGameId, client);
            }
            return new AutoIdentifyResult(stored.raGameId, stored.raHash, true, stored.raAutoIdentified, "");
        }

        File localRom = resolveRomFileForHashing(stored);
        String rawHash = hashProvider.computeHash(stored, systemId, localRom);
        String cleanHash = rawHash == null ? "" : rawHash.trim().toLowerCase(Locale.ROOT);
        if (cleanHash.isEmpty()) {
            String ext = ClassicsRules.extension(stored.filename);
            String note;
            if ("cso".equals(ext) || "chd".equals(ext) || "rvz".equals(ext) || "7z".equals(ext)) {
                note = "Formato ." + ext + " não suportado para identificação automática por hash neste aparelho (use .iso/.cue/.gba/.sfc ou inicie o jogo).";
            } else {
                note = "Não foi possível calcular o hash oficial desta ROM.";
            }
            return new AutoIdentifyResult(0, "", false, false, note);
        }

        int resolvedGameId = client.resolveGameIdBlocking(cleanHash);
        if (resolvedGameId > 0) {
            RetroAchievementsClient.ProgressResult progress = fetchProgressBestEffort(resolvedGameId, client);
            String username = raUsername();
            synchronized (this) {
                LocalClassic current = find(stored.id);
                if (current != null && (current.raGameId <= 0 || current.raGameId == resolvedGameId || force)) {
                    if (current.raGameId != resolvedGameId) {
                        current.progressUsername = "";
                        current.progressTitle = "";
                        current.progressUpdatedAt = 0;
                        current.achievements.clear();
                    }
                    current.raGameId = resolvedGameId;
                    current.raHash = cleanHash;
                    current.raAutoIdentified = true;
                    if (progress != null && !username.isEmpty()) {
                        current.progressUsername = username;
                        current.progressTitle = progress.title;
                        current.progressUpdatedAt = System.currentTimeMillis();
                        current.achievements.clear();
                        current.achievements.addAll(progress.achievements);
                    }
                    save();
                }
            }
            return new AutoIdentifyResult(resolvedGameId, cleanHash, true, true, "");
        }

        synchronized (this) {
            LocalClassic current = find(stored.id);
            if (current != null) {
                current.raHash = cleanHash;
                save();
            }
        }
        String prefix = cleanHash.length() >= 8 ? cleanHash.substring(0, 8) : cleanHash;
        return new AutoIdentifyResult(0, cleanHash, false, false,
            "Hash oficial (" + prefix + "…) não encontrado no catálogo RetroAchievements (pode ser hack, tradução ou versão alternativa).");
    }

    private RetroAchievementsClient.ProgressResult fetchProgressBestEffort(int gameId, RetroAchievementsClient client) {
        String username = raUsername();
        if (username == null || username.trim().isEmpty()) return null;
        String key = raKey();
        if (key != null && !key.trim().isEmpty()) {
            try { return client.fetchProgressBlocking(gameId, username, key); } catch (Exception ignored) {}
        }
        String token = raRuntimeToken();
        if (token != null && !token.trim().isEmpty()) {
            try { return client.fetchProgressViaRuntimeBlocking(gameId, username, token); } catch (Exception ignored) {}
        }
        return null;
    }

    private void refreshStoredProgressBestEffort(String id, int gameId, RetroAchievementsClient client) {
        RetroAchievementsClient.ProgressResult progress = fetchProgressBestEffort(gameId, client);
        if (progress == null) return;
        String username = raUsername();
        synchronized (this) {
            LocalClassic current = find(id);
            if (current != null && current.raGameId == gameId && !username.isEmpty()) {
                current.progressUsername = username;
                current.progressTitle = progress.title;
                current.progressUpdatedAt = System.currentTimeMillis();
                current.achievements.clear();
                current.achievements.addAll(progress.achievements);
                try { save(); } catch (Exception ignored) {}
            }
        }
    }

    private File resolveRomFileForHashing(LocalClassic stored) throws Exception {
        File local = localFileFromUri(stored.uri);
        if (local != null && local.isFile()) return local;
        String ext = ClassicsRules.extension(stored.filename);
        if ("cue".equals(ext) || "m3u".equals(ext) || "gdi".equals(ext)) return null;
        File playDirectory = new File(context.getCacheDir(), "integrated-play");
        File rom;
        if ("arcade".equals(stored.systemId) || "mame".equals(stored.systemId)) {
            String safeName = new File(stored.filename).getName();
            File arcadeDir = new File(playDirectory, stored.contentSha256);
            if (!arcadeDir.isDirectory() && !arcadeDir.mkdirs()) return null;
            rom = new File(arcadeDir, safeName);
        } else {
            rom = new File(playDirectory, stored.contentSha256 + "." + ext);
        }
        if (rom.isFile() && rom.length() > 0) return rom;
        if (stored.fileSize <= 0 || stored.fileSize > MAX_ROM_BYTES) return null;
        if (!playDirectory.isDirectory() && !playDirectory.mkdirs()) return null;
        File temporary = new File(rom.getParentFile(), stored.contentSha256 + ".hash.tmp");
        try (InputStream input = openClassicInputStream(stored.uri); FileOutputStream output = new FileOutputStream(temporary)) {
            if (input == null) return null;
            byte[] buffer = new byte[1024 * 1024];
            int read;
            long total = 0;
            while ((read = input.read(buffer)) >= 0) {
                if (read == 0) continue;
                total += read;
                if (total > MAX_ROM_BYTES) throw new IllegalStateException("A ROM ultrapassa o limite seguro do aplicativo.");
                output.write(buffer, 0, read);
            }
            output.getFD().sync();
        } catch (Exception error) {
            temporary.delete();
            throw error;
        }
        if (rom.exists() && !rom.delete()) { temporary.delete(); return null; }
        if (!temporary.renameTo(rom)) { temporary.delete(); return null; }
        return rom;
    }

    public synchronized boolean updateProgress(String id, int requestedGameId, String username, String title, List<LocalClassic.Achievement> achievements) throws Exception {
        LocalClassic game = find(id);
        if (game == null || game.raGameId != requestedGameId || !raUsername().equalsIgnoreCase(username)) return false;
        game.progressUsername = username; game.progressTitle = title; game.progressUpdatedAt = System.currentTimeMillis();
        game.achievements.clear(); game.achievements.addAll(achievements); save();
        return true;
    }

    public synchronized void prepareLaunch(LocalClassic game) throws Exception {
        LocalClassic stored = find(game.id); if (stored == null) throw new IllegalStateException("Atualize a pasta de ROMs antes de jogar.");
        ensureIdentity(stored);
        ensureUniqueLogName(stored);
        if (stored.streamId == null || stored.streamId.isEmpty()) stored.streamId = java.util.UUID.randomUUID().toString();
        if (runtimeFolderConfigured() && stored.lastObservedSeconds == 0 && stored.creditedSeconds == 0 && !stored.counterReset) {
            Long observed = observedRuntime(stored.filename); if (observed != null) stored.lastObservedSeconds = observed;
        }
        stored.lastPlayedAt = System.currentTimeMillis(); save();
        preferences.edit().putString("active_game", stored.id).putLong("active_launched", stored.lastPlayedAt).putLong("active_backgrounded", 0).commit();
    }

    public synchronized IntegratedEmulatorLaunch prepareIntegratedLaunch(LocalClassic game) throws Exception {
        LocalClassic stored = find(game.id);
        if (stored == null) throw new IllegalStateException("Atualize a pasta de ROMs antes de jogar.");
        ensureIdentity(stored);
        if (!CoreRegistry.supportsIntegrated(stored.systemId, stored.filename)) {
            throw new IllegalStateException("Este sistema ainda usa o RetroArch no Android.");
        }
        CoreRegistry.Descriptor core = CoreRegistry.integratedCore(stored.systemId, stored.filename);
        if (core == null) throw new IllegalStateException("Nenhum núcleo integrado aprovado está disponível para este sistema.");

        if ("psp".equals(stored.systemId)) {
            // Called by the launch worker before opening a core or writing new native saves.
            File appFiles = context.getFilesDir().getCanonicalFile();
            NativePspSaveTransfer transfer = new NativePspSaveTransfer(new File(appFiles, "integrated-emulator/saves/psp/PSP/SAVEDATA"), () -> false);
            transfer.withClosedEmulators(() -> { transfer.recover(); return null; });
        }

        String extension = ClassicsRules.extension(stored.filename);
        boolean directDocument = "ps2".equals(stored.systemId) || "neogeo".equals(stored.systemId);
        File localDownloaded = localFileFromUri(stored.uri);
        File rom = null;
        if (localDownloaded != null && localDownloaded.isFile()) {
            rom = localDownloaded;
        } else if (!directDocument) {
            File playDirectory = new File(context.getCacheDir(), "integrated-play");
            if ("arcade".equals(stored.systemId) || "mame".equals(stored.systemId)) {
                String safeName = new File(stored.filename).getName();
                File arcadeDir = new File(playDirectory, stored.contentSha256);
                if (!arcadeDir.isDirectory() && !arcadeDir.mkdirs()) throw new IllegalStateException("Não foi possível preparar a área privada da ROM.");
                rom = new File(arcadeDir, safeName);
            } else {
                rom = new File(playDirectory, stored.contentSha256 + "." + extension);
            }
            if (!playDirectory.isDirectory() && !playDirectory.mkdirs()) throw new IllegalStateException("Não foi possível preparar a área privada da ROM.");
            if (!rom.isFile() || rom.length() != stored.fileSize) {
                File temporary = new File(rom.getParentFile(), stored.contentSha256 + ".tmp");
                try (InputStream input = openClassicInputStream(stored.uri); FileOutputStream output = new FileOutputStream(temporary)) {
                    if (input == null) throw new IllegalStateException("O Android não liberou a leitura desta ROM.");
                    byte[] buffer = new byte[1024 * 1024]; int read; long total = 0;
                    while ((read = input.read(buffer)) >= 0) {
                        if (read == 0) continue;
                        total += read;
                        if (total > MAX_ROM_BYTES) throw new IllegalStateException("A ROM ultrapassa o limite seguro do aplicativo.");
                        output.write(buffer, 0, read);
                    }
                    output.getFD().sync();
                } catch (Exception error) { temporary.delete(); throw error; }
                if (rom.exists() && !rom.delete()) { temporary.delete(); throw new IllegalStateException("Não foi possível substituir a cópia temporária da ROM."); }
                if (!temporary.renameTo(rom)) { temporary.delete(); throw new IllegalStateException("Não foi possível concluir a cópia protegida da ROM."); }
            }
        }

        File root = new File(context.getFilesDir(), "integrated-emulator");
        File systemDirectory = new File(root, "psp".equals(stored.systemId) ? "system-ppsspp-v1" : "system");
        File saveDirectory = new File(new File(root, "saves"), stored.systemId);
        if ((!systemDirectory.isDirectory() && !systemDirectory.mkdirs()) || (!saveDirectory.isDirectory() && !saveDirectory.mkdirs())) {
            throw new IllegalStateException("Não foi possível criar a pasta segura de saves.");
        }
        if ("psp".equals(stored.systemId)) CoreAssets.installPpsspp(context.getAssets(), systemDirectory);
        if ("3ds".equals(stored.systemId)) {
            File sysdata = new File(new File(systemDirectory, "Azahar"), "sysdata");
            if (!sysdata.isDirectory()) sysdata.mkdirs();
            for (String keyFile : new String[]{"aes_keys.txt", "seeddb.bin"}) {
                copyFileIfChanged(new File(systemDirectory, keyFile), new File(sysdata, keyFile));
            }
        }
        if ("dreamcast".equals(stored.systemId) || "dc".equals(stored.systemId)) {
            File dcDir = new File(systemDirectory, "dc");
            if (!dcDir.isDirectory()) dcDir.mkdirs();
            for (String dcFile : new String[]{"dc_boot.bin", "dc_flash.bin"}) {
                copyFileIfChanged(new File(systemDirectory, dcFile), new File(dcDir, dcFile));
            }
        }
        if ("neogeo".equals(stored.systemId) &&
            !new File(systemDirectory, "aes.zip").isFile() && !new File(systemDirectory, "neogeo.zip").isFile()) {
            throw new IllegalStateException("BIOS do Neo Geo ausente. Coloque aes.zip ou neogeo.zip dentro da pasta de ROMs e verifique a pasta novamente.");
        }
        stored.lastPlayedAt = System.currentTimeMillis();
        save();
        return new IntegratedEmulatorLaunch(
            stored.id, stored.title, stored.canonicalGameId, stored.systemId, stored.contentSha256,
            core.id, core.displayName, core.version, core.androidLibraryName, stored.raGameId,
            rom, directDocument ? stored.uri : "", new File(saveDirectory, stored.contentSha256 + ".srm"),
            new File(saveDirectory, stored.contentSha256 + ".save.json"), systemDirectory
        );
    }

    public synchronized String resolveSystemId(LocalClassic game) throws Exception {
        LocalClassic stored = find(game.id);
        if (stored == null) return game.systemId == null ? "" : game.systemId;
        String previousSystemId = stored.systemId;
        ensureIdentity(stored);
        if (!stored.systemId.equals(previousSystemId)) save();
        return stored.systemId;
    }

    public synchronized IntegratedEmulatorLaunch prepareSaveSyncTarget(LocalClassic game) throws Exception {
        LocalClassic stored = find(game.id);
        if (stored == null) throw new IllegalStateException("Atualize a pasta de ROMs antes de sincronizar o save.");
        String previousIdentity = stored.canonicalGameId;
        ensureIdentity(stored);
        if ("psp".equals(stored.systemId)) {
            throw new IllegalStateException("Os saves de PSP estão preservados neste aparelho. A sincronização de pastas PSP ainda não está disponível.");
        }
        if (!CoreRegistry.supportsIntegrated(stored.systemId, stored.filename)) {
            throw new IllegalStateException("Este jogo ainda não usa um núcleo integrado compatível com save direto.");
        }
        CoreRegistry.Descriptor core = CoreRegistry.integratedCore(stored.systemId, stored.filename);
        if (core == null) throw new IllegalStateException("Nenhum núcleo integrado disponível para este sistema.");
        File root = new File(context.getFilesDir(), "integrated-emulator");
        File systemDirectory = new File(root, "system");
        File saveDirectory = new File(new File(root, "saves"), stored.systemId);
        if ((!systemDirectory.isDirectory() && !systemDirectory.mkdirs()) || (!saveDirectory.isDirectory() && !saveDirectory.mkdirs())) {
            throw new IllegalStateException("Não foi possível criar a pasta segura de saves.");
        }
        if (!stored.canonicalGameId.equals(previousIdentity)) save();
        return new IntegratedEmulatorLaunch(
            stored.id, stored.title, stored.canonicalGameId, stored.systemId, stored.contentSha256,
            core.id, core.displayName, core.version, core.androidLibraryName, stored.raGameId,
            null, stored.uri, new File(saveDirectory, stored.contentSha256 + ".srm"),
            new File(saveDirectory, stored.contentSha256 + ".save.json"), systemDirectory
        );
    }

    public synchronized String preparePspSaveSyncIdentity(LocalClassic game) throws Exception {
        LocalClassic stored = find(game.id);
        if (stored == null) throw new IllegalStateException("Atualize a pasta de ROMs antes de sincronizar.");
        ensureIdentity(stored);
        if (!"psp".equals(stored.systemId)) throw new IllegalStateException("Este jogo não é PSP.");
        save();
        return stored.canonicalGameId;
    }

    public synchronized SessionResult finishIntegratedSession(String gameId, long elapsedSeconds) throws Exception {
        LocalClassic game = find(gameId);
        if (game == null) return null;
        long added = Math.max(0L, Math.min(MAX_SESSION_SECONDS, elapsedSeconds));
        game.creditedSeconds += added;
        save();
        return new SessionResult(game.id, added, "BRUM Core");
    }

    public synchronized LocalClassic registerDownloadedClassic(File downloadedFile, String relativePath,
                                                              String systemHint, String driveFileId) throws Exception {
        if (downloadedFile == null || !downloadedFile.isFile() || downloadedFile.length() <= 0) {
            throw new IllegalArgumentException("Arquivo baixado inválido ou ausente.");
        }
        String fileUri = Uri.fromFile(downloadedFile).toString();
        String rel = (relativePath == null || relativePath.isEmpty()) ? downloadedFile.getName() : relativePath;
        String id = (driveFileId != null && !driveFileId.isEmpty()) ? ("drive:" + driveFileId) : sha256(fileUri);
        LocalClassic existing = find(id);
        if (existing == null) {
            existing = new LocalClassic(id, fileUri, rel, downloadedFile.getName(),
                ClassicsRules.cleanTitle(downloadedFile.getName()), downloadedFile.length());
            games.add(existing);
        } else {
            existing.uri = fileUri;
            existing.relativePath = rel;
            existing.filename = downloadedFile.getName();
            existing.fileSize = downloadedFile.length();
        }
        if ((existing.systemId == null || existing.systemId.isEmpty()) && systemHint != null && !systemHint.isEmpty()) {
            existing.systemId = systemHint;
        }
        ensureIdentity(existing);
        save();
        return existing;
    }

    public synchronized void clearDownloadedClassicLocation(String driveFileId) throws Exception {
        if (driveFileId == null || driveFileId.trim().isEmpty()) return;
        LocalClassic existing = find("drive:" + driveFileId.trim());
        if (existing == null) return;
        existing.uri = "";
        save();
    }

    private File localFileFromUri(String uriString) {
        if (uriString == null || uriString.isEmpty()) return null;
        if (uriString.startsWith("file://")) {
            String path = Uri.parse(uriString).getPath();
            return path == null || path.isEmpty() ? null : new File(path);
        }
        if (uriString.startsWith("/")) {
            return new File(uriString);
        }
        return null;
    }

    private InputStream openClassicInputStream(String uriString) throws Exception {
        File local = localFileFromUri(uriString);
        if (local != null) {
            return new FileInputStream(local);
        }
        return resolver.openInputStream(Uri.parse(uriString));
    }

    private void ensureIdentity(LocalClassic stored) throws Exception {
        if (!stored.canonicalGameId.isEmpty() && !stored.contentSha256.isEmpty() && !stored.systemId.isEmpty()) return;
        EmulationIdentity identity;
        try (InputStream input = openClassicInputStream(stored.uri)) {
            if (input == null) throw new IllegalStateException("O Android não liberou a leitura desta ROM.");
            identity = EmulationIdentity.inspect(input, stored.relativePath);
        }
        stored.systemId = identity.systemId;
        stored.contentSha256 = identity.contentSha256;
        stored.canonicalGameId = identity.canonicalGameId();
        String resolvedCore = CoreRegistry.retroArchCore(stored.systemId, stored.filename);
        stored.coreId = resolvedCore == null ? "" : resolvedCore;
    }

    public void markSessionBackgrounded() {
        if (preferences.getString("active_game", "").isEmpty() || preferences.getLong("active_backgrounded", 0) != 0) return;
        preferences.edit().putLong("active_backgrounded", System.currentTimeMillis()).commit();
    }

    public void cancelSession() {
        preferences.edit().remove("active_game").remove("active_launched").remove("active_backgrounded").commit();
    }

    public synchronized SessionResult finishReturnedSession() throws Exception {
        String id = preferences.getString("active_game", ""); long backgrounded = preferences.getLong("active_backgrounded", 0);
        if (id.isEmpty() || backgrounded == 0) return null;
        preferences.edit().remove("active_game").remove("active_launched").remove("active_backgrounded").commit();
        LocalClassic game = find(id); if (game == null) return null;
        long added = 0; String source;
        if (runtimeFolderConfigured()) {
            Long observed = observedRuntime(game.filename); source = "log do RetroArch";
            if (observed != null) {
                if (game.counterReset || observed < game.lastObservedSeconds) { game.counterReset = true; save(); throw new IllegalStateException("O contador diminuiu ou a pasta mudou. Reestabeleça o ponto de partida; as horas anteriores foram preservadas."); }
                added = observed - game.lastObservedSeconds; game.lastObservedSeconds = observed; game.creditedSeconds += added;
            }
        } else {
            long elapsed = Math.max(0L, (System.currentTimeMillis() - backgrounded) / 1000L); source = "cronômetro de contingência";
            if (elapsed > 0 && elapsed <= MAX_SESSION_SECONDS) { added = elapsed; game.creditedSeconds += elapsed; }
        }
        save(); return new SessionResult(game.id, added, source);
    }

    public synchronized void rebaseline(String id) throws Exception {
        LocalClassic game = find(id); if (game == null) return;
        Long observed = observedRuntime(game.filename); if (observed == null) throw new IllegalStateException("Feche o conteúdo no RetroArch para criar o log e tente novamente.");
        game.lastObservedSeconds = observed; game.counterReset = false; save();
    }

    public synchronized void bindForServer(LocalClassic game, String fingerprint) throws Exception {
        if (game.launcherGameId.isEmpty()) throw new IllegalStateException("Vincule o mesmo jogo do launcher antes de enviar horas.");
        if ((!game.serverFingerprint.isEmpty() && !game.serverFingerprint.equals(fingerprint))) throw new IllegalStateException("Estas horas estão vinculadas a outro computador.");
        game.serverFingerprint = fingerprint; save();
    }

    public synchronized void acknowledge(String id, long sentSeconds, long acceptedSeconds, String resolvedGameId) throws Exception {
        LocalClassic game = find(id); if (game == null) return;
        if (acceptedSeconds != sentSeconds) throw new IllegalStateException("O PC confirmou um contador diferente; as horas foram preservadas sem duplicação.");
        game.acknowledgedSeconds = Math.max(game.acknowledgedSeconds, sentSeconds);
        if (game.launcherGameId.isEmpty() && resolvedGameId != null) game.launcherGameId = resolvedGameId;
        save();
    }

    private List<LocalClassic> scanTree(Uri tree, Map<String, LocalClassic> previous) throws Exception {
        List<LocalClassic> result = new ArrayList<>(); Set<String> visited = new HashSet<>();
        String rootName = treeName(tree, "");
        String rootId = DocumentsContract.getTreeDocumentId(tree);
        ArrayDeque<Node> queue = new ArrayDeque<>(); queue.add(new Node(rootId, ""));
        String[] projection = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE};
        while (!queue.isEmpty() && result.size() < MAX_FILES) {
            Node parent = queue.removeFirst(); if (!visited.add(parent.documentId)) continue;
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent.documentId);
            try (Cursor cursor = resolver.query(children, projection, null, null, null)) {
                if (cursor == null) throw new IllegalStateException("A pasta de ROMs não pode ser lida.");
                while (cursor.moveToNext() && result.size() < MAX_FILES) {
                    String documentId = cursor.getString(0); String name = cursor.getString(1); String mime = cursor.getString(2);
                    long size = cursor.isNull(3) ? 0L : cursor.getLong(3); String relative = parent.relative.isEmpty() ? name : parent.relative + "/" + name;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) { queue.addLast(new Node(documentId, relative)); continue; }
                    if (name == null || size <= 0 || size > MAX_ROM_BYTES) continue;
                    Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, documentId);
                    if (ClassicsRules.isFirmwareOrBiosFile(name)) {
                        if (size <= MAX_FIRMWARE_BYTES) {
                            try { installFirmware(document, name, size); } catch (Exception ignored) {}
                        }
                        continue;
                    }
                    if (!ClassicsRules.accepts(name)) continue;
                    String id = sha256(document.toString());
                    LocalClassic game = previous.get(id);
                    if (game == null) game = new LocalClassic(id, document.toString(), relative, name, ClassicsRules.cleanTitle(name), size);
                    else { game.uri = document.toString(); game.relativePath = relative; game.filename = name; game.title = ClassicsRules.cleanTitle(name); game.fileSize = size; }
                    String ext = ClassicsRules.extension(name);
                    if ((game.systemId == null || game.systemId.isEmpty()) && needsStreamSystemProbe(ext)) {
                        String pathHint = (rootName == null || rootName.isEmpty()) ? relative : rootName + "/" + relative;
                        try (InputStream input = resolver.openInputStream(document)) {
                            if (input != null) {
                                String detected = EmulationIdentity.detectSystemFromStream(input, pathHint);
                                if (!detected.isEmpty()) game.systemId = detected;
                            }
                        } catch (Exception ignored) {}
                    }
                    result.add(game);
                }
            }
        }
        return result;
    }

    private static boolean needsStreamSystemProbe(String ext) {
        return "iso".equals(ext) || "pbp".equals(ext) || "prx".equals(ext)
            || "cue".equals(ext) || "chd".equals(ext) || "m3u".equals(ext)
            || "bin".equals(ext) || "zip".equals(ext) || "7z".equals(ext)
            || "ciso".equals(ext) || "gcm".equals(ext);
    }

    private void installFirmware(Uri source, String name, long size) throws Exception {
        if (size <= 0 || size > MAX_FIRMWARE_BYTES) throw new IllegalStateException("A BIOS " + name + " tem tamanho inválido.");
        File directory = new File(new File(context.getFilesDir(), "integrated-emulator"), "system");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IllegalStateException("Não foi possível preparar a pasta de BIOS.");
        File target = new File(directory, ClassicsRules.canonicalFirmwareFilename(name));
        String existingSha = (target.isFile() && target.length() == size) ? sha256File(target) : "";
        File temporary = new File(directory, target.getName() + ".tmp");
        String sourceSha;
        try (InputStream input = resolver.openInputStream(source); FileOutputStream output = new FileOutputStream(temporary)) {
            if (input == null) throw new IllegalStateException("O Android não liberou a BIOS " + name + ".");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[256 * 1024]; int read; long total = 0;
            while ((read = input.read(buffer)) >= 0) {
                if (read == 0) continue;
                total += read; if (total > MAX_FIRMWARE_BYTES) throw new IllegalStateException("A BIOS " + name + " é grande demais.");
                digest.update(buffer, 0, read);
                output.write(buffer, 0, read);
            }
            output.getFD().sync();
            sourceSha = hex(digest.digest());
        } catch (Exception error) { temporary.delete(); throw error; }
        // BIOS images often share the same length; skip overwrite only when bytes match.
        if (!existingSha.isEmpty() && existingSha.equals(sourceSha)) {
            temporary.delete();
            return;
        }
        if (target.exists() && !target.delete()) { temporary.delete(); throw new IllegalStateException("Não foi possível atualizar a BIOS " + name + "."); }
        if (!temporary.renameTo(target)) { temporary.delete(); throw new IllegalStateException("Não foi possível instalar a BIOS " + name + "."); }
    }

    private static void copyFileIfChanged(File src, File dst) {
        if (!src.isFile()) return;
        try {
            if (dst.isFile() && dst.length() == src.length() && sha256File(dst).equals(sha256File(src))) {
                return;
            }
            File tmp = new File(dst.getParentFile(), dst.getName() + ".tmp");
            try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.getFD().sync();
            } catch (Exception err) {
                tmp.delete();
                return;
            }
            if (dst.exists() && !dst.delete()) { tmp.delete(); return; }
            if (!tmp.renameTo(dst)) tmp.delete();
        } catch (Exception ignored) {}
    }

    private static String sha256File(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) digest.update(buf, 0, n);
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte item : bytes) result.append(String.format(Locale.ROOT, "%02x", item & 0xff));
        return result.toString();
    }

    private Long observedRuntime(String filename) throws Exception {
        String raw = preferences.getString("runtime_tree", ""); if (raw.isEmpty()) return null;
        Uri tree = Uri.parse(raw); String rootId = DocumentsContract.getTreeDocumentId(tree); String wanted = ClassicsRules.runtimeLogName(filename);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId);
        String[] projection = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE};
        try (Cursor cursor = resolver.query(children, projection, null, null, null)) {
            if (cursor == null) throw new IllegalStateException("A pasta de logs não pode ser lida.");
            while (cursor.moveToNext()) {
                if (!wanted.equalsIgnoreCase(cursor.getString(1))) continue;
                long size = cursor.isNull(2) ? 0 : cursor.getLong(2); if (size <= 0 || size > 65_536) throw new IllegalStateException("Log inválido ou grande demais.");
                Uri file = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0));
                try (InputStream input = resolver.openInputStream(file)) { return ClassicsRules.parseRuntimeSeconds(new String(readAll(input, 65_536), StandardCharsets.UTF_8)); }
            }
        }
        return null;
    }

    private void ensureUniqueLogName(LocalClassic selected) {
        String wanted = ClassicsRules.runtimeLogName(selected.filename);
        int matches = 0; for (LocalClassic game : games) if (wanted.equalsIgnoreCase(ClassicsRules.runtimeLogName(game.filename))) matches++;
        if (matches != 1) throw new IllegalStateException("Duas ROMs usam o mesmo nome de log. Renomeie os arquivos para distinguir as horas.");
    }

    private void persistTree(Uri tree) throws Exception {
        if (tree == null || !DocumentsContract.isTreeUri(tree)) throw new IllegalArgumentException("Selecione uma pasta, não um arquivo.");
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    private String treeName(Uri tree, String fallback) {
        Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        try (Cursor cursor = resolver.query(root, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            return cursor != null && cursor.moveToFirst() ? cursor.getString(0) : fallback;
        } catch (Exception ignored) { return fallback; }
    }

    private synchronized void load() {
        games.clear(); if (!catalogFile.getBaseFile().isFile()) return;
        try (FileInputStream input = catalogFile.openRead()) {
            JSONArray rows = new JSONArray(new String(readAll(input, 8 * 1024 * 1024), StandardCharsets.UTF_8));
            for (int index = 0; index < rows.length(); index++) { JSONObject row = rows.optJSONObject(index); if (row != null) games.add(LocalClassic.fromJson(row)); }
        } catch (Exception ignored) { games.clear(); }
    }

    private synchronized void save() throws Exception {
        JSONArray rows = new JSONArray(); for (LocalClassic game : games) rows.put(game.toJson());
        FileOutputStream output = null;
        try { output = catalogFile.startWrite(); output.write(rows.toString().getBytes(StandardCharsets.UTF_8)); output.getFD().sync(); catalogFile.finishWrite(output); }
        catch (Exception error) { if (output != null) catalogFile.failWrite(output); throw error; }
    }

    private byte[] readAll(InputStream input, int maximum) throws Exception {
        if (input == null) throw new IllegalStateException("Arquivo indisponível.");
        ByteArrayOutputStream output = new ByteArrayOutputStream(); byte[] buffer = new byte[8192]; int read; int total = 0;
        while ((read = input.read(buffer)) >= 0) { total += read; if (total > maximum) throw new IllegalStateException("Arquivo grande demais."); output.write(buffer, 0, read); }
        return output.toByteArray();
    }

    private String sha256(String value) throws Exception {
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder(); for (byte item : bytes) result.append(String.format(Locale.ROOT, "%02x", item)); return result.toString();
    }

    private static final class Node { final String documentId, relative; Node(String documentId, String relative) { this.documentId = documentId; this.relative = relative; } }
    public static final class SessionResult { public final String gameId, source; public final long addedSeconds; SessionResult(String gameId, long addedSeconds, String source) { this.gameId = gameId; this.addedSeconds = addedSeconds; this.source = source; } }
}
