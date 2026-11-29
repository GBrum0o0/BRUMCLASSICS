package com.brumclassics.mobile.sync;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.AtomicFile;

import com.brumclassics.mobile.emulation.IntegratedEmulatorLaunch;
import com.brumclassics.mobile.emulation.NativeSaveSync;
import com.brumclassics.mobile.emulation.SaveManifestStore;
import com.brumclassics.mobile.model.Game;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class BridgeClient {
    public interface Listener {
        void onStatus(String state, String detail);
        void onSnapshot(String rawJson);
        void onEvent(String type, JSONObject payload);
        void onError(String safeMessage);
    }

    public interface PairCallback {
        void onSuccess();
        void onError(String safeMessage);
    }

    public interface NotificationCallback {
        void onSuccess(int unread);
        void onError(String safeMessage);
    }

    public interface BitmapCallback { void onBitmap(Bitmap bitmap); }

    public interface CompanionCallback {
        void onResult(String state, String message);
    }

    public interface MomentCallback {
        void onCaptured(byte[] png, JSONObject metadata);
        void onError(String safeMessage);
    }

    public interface BCardCallback {
        void onResult(JSONObject result);
        void onError(String safeMessage);
    }

    public interface ClassicsCallback {
        void onResult(JSONObject result);
        void onError(String safeMessage);
    }

    public static final class NativeSaveSyncResult {
        public final String status;
        public final String message;
        public final String pcRevisionId;
        public final String mobileRevisionId;
        public final String gameId;

        public NativeSaveSyncResult(String status, String message, String pcRevisionId, String mobileRevisionId, String gameId) {
            this.status = status;
            this.message = message;
            this.pcRevisionId = pcRevisionId;
            this.mobileRevisionId = mobileRevisionId;
            this.gameId = gameId;
        }
    }

    public interface NativeSaveSyncCallback {
        void onResult(NativeSaveSyncResult result);
        void onError(String safeMessage);
    }

    public void syncNativeSaveAsync(IntegratedEmulatorLaunch launch, String linkedGameId, String conflictChoice, NativeSaveSyncCallback callback) {
        if (!isConfigured()) { callback.onError("Conecte este celular ao launcher primeiro."); return; }
        executor.execute(() -> {
            try {
                NativeSaveSyncResult result = syncNativeSaveBlocking(launch, linkedGameId, false, conflictChoice, 12000);
                post(() -> callback.onResult(result));
            } catch (Exception error) {
                post(() -> callback.onError(safeMessage(error)));
            }
        });
    }

    public NativeSaveSyncResult syncNativeSaveBlocking(
            IntegratedEmulatorLaunch launch,
            String linkedGameId,
            boolean pullOnly,
            String conflictChoice,
            int timeoutMs) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("Conecte este celular ao launcher primeiro.");
        if (launch == null || launch.canonicalGameId == null || launch.canonicalGameId.isEmpty() || launch.saveFile == null) {
            throw new IllegalStateException("Identidade da ROM indisponível para sincronizar save.");
        }

        String encodedIdentity = URLEncoder.encode(launch.canonicalGameId, StandardCharsets.UTF_8.name());
        HttpURLConnection catalogConn = openWithTimeout(
                baseUrl() + "/v1/classics/saves/native-candidates?canonicalGameId=" + encodedIdentity,
                "GET", true, timeoutMs);
        int catalogCode = catalogConn.getResponseCode();
        String catalogRaw = readResponse(catalogConn, 1024 * 1024);
        if (catalogCode == 401) {
            clearPairing();
            throw new IllegalStateException("A autorização foi revogada no launcher.");
        }
        if (catalogCode < 200 || catalogCode >= 300) {
            throw new IllegalStateException("Não foi possível consultar os saves no PC (" + catalogCode + ").");
        }

        JSONObject catalog = catalogRaw.isEmpty() ? new JSONObject() : new JSONObject(catalogRaw);
        if (catalog.optInt("protocolVersion", 0) != 1) {
            throw new IllegalStateException("Protocolo de saves do PC incompatível.");
        }
        String activeProfileId = catalog.optString("activeProfileId", "primary");
        if (activeProfileId.isEmpty()) activeProfileId = "primary";
        if (catalog.optBoolean("pcGameRunning", false)) {
            throw new IllegalStateException("Feche este jogo no computador antes de sincronizar o save.");
        }

        boolean downloadEnabled = catalog.optBoolean("downloadEnabled", true);
        String resolvedGameId = catalog.optString("resolvedGameId", "").trim();
        String pcActiveRevisionId = catalog.optString("pcActiveRevisionId", "").trim();
        JSONArray candidates = catalog.optJSONArray("candidates");

        String effectiveGameId = linkedGameId != null ? linkedGameId.trim() : "";
        if (effectiveGameId.isEmpty()) effectiveGameId = resolvedGameId;

        JSONObject matchingCandidate = null;
        JSONObject matchingFile = null;
        if (candidates != null) {
            for (int i = 0; i < candidates.length(); i++) {
                JSONObject candidate = candidates.optJSONObject(i);
                if (candidate == null) continue;
                String cGameId = candidate.optString("gameId", "");
                if (effectiveGameId.isEmpty()) effectiveGameId = cGameId;
                JSONArray files = candidate.optJSONArray("files");
                if (files == null || files.length() != 1) continue;
                JSONObject file = files.optJSONObject(0);
                if (file == null) continue;
                String name = file.optString("name", "").toLowerCase(Locale.ROOT);
                if (!name.endsWith(".srm")) continue;
                if (matchingCandidate == null || (!effectiveGameId.isEmpty() && effectiveGameId.equals(cGameId))) {
                    matchingCandidate = candidate;
                    matchingFile = file;
                    if (effectiveGameId.isEmpty() || effectiveGameId.equals(cGameId)) break;
                }
            }
        }

        String pcRevision = !pcActiveRevisionId.isEmpty()
                ? pcActiveRevisionId
                : (matchingCandidate != null ? matchingCandidate.optString("revisionId", "").trim() : "");

        String localSha256 = "";
        String localRevision = "";
        if (launch.saveFile.isFile() && launch.saveFile.length() > 0) {
            localSha256 = NativeSaveSync.sha256Hex(launch.saveFile);
            localRevision = NativeSaveSync.revisionForBatterySave(launch.saveFile.getName(), localSha256, launch.saveFile.length());
        }

        SharedPreferences syncPrefs = context.getSharedPreferences("brum_native_save_sync", Context.MODE_PRIVATE);
        String baseKey = "rev:" + launch.canonicalGameId;
        String baseRevision = syncPrefs.getString(baseKey, "");

        NativeSaveSync.Action action;
        if ("keep_phone".equals(conflictChoice)) {
            action = NativeSaveSync.Action.UPLOAD;
        } else if ("use_pc".equals(conflictChoice)) {
            action = NativeSaveSync.Action.DOWNLOAD;
        } else {
            action = NativeSaveSync.classifySync(localRevision, pcRevision, baseRevision);
        }

        if (action == NativeSaveSync.Action.IN_SYNC) {
            String agreed = !localRevision.isEmpty() ? localRevision : pcRevision;
            if (!agreed.isEmpty()) syncPrefs.edit().putString(baseKey, agreed).apply();
            return new NativeSaveSyncResult("up-to-date", "Save já sincronizado com o PC.", pcRevision, localRevision, effectiveGameId);
        }

        if (action == NativeSaveSync.Action.DOWNLOAD) {
            if (!downloadEnabled || matchingCandidate == null || matchingFile == null) {
                if (localRevision.isEmpty()) {
                    return new NativeSaveSyncResult("up-to-date", "Nenhum save nativo encontrado ainda.", pcRevision, "", effectiveGameId);
                }
                throw new IllegalStateException("O PC ainda não possui um backup de bateria compatível para esta ROM.");
            }
            String candidateRev = matchingCandidate.optString("revisionId", "").trim();
            if (!candidateRev.isEmpty() && candidateRev.equals(localRevision)) {
                syncPrefs.edit().putString(baseKey, candidateRev).apply();
                return new NativeSaveSyncResult("up-to-date", "Save já sincronizado com o PC.", pcRevision, localRevision, effectiveGameId);
            }
            String versionId = matchingCandidate.optString("versionId", "");
            int fileIndex = matchingFile.optInt("fileIndex", 0);
            String expectedSha = matchingFile.optString("sha256", "");
            long expectedSize = matchingFile.optLong("size", 0);

            String downloadUrl = baseUrl() + "/v1/classics/saves/native/"
                    + URLEncoder.encode(versionId, StandardCharsets.UTF_8.name()) + "/" + fileIndex
                    + "?canonicalGameId=" + encodedIdentity;
            HttpURLConnection dlConn = openWithTimeout(downloadUrl, "GET", true, timeoutMs);
            dlConn.setRequestProperty("Accept", "application/octet-stream");
            dlConn.setRequestProperty("X-BRUMCLASSICS-Profile-ID", activeProfileId);
            int dlCode = dlConn.getResponseCode();
            if (dlCode == 401) {
                clearPairing();
                throw new IllegalStateException("A autorização foi revogada no launcher.");
            }
            if (dlCode != 200) {
                throw new IllegalStateException("O launcher não disponibilizou o backup de save (" + dlCode + ").");
            }
            String headerHash = dlConn.getHeaderField("X-BRUMCLASSICS-SHA256");
            if (headerHash != null && !headerHash.isEmpty() && !headerHash.equalsIgnoreCase(expectedSha)) {
                throw new IllegalStateException("O cabeçalho SHA-256 do save recebido diverge.");
            }
            File parentDir = launch.saveFile.getParentFile();
            if (parentDir != null && !parentDir.isDirectory() && !parentDir.mkdirs()) {
                throw new IllegalStateException("Não foi possível preparar a pasta local de saves.");
            }
            File tempDownload = new File(parentDir, launch.saveFile.getName() + ".dl." + UUID.randomUUID() + ".tmp");
            try {
                try (InputStream input = dlConn.getInputStream(); FileOutputStream out = new FileOutputStream(tempDownload)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    long total = 0;
                    while ((read = input.read(buffer)) >= 0) {
                        if (read == 0) continue;
                        total += read;
                        if (total > 64L * 1024L * 1024L) throw new IllegalStateException("Save excede o limite de segurança.");
                        out.write(buffer, 0, read);
                    }
                    out.getFD().sync();
                }
                if (expectedSize > 0 && tempDownload.length() != expectedSize) {
                    throw new IllegalStateException("Tamanho do save recebido diverge.");
                }
                NativeSaveSync.installBatterySaveAtomically(tempDownload, expectedSha, launch.saveFile);
                SaveManifestStore.update(context, launch);
                if (!candidateRev.isEmpty()) syncPrefs.edit().putString(baseKey, candidateRev).apply();
                return new NativeSaveSyncResult("synced", "Save do PC aplicado automaticamente no celular.", pcRevision, candidateRev, effectiveGameId);
            } finally {
                if (tempDownload.exists()) tempDownload.delete();
            }
        }

        if (action == NativeSaveSync.Action.UPLOAD) {
            if (pullOnly) {
                return new NativeSaveSyncResult("up-to-date", "Save local pronto para enviar ao sair.", pcRevision, localRevision, effectiveGameId);
            }
            if (localRevision.isEmpty() || !launch.saveFile.isFile()) {
                return new NativeSaveSyncResult("up-to-date", "Nenhum save local encontrado neste celular.", pcRevision, "", effectiveGameId);
            }
            String verifiedHash = NativeSaveSync.sha256Hex(launch.saveFile);
            if (!verifiedHash.equals(localSha256)) {
                throw new IllegalStateException("O save local foi alterado antes do envio.");
            }
            long fileSize = launch.saveFile.length();
            String requestId = UUID.randomUUID().toString().toLowerCase(Locale.ROOT);
            StringBuilder query = new StringBuilder("canonicalGameId=").append(encodedIdentity);
            if (!effectiveGameId.isEmpty()) {
                query.append("&gameId=").append(URLEncoder.encode(effectiveGameId, StandardCharsets.UTF_8.name()));
            }
            if (!baseRevision.isEmpty()) {
                query.append("&baseRevision=").append(URLEncoder.encode(baseRevision, StandardCharsets.UTF_8.name()));
            }
            if ("keep_phone".equals(conflictChoice)) {
                query.append("&forceApply=1");
            }
            String uploadUrl = baseUrl() + "/v1/classics/saves/direct-sync/" + requestId + "?" + query;
            HttpURLConnection upConn = openWithTimeout(uploadUrl, "PUT", true, timeoutMs);
            upConn.setDoOutput(true);
            upConn.setFixedLengthStreamingMode(fileSize);
            upConn.setRequestProperty("Content-Type", "application/octet-stream");
            upConn.setRequestProperty("X-BRUMCLASSICS-SHA256", verifiedHash);
            upConn.setRequestProperty("X-BRUMCLASSICS-Profile-ID", activeProfileId);
            try (FileInputStream input = new FileInputStream(launch.saveFile); OutputStream output = upConn.getOutputStream()) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (read > 0) output.write(buffer, 0, read);
                }
            }
            int upCode = upConn.getResponseCode();
            String upRaw = readResponse(upConn, 512 * 1024);
            JSONObject upJson = upRaw.isEmpty() ? new JSONObject() : safeJson(upRaw);

            if (upCode == 401) {
                clearPairing();
                throw new IllegalStateException("A autorização foi revogada no launcher.");
            }
            if (upCode == 404) {
                if ("NATIVE_SAVE_GAME_NOT_FOUND".equals(upJson.optString("error"))) {
                    throw new IllegalStateException(upJson.optString("message", "Este jogo não foi encontrado na biblioteca do PC."));
                }
                if (!effectiveGameId.isEmpty()) {
                    return uploadNativeInboxFallback(launch, encodedIdentity, effectiveGameId, activeProfileId, verifiedHash, localRevision, timeoutMs);
                }
                throw new IllegalStateException("Atualize o Launcher PC para sincronização direta de saves.");
            }
            if (upCode == 409) {
                if ("conflict".equals(upJson.optString("status"))) {
                    return new NativeSaveSyncResult(
                            "conflict",
                            "Conflito de save: tanto o celular quanto o PC têm progresso diferente.",
                            upJson.optString("pcRevisionId", pcRevision),
                            upJson.optString("mobileRevisionId", localRevision),
                            upJson.optString("gameId", effectiveGameId));
                }
                throw new IllegalStateException(upJson.optString("message", "Conflito ou estado incompatível no PC."));
            }
            if (upCode == 423) {
                throw new IllegalStateException(upJson.optString("message", "O jogo está aberto no computador."));
            }
            if (upCode < 200 || upCode >= 300) {
                throw new IllegalStateException(upJson.optString("message", "O PC recusou a sincronização direta (" + upCode + ")."));
            }

            String status = upJson.optString("status", "");
            if ("applied".equals(status)) {
                String syncedRev = upJson.optString("revisionId", localRevision);
                if (!syncedRev.isEmpty()) syncPrefs.edit().putString(baseKey, syncedRev).apply();
                return new NativeSaveSyncResult("synced", "Save do celular aplicado diretamente no PC.", syncedRev, localRevision, upJson.optString("gameId", effectiveGameId));
            }
            if ("in-sync".equals(status)) {
                String syncedRev = upJson.optString("revisionId", localRevision);
                if (!syncedRev.isEmpty()) syncPrefs.edit().putString(baseKey, syncedRev).apply();
                return new NativeSaveSyncResult("up-to-date", "Save já sincronizado com o PC.", syncedRev, localRevision, upJson.optString("gameId", effectiveGameId));
            }
            if ("conflict".equals(status)) {
                return new NativeSaveSyncResult(
                        "conflict",
                        "Conflito de save: tanto o celular quanto o PC têm progresso diferente.",
                        upJson.optString("pcRevisionId", pcRevision),
                        upJson.optString("mobileRevisionId", localRevision),
                        upJson.optString("gameId", effectiveGameId));
            }
            return new NativeSaveSyncResult(
                    "quarantined",
                    upJson.optString("message", "Save enviado para a caixa de entrada no Cofre de Saves do PC."),
                    pcRevision, localRevision, effectiveGameId);
        }

        return new NativeSaveSyncResult(
                "conflict",
                "Conflito de save: tanto o celular quanto o PC têm progresso diferente.",
                pcRevision, localRevision, effectiveGameId);
    }

    private NativeSaveSyncResult uploadNativeInboxFallback(
            IntegratedEmulatorLaunch launch,
            String encodedIdentity,
            String gameId,
            String profileId,
            String sha256,
            String localRevision,
            int timeoutMs) throws Exception {
        String requestId = UUID.randomUUID().toString().toLowerCase(Locale.ROOT);
        String url = baseUrl() + "/v1/classics/saves/native-inbox/" + requestId
                + "?canonicalGameId=" + encodedIdentity
                + "&gameId=" + URLEncoder.encode(gameId, StandardCharsets.UTF_8.name());
        HttpURLConnection conn = openWithTimeout(url, "PUT", true, timeoutMs);
        conn.setDoOutput(true);
        conn.setFixedLengthStreamingMode(launch.saveFile.length());
        conn.setRequestProperty("Content-Type", "application/octet-stream");
        conn.setRequestProperty("X-BRUMCLASSICS-SHA256", sha256);
        conn.setRequestProperty("X-BRUMCLASSICS-Profile-ID", profileId);
        try (FileInputStream input = new FileInputStream(launch.saveFile); OutputStream output = conn.getOutputStream()) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) output.write(buffer, 0, read);
            }
        }
        int code = conn.getResponseCode();
        if (code == 401) {
            clearPairing();
            throw new IllegalStateException("A autorização foi revogada no launcher.");
        }
        if (code != 201) {
            throw new IllegalStateException("O PC não confirmou o recebimento do save na caixa de entrada (" + code + ").");
        }
        return new NativeSaveSyncResult("quarantined", "Save enviado para a caixa de entrada no Cofre de Saves do PC.", "", localRevision, gameId);
    }

    private HttpURLConnection openWithTimeout(String url, String method, boolean authenticated, int timeoutMs) throws Exception {
        HttpURLConnection conn = open(url, method, authenticated);
        if (timeoutMs > 0) {
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
        }
        return conn;
    }

    private JSONObject safeJson(String raw) {
        try { return new JSONObject(raw); } catch (Exception ignored) { return new JSONObject(); }
    }

    public String pairedHost() { return preferredHost(); }

    public String serverFingerprint() { return preferences.getString("tls_pin", ""); }
    public long lastSuccessfulSyncAt() { return preferences.getLong("last_successful_sync", 0L); }
    public int pendingChanges() { return pendingCompanionNotes() + pendingLibraryChanges(); }
    public boolean offlineCovers() { return preferences.getBoolean("offline_covers", true); }
    public boolean offlineActivity() { return preferences.getBoolean("offline_activity", true); }
    public boolean offlineNotifications() { return preferences.getBoolean("offline_notifications", true); }
    public void setOfflinePreference(String key, boolean value) {
        preferences.edit().putBoolean(key, value).apply();
        if ("offline_covers".equals(key) && !value) {
            artworkSyncGeneration.incrementAndGet(); memoryArtwork.evictAll();
            executor.execute(() -> { File[] files = artworkDirectory.listFiles(); if (files != null) for (File file : files) if (file.getName().endsWith(".img")) file.delete(); });
        }
    }

    public void syncClassicAchievements(String gameId, int raGameId, String username, ClassicsCallback callback) {
        if (!isConfigured()) { callback.onError("Conecte este celular ao launcher primeiro."); return; }
        JSONObject body = new JSONObject();
        try { body.put("gameId", gameId); body.put("raGameId", raGameId); body.put("username", username); }
        catch (Exception error) { callback.onError("Dados de conquistas inválidos."); return; }
        postClassic("/v1/classics/achievements/sync", body, callback);
    }

    public void setManualAchievement(Game game, Game.Achievement achievement, boolean unlocked, ClassicsCallback callback) {
        if (!isConfigured()) { callback.onError("Conecte este celular ao launcher para sincronizar o registro manual."); return; }
        if (game == null || game.id.isEmpty() || !game.manualAchievementAllowed) { callback.onError("A edição manual não está disponível para esta fonte."); return; }
        if (achievement == null || achievement.id.isEmpty()) { callback.onError("Conquista inválida."); return; }
        JSONObject body = new JSONObject();
        try {
            body.put("gameId", game.id);
            body.put("achievementId", achievement.id);
            body.put("unlocked", unlocked);
            body.put("updatedAt", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ROOT).format(new java.util.Date()));
        } catch (Exception error) { callback.onError("Dados da conquista inválidos."); return; }
        postClassic("/v1/achievements/manual", body, callback);
    }

    public void syncClassicTime(String gameId, String streamId, String filename, String title, long totalSeconds, long playedAt, ClassicsCallback callback) {
        if (!isConfigured()) { callback.onError("Conecte este celular ao launcher primeiro."); return; }
        JSONObject body = new JSONObject();
        try {
            body.put("gameId", gameId); body.put("streamId", streamId); body.put("filename", filename);
            body.put("title", title); body.put("totalSeconds", totalSeconds);
            if (playedAt > 0) body.put("playedAt", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ROOT).format(new java.util.Date(playedAt)));
        } catch (Exception error) { callback.onError("Dados de horas inválidos."); return; }
        postClassic("/v1/classics/playtime", body, callback);
    }

    private void postClassic(String path, JSONObject body, ClassicsCallback callback) {
        executor.execute(() -> {
            try {
                HttpURLConnection connection = open(baseUrl() + path, "POST", true); connection.setDoOutput(true);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8); connection.setFixedLengthStreamingMode(bytes.length);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
                String raw = readResponse(connection, 256 * 1024); JSONObject root = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
                if (connection.getResponseCode() == 401) { clearPairing(); throw new IllegalStateException("A autorização foi revogada no launcher."); }
                if (connection.getResponseCode() != 200 || root.optBoolean("ok", true) == false) throw new IllegalStateException(root.optString("message", "O launcher recusou a sincronização."));
                JSONObject result = root.optJSONObject("result"); post(() -> callback.onResult(result == null ? root : result));
            } catch (Exception error) { post(() -> callback.onError(safeMessage(error))); }
        });
    }

    public void launchBCard(Game game, String mode, BCardCallback callback) {
        if (!isConfigured()) { callback.onError("Conecte este celular ao launcher primeiro."); return; }
        if (game == null || game.id.isEmpty() || !game.installed) { callback.onError("Este jogo não está confirmado como instalado."); return; }
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("gameId", game.id);
                payload.put("mode", "continue-auto".equals(mode) || "continue-manual".equals(mode) ? mode : "new");
                JSONObject body = new JSONObject();
                body.put("command", "bcard_launch");
                body.put("requestId", UUID.randomUUID().toString());
                body.put("issuedAt", System.currentTimeMillis());
                body.put("payload", payload);
                HttpURLConnection connection = open(baseUrl() + "/v1/remote", "POST", true, 45000);
                connection.setDoOutput(true);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
                String response = readResponse(connection, 256 * 1024);
                JSONObject root = response.isEmpty() ? new JSONObject() : new JSONObject(response);
                if (connection.getResponseCode() != 200 || !root.optBoolean("ok", false)) {
                    throw new IllegalStateException(root.optString("message", "O launcher recusou o B-CARD."));
                }
                JSONObject result = root.optJSONObject("result");
                if (result == null || !result.optBoolean("ok", false)) {
                    throw new IllegalStateException(result == null ? "O launcher não confirmou a abertura." : result.optString("message", "Não foi possível iniciar o jogo."));
                }
                post(() -> callback.onResult(result));
            } catch (Exception error) { post(() -> callback.onError(safeMessage(error))); }
        });
    }

    public void fetchActiveRemoteGamepad(BCardCallback callback) {
        if (!isConfigured()) {
            if (callback != null) callback.onError("Conecte este celular ao launcher primeiro.");
            return;
        }
        executor.execute(() -> {
            try {
                HttpURLConnection connection = open(baseUrl() + "/v1/remote-gamepad/active", "GET", true);
                String response = readResponse(connection, 128 * 1024);
                if (connection.getResponseCode() == 401) {
                    clearPairing();
                    throw new IllegalStateException("A autorização foi revogada no launcher.");
                }
                if (connection.getResponseCode() != 200) {
                    throw new IllegalStateException("O launcher respondeu com erro " + connection.getResponseCode() + ".");
                }
                JSONObject root = response.isEmpty() ? new JSONObject() : new JSONObject(response);
                post(() -> { if (callback != null) callback.onResult(root); });
            } catch (Exception error) {
                post(() -> { if (callback != null) callback.onError(safeMessage(error)); });
            }
        });
    }

    public void launchGamepad(Game game, String filename, String title, String mode, int players, String hybridMode, BCardCallback callback) {
        if (!isConfigured()) { callback.onError("Conecte este celular ao launcher primeiro."); return; }
        String gameId = game != null && game.id != null ? game.id : "";
        if (gameId.isEmpty() && (filename == null || filename.isEmpty()) && (title == null || title.isEmpty())) {
            callback.onError("Jogo indisponível no computador.");
            return;
        }
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                if (!gameId.isEmpty()) payload.put("gameId", gameId);
                if (filename != null && !filename.isEmpty()) payload.put("filename", filename);
                if (title != null && !title.isEmpty()) payload.put("title", title);
                payload.put("mode", "continue-auto".equals(mode) || "continue-manual".equals(mode) ? mode : "new");
                payload.put("players", Math.max(1, Math.min(4, players)));
                if (hybridMode != null && !hybridMode.isEmpty()) payload.put("hybridMode", hybridMode);
                JSONObject body = new JSONObject();
                body.put("command", "gamepad_launch");
                body.put("requestId", UUID.randomUUID().toString());
                body.put("issuedAt", System.currentTimeMillis());
                body.put("payload", payload);
                HttpURLConnection connection = open(baseUrl() + "/v1/remote", "POST", true, 45000);
                connection.setDoOutput(true);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
                String response = readResponse(connection, 256 * 1024);
                JSONObject root = response.isEmpty() ? new JSONObject() : new JSONObject(response);
                if (connection.getResponseCode() != 200 || !root.optBoolean("ok", false)) {
                    throw new IllegalStateException(root.optString("message", "O launcher recusou o modo Gamepad."));
                }
                JSONObject result = root.optJSONObject("result");
                if (result == null || !result.optBoolean("ok", false)) {
                    throw new IllegalStateException(result == null ? "O launcher não confirmou a abertura." : result.optString("message", "Não foi possível abrir o jogo no computador."));
                }
                post(() -> callback.onResult(result));
            } catch (Exception error) { post(() -> callback.onError(safeMessage(error))); }
        });
    }

    public void launchStream(Game game, String mode, BCardCallback callback) {
        if (!isConfigured()) { callback.onError("Conecte este celular ao launcher primeiro."); return; }
        if (game == null || game.id.isEmpty() || !game.installed) { callback.onError("Este jogo não está confirmado como instalado."); return; }
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("gameId", game.id);
                payload.put("mode", "continue-auto".equals(mode) || "continue-manual".equals(mode) ? mode : "new");
                JSONObject body = new JSONObject();
                body.put("command", "stream_game");
                body.put("requestId", UUID.randomUUID().toString());
                body.put("issuedAt", System.currentTimeMillis());
                body.put("payload", payload);
                HttpURLConnection connection = open(baseUrl() + "/v1/remote", "POST", true, 45000);
                connection.setDoOutput(true);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
                String response = readResponse(connection, 256 * 1024);
                JSONObject root = response.isEmpty() ? new JSONObject() : new JSONObject(response);
                if (connection.getResponseCode() != 200 || !root.optBoolean("ok", false)) {
                    throw new IllegalStateException(root.optString("message", "O launcher recusou a transmissão."));
                }
                JSONObject result = root.optJSONObject("result");
                if (result == null || !result.optBoolean("ok", false) || result.optJSONObject("session") == null) {
                    throw new IllegalStateException(result == null ? "O launcher não preparou a transmissão." : result.optString("message", "Não foi possível iniciar o streaming."));
                }
                post(() -> callback.onResult(result));
            } catch (Exception error) { post(() -> callback.onError(safeMessage(error))); }
        });
    }

    public void sendRemote(String command, JSONObject payload, PairCallback callback) {
        if (!isConfigured()) { callback.onError("Conecte este celular ao launcher primeiro."); return; }
        executor.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("command", command);
                body.put("payload", payload == null ? new JSONObject() : payload);
                HttpURLConnection connection = open(baseUrl() + "/v1/remote", "POST", true, 45000);
                connection.setDoOutput(true);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
                String response = readResponse(connection, 256 * 1024);
                if (connection.getResponseCode() != 200) throw new IllegalStateException("Comando remoto recusado pelo launcher.");
                if (!new JSONObject(response).optBoolean("ok", false)) throw new IllegalStateException("O launcher não confirmou o comando.");
                post(callback::onSuccess);
            } catch (Exception error) { post(() -> callback.onError(safeMessage(error))); }
        });
    }

    private final Context context;
    private final SharedPreferences preferences;
    private final ExecutorService executor = Executors.newFixedThreadPool(5);
    private final ExecutorService companionExecutor = Executors.newSingleThreadExecutor();
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<BitmapCallback>> pendingArtwork = new ConcurrentHashMap<>();
    private final LruCache<String, Bitmap> memoryArtwork = new LruCache<String, Bitmap>(16 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return Math.max(1, bitmap.getByteCount() / 1024); }
    };
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean realtimeActive = new AtomicBoolean(false);
    private final AtomicBoolean snapshotFetchActive = new AtomicBoolean(false);
    private final AtomicBoolean snapshotFetchPending = new AtomicBoolean(false);
    private final AtomicInteger artworkSyncGeneration = new AtomicInteger(0);
    private final File snapshotFile;
    private final File artworkDirectory;
    private final File companionOutboxFile;
    private final File libraryStateOutboxFile;
    private volatile Listener listener;
    private volatile HttpURLConnection eventConnection;

    public BridgeClient(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        preferences = context.getSharedPreferences("brum_bridge", Context.MODE_PRIVATE);
        snapshotFile = new File(context.getFilesDir(), "launcher-library-cache.json");
        artworkDirectory = new File(context.getFilesDir(), "launcher-artwork");
        companionOutboxFile = new File(context.getFilesDir(), "companion-note-outbox.json");
        libraryStateOutboxFile = new File(context.getFilesDir(), "companion-library-outbox.json");
        if (!artworkDirectory.exists()) artworkDirectory.mkdirs();
        executor.execute(() -> migrateLegacyArtworkCache(new File(context.getCacheDir(), "launcher-artwork")));
    }

    public boolean isConfigured() {
        return !preferences.getString("host", "").isEmpty()
            && !preferences.getString("token", "").isEmpty()
            && !preferences.getString("tls_pin", "").isEmpty();
    }

    public PspSaveSyncClient pspSaves() throws java.io.IOException { return new PspSaveSyncClient(context, preferences, baseUrl()); }

    public String endpointLabel() {
        String host = preferences.getString("host", "");
        return host.isEmpty() ? "Nenhum launcher conectado" : host + ":" + preferences.getInt("port", 46991);
    }

    public String cachedSnapshot() {
        if (!snapshotFile.isFile()) return "";
        try (FileInputStream input = new FileInputStream(snapshotFile)) {
            return new String(readAll(input, 24 * 1024 * 1024), StandardCharsets.UTF_8);
        } catch (Exception ignored) { return ""; }
    }

    public JSONObject companionNotes(Game game) {
        JSONObject fallback = noteObject(game);
        if (game == null) return fallback;
        try {
            JSONObject entry = readCompanionOutbox().optJSONObject(game.id);
            JSONObject pending = entry == null ? null : entry.optJSONObject("notes");
            if (pending == null) return fallback;
            JSONObject result = new JSONObject(pending.toString());
            result.put("revision", entry.optInt("revision", game.notesRevision));
            result.put("pending", true);
            result.put("conflict", entry.optBoolean("conflict", false));
            return result;
        } catch (Exception ignored) { return fallback; }
    }

    public boolean hasCompanionNotes(Game game) {
        JSONObject notes = companionNotes(game);
        return !notes.optString("whereStopped", "").trim().isEmpty()
            || !notes.optString("objectives", "").trim().isEmpty()
            || !notes.optString("tips", "").trim().isEmpty()
            || !notes.optString("commands", "").trim().isEmpty();
    }

    public void saveCompanionNotes(Game game, JSONObject notes, boolean force, CompanionCallback callback) {
        if (game == null || game.id.isEmpty()) { callback.onResult("error", "Jogo inválido."); return; }
        companionExecutor.execute(() -> {
            try {
                JSONObject outbox = readCompanionOutbox();
                JSONObject previous = outbox.optJSONObject(game.id);
                JSONObject entry = new JSONObject();
                entry.put("gameId", game.id);
                entry.put("revision", previous == null ? game.notesRevision : previous.optInt("revision", game.notesRevision));
                entry.put("base", previous == null ? noteObject(game) : previous.optJSONObject("base"));
                entry.put("notes", sanitizeNoteObject(notes));
                entry.put("force", force);
                entry.put("conflict", false);
                entry.put("queuedAt", System.currentTimeMillis());
                outbox.put(game.id, entry);
                writeCompanionOutbox(outbox);
                if (!isConfigured()) { post(() -> callback.onResult("queued", "Salvo no celular; será sincronizado ao reencontrar o launcher.")); return; }
                CompanionResult result = sendCompanionEntry(entry);
                if ("saved".equals(result.state)) {
                    removeCompanionEntry(game.id);
                    fetchSnapshot();
                } else if ("conflict".equals(result.state)) markCompanionConflict(game.id, result.latest);
                post(() -> callback.onResult(result.state, result.message));
            } catch (Exception error) {
                post(() -> callback.onResult("queued", "Rascunho preservado no celular. " + safeMessage(error)));
            }
        });
    }

    public void discardCompanionDraft(String gameId) {
        companionExecutor.execute(() -> {
            try { removeCompanionEntry(gameId); fetchSnapshot(); } catch (Exception ignored) {}
        });
    }

    public int pendingCompanionNotes() {
        try { return readCompanionOutbox().length(); } catch (Exception ignored) { return 0; }
    }

    public String companionConflictSummary(String gameId) {
        try {
            JSONObject entry = readCompanionOutbox().optJSONObject(gameId);
            if (entry == null) return "Seu rascunho está preservado no celular.";
            return "CELULAR\n" + noteSummary(entry.optJSONObject("notes")) + "\n\nCOMPUTADOR\n" + noteSummary(entry.optJSONObject("latest"));
        } catch (Exception ignored) { return "Seu rascunho está preservado no celular."; }
    }

    private String noteSummary(JSONObject value) {
        if (value == null) return "Sem texto";
        StringBuilder result = new StringBuilder();
        for (String field : new String[]{"whereStopped", "objectives", "tips", "commands"}) {
            String text = value.optString(field, "").trim();
            if (!text.isEmpty()) { if (result.length() > 0) result.append("\n"); result.append(text); }
        }
        return result.length() == 0 ? "Sem texto" : result.length() > 500 ? result.substring(0, 500) + "…" : result.toString();
    }

    public boolean wantToPlay(Game game) {
        if (game == null) return false;
        try {
            JSONObject pending = readLibraryStateOutbox().optJSONObject(game.id);
            return pending == null ? game.wantToPlay : pending.optBoolean("wantToPlay", game.wantToPlay);
        } catch (Exception ignored) { return game.wantToPlay; }
    }

    public boolean favorite(Game game) {
        if (game == null) return false;
        try {
            JSONObject pending = readLibraryStateOutbox().optJSONObject(game.id);
            return pending == null ? game.favorite : pending.optBoolean("favorite", game.favorite);
        } catch (Exception ignored) { return game.favorite; }
    }

    public int pendingLibraryChanges() {
        try { return readLibraryStateOutbox().length(); } catch (Exception ignored) { return 0; }
    }

    public void discardLibraryState(String gameId) {
        companionExecutor.execute(() -> {
            try { JSONObject outbox = readLibraryStateOutbox(); outbox.remove(String.valueOf(gameId)); writeLibraryStateOutbox(outbox); fetchSnapshot(); }
            catch (Exception ignored) { }
        });
    }

    public void saveWantToPlay(Game game, boolean value, boolean force, CompanionCallback callback) {
        saveLibraryPreference(game, value, favorite(game), force, callback);
    }

    public void saveFavorite(Game game, boolean value, boolean force, CompanionCallback callback) {
        saveLibraryPreference(game, wantToPlay(game), value, force, callback);
    }

    private void saveLibraryPreference(Game game, boolean wantToPlay, boolean favorite, boolean force, CompanionCallback callback) {
        if (game == null || game.id.isEmpty()) { callback.onResult("error", "Jogo inválido."); return; }
        companionExecutor.execute(() -> {
            try {
                JSONObject outbox = readLibraryStateOutbox(); JSONObject previous = outbox.optJSONObject(game.id);
                JSONObject entry = new JSONObject(); entry.put("gameId", game.id); entry.put("wantToPlay", wantToPlay); entry.put("favorite", favorite);
                entry.put("revision", previous == null ? game.libraryStateRevision : previous.optInt("revision", game.libraryStateRevision));
                entry.put("force", force); entry.put("conflict", false); entry.put("queuedAt", System.currentTimeMillis());
                outbox.put(game.id, entry); writeLibraryStateOutbox(outbox);
                if (!isConfigured()) { post(() -> callback.onResult("queued", "Alteração salva no celular; será sincronizada na rede local.")); return; }
                CompanionResult result = sendLibraryStateEntry(entry);
                if ("saved".equals(result.state)) { outbox.remove(game.id); writeLibraryStateOutbox(outbox); fetchSnapshot(); }
                else if ("conflict".equals(result.state)) { entry.put("conflict", true); entry.put("latest", result.latest); writeLibraryStateOutbox(outbox); }
                post(() -> callback.onResult(result.state, result.message));
            } catch (Exception error) { post(() -> callback.onResult("queued", "Preferência preservada no celular. " + safeMessage(error))); }
        });
    }

    public void captureMoment(Game game, MomentCallback callback) {
        if (!isConfigured()) { callback.onError("A captura exige conexão local com o launcher."); return; }
        executor.execute(() -> {
            try {
                JSONObject request = new JSONObject(); request.put("gameId", game == null ? "" : game.id);
                HttpURLConnection create = open(baseUrl() + "/v1/companion/capture", "POST", true);
                create.setDoOutput(true); byte[] payload = request.toString().getBytes(StandardCharsets.UTF_8);
                create.setFixedLengthStreamingMode(payload.length); create.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream output = create.getOutputStream()) { output.write(payload); }
                String raw = readResponse(create, 128 * 1024); JSONObject metadata = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
                if (create.getResponseCode() != 201) throw new IllegalStateException(metadata.optString("message", "O launcher não conseguiu capturar a tela."));
                String imagePath = metadata.optString("imagePath", "");
                if (!imagePath.startsWith("/v1/moments/")) throw new IllegalStateException("Resposta de captura inválida.");
                HttpURLConnection image = open(baseUrl() + imagePath, "GET", true);
                if (image.getResponseCode() != 200 || !"image/png".equalsIgnoreCase(image.getContentType())) throw new IllegalStateException("Imagem da captura indisponível.");
                byte[] png = readAll(image.getInputStream(), 40 * 1024 * 1024);
                post(() -> callback.onCaptured(png, metadata));
            } catch (Exception error) { post(() -> callback.onError(safeMessage(error))); }
        });
    }

    public void pair(String inputHost, int port, String code, String fingerprint, PairCallback callback) {
        pair(inputHost, java.util.Collections.emptyList(), port, code, fingerprint, callback);
    }

    public void pair(String inputHost, List<String> alternateHosts, int port, String code, String fingerprint, PairCallback callback) {
        executor.execute(() -> {
            try {
                String host = normalizeHost(inputHost);
                String pin = PinnedTls.normalize(fingerprint);
                if (pin.isEmpty()) throw new IllegalArgumentException("Leia novamente o QR Code seguro exibido no launcher.");
                if (!code.matches("\\d{6}")) throw new IllegalArgumentException("Digite o código de seis números exibido no launcher.");
                JSONObject body = new JSONObject();
                body.put("code", code);
                body.put("deviceName", Build.MANUFACTURER + " " + Build.MODEL);
                HttpURLConnection connection = PinnedTls.open("https://" + host + ":" + port + "/v1/pair", pin);
                configure(connection, "POST", false);
                connection.setDoOutput(true);
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(payload.length);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream output = connection.getOutputStream()) { output.write(payload); }
                String response = readResponse(connection, 128 * 1024);
                if (connection.getResponseCode() != 201) throw new IllegalStateException(pairingError(response, connection.getResponseCode()));
                JSONObject result = new JSONObject(response);
                if (result.optInt("protocolVersion", 0) < 10) throw new IllegalStateException("Atualize o launcher para usar conquistas manuais.");
                String token = result.optString("token", "");
                if (token.length() < 32) throw new IllegalStateException("O launcher retornou uma autorização inválida.");
                ArrayList<String> safeAlternates = new ArrayList<>();
                for (String value : alternateHosts == null ? java.util.Collections.<String>emptyList() : alternateHosts) {
                    String normalized = normalizeHost(value);
                    if (!normalized.equals(host) && !safeAlternates.contains(normalized)) safeAlternates.add(normalized);
                }
                preferences.edit().putString("host", host).putString("alternate_hosts", android.text.TextUtils.join(",", safeAlternates)).putInt("port", port).putString("token", token).putString("tls_pin", pin).apply();
                post(callback::onSuccess);
                fetchSnapshot();
                startRealtime();
            } catch (Exception error) {
                post(() -> callback.onError(safeMessage(error)));
            }
        });
    }

    public void fetchSnapshot() {
        if (!isConfigured()) return;
        if (!snapshotFetchActive.compareAndSet(false, true)) {
            snapshotFetchPending.set(true);
            return;
        }
        executor.execute(() -> {
            try {
                postStatus("syncing", "Sincronizando biblioteca...");
                HttpURLConnection connection = open(baseUrl() + "/v1/snapshot", "GET", true);
                String raw = readResponse(connection, 24 * 1024 * 1024);
                if (connection.getResponseCode() == 401) { clearPairing(); throw new IllegalStateException("A autorização foi revogada no launcher."); }
                if (connection.getResponseCode() != 200) throw new IllegalStateException("O launcher respondeu com erro " + connection.getResponseCode() + ".");
                new JSONObject(raw).getJSONArray("games");
                writeSnapshotAtomically(raw);
                preferences.edit().putLong("last_successful_sync", System.currentTimeMillis()).apply();
                post(() -> { if (listener != null) listener.onSnapshot(raw); });
                postStatus("connected", endpointLabel());
                flushCompanionNotes();
                flushLibraryState();
            } catch (Exception error) {
                postError(safeMessage(error));
                postStatus("offline", "Cache local disponível");
            } finally {
                snapshotFetchActive.set(false);
                if (snapshotFetchPending.getAndSet(false) && isConfigured()) fetchSnapshot();
            }
        });
    }

    public void markNotificationRead(String id, boolean all, NotificationCallback callback) {
        if (!isConfigured()) { callback.onError("Conecte este celular ao launcher primeiro."); return; }
        String safeId = id == null ? "" : id.trim();
        if (!all && (safeId.isEmpty() || safeId.length() > 100)) { callback.onError("Notificação inválida."); return; }
        executor.execute(() -> {
            try {
                String path = all ? "/v1/notifications/read-all" : "/v1/notifications/read";
                JSONObject body = new JSONObject();
                if (!all) body.put("id", safeId);
                HttpURLConnection connection = open(baseUrl() + path, "POST", true);
                connection.setDoOutput(true);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
                String raw = readResponse(connection, 128 * 1024);
                JSONObject result = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
                if (connection.getResponseCode() == 401) { clearPairing(); throw new IllegalStateException("A autorização foi revogada no launcher."); }
                if (connection.getResponseCode() != 200 || !result.optBoolean("ok", false)) throw new IllegalStateException(result.optString("message", "O launcher recusou a alteração."));
                int unread = Math.max(0, result.optInt("unread", 0));
                post(() -> callback.onSuccess(unread));
                fetchSnapshot();
            } catch (Exception error) { post(() -> callback.onError(safeMessage(error))); }
        });
    }

    private void flushCompanionNotes() {
        if (!isConfigured()) return;
        companionExecutor.execute(() -> {
            try {
                JSONObject outbox = readCompanionOutbox();
                java.util.Iterator<String> keys = outbox.keys();
                java.util.List<String> gameIds = new java.util.ArrayList<>();
                while (keys.hasNext()) gameIds.add(keys.next());
                boolean changed = false;
                for (String gameId : gameIds) {
                    JSONObject entry = outbox.optJSONObject(gameId);
                    if (entry == null || entry.optBoolean("conflict", false)) continue;
                    CompanionResult result = sendCompanionEntry(entry);
                    if ("saved".equals(result.state)) { outbox.remove(gameId); changed = true; }
                    else if ("conflict".equals(result.state)) { entry.put("conflict", true); entry.put("latest", result.latest); changed = true; }
                }
                if (changed) { writeCompanionOutbox(outbox); fetchSnapshot(); }
            } catch (Exception ignored) {}
        });
    }

    private void flushLibraryState() {
        if (!isConfigured()) return;
        companionExecutor.execute(() -> {
            try {
                JSONObject outbox = readLibraryStateOutbox(); java.util.Iterator<String> keys = outbox.keys();
                java.util.List<String> gameIds = new java.util.ArrayList<>(); while (keys.hasNext()) gameIds.add(keys.next());
                boolean changed = false;
                for (String gameId : gameIds) {
                    JSONObject entry = outbox.optJSONObject(gameId);
                    if (entry == null || entry.optBoolean("conflict", false)) continue;
                    CompanionResult result = sendLibraryStateEntry(entry);
                    if ("saved".equals(result.state)) { outbox.remove(gameId); changed = true; }
                    else if ("conflict".equals(result.state)) { entry.put("conflict", true); entry.put("latest", result.latest); changed = true; }
                }
                if (changed) { writeLibraryStateOutbox(outbox); fetchSnapshot(); }
            } catch (Exception ignored) { }
        });
    }

    private CompanionResult sendLibraryStateEntry(JSONObject entry) throws Exception {
        HttpURLConnection connection = open(baseUrl() + "/v1/companion/library-state", "POST", true);
        connection.setDoOutput(true); byte[] bytes = entry.toString().getBytes(StandardCharsets.UTF_8);
        connection.setFixedLengthStreamingMode(bytes.length); connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
        String raw = readResponse(connection, 128 * 1024); JSONObject response = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        if (connection.getResponseCode() == 200 && response.optBoolean("ok", false)) return new CompanionResult("saved", "Preferências sincronizadas com o launcher.", null);
        if (connection.getResponseCode() == 409) return new CompanionResult("conflict", response.optString("message", "As preferências mudaram nos dois dispositivos."), response.optJSONObject("latest"));
        if (connection.getResponseCode() == 401) { clearPairing(); throw new IllegalStateException("A autorização foi revogada no launcher."); }
        throw new IllegalStateException(response.optString("message", "O launcher recusou a alteração."));
    }

    private CompanionResult sendCompanionEntry(JSONObject entry) throws Exception {
        HttpURLConnection connection = open(baseUrl() + "/v1/companion/notes", "POST", true);
        connection.setDoOutput(true);
        byte[] bytes = entry.toString().getBytes(StandardCharsets.UTF_8);
        connection.setFixedLengthStreamingMode(bytes.length);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
        String raw = readResponse(connection, 128 * 1024);
        JSONObject response = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        if (connection.getResponseCode() == 200 && response.optBoolean("ok", false)) return new CompanionResult("saved", "Anotações sincronizadas com o launcher.", null);
        if (connection.getResponseCode() == 409) return new CompanionResult("conflict", response.optString("message", "As anotações foram alteradas nos dois dispositivos."), response.optJSONObject("latest"));
        if (connection.getResponseCode() == 401) { clearPairing(); throw new IllegalStateException("A autorização foi revogada no launcher."); }
        throw new IllegalStateException(response.optString("message", "O launcher recusou as anotações."));
    }

    private synchronized JSONObject readCompanionOutbox() throws Exception {
        if (!companionOutboxFile.isFile()) return new JSONObject();
        try (FileInputStream input = new FileInputStream(companionOutboxFile)) {
            return new JSONObject(new String(readAll(input, 256 * 1024), StandardCharsets.UTF_8));
        }
    }

    private synchronized void writeCompanionOutbox(JSONObject outbox) throws Exception {
        AtomicFile atomicFile = new AtomicFile(companionOutboxFile);
        FileOutputStream output = null;
        try {
            output = atomicFile.startWrite();
            output.write(outbox.toString().getBytes(StandardCharsets.UTF_8));
            output.getFD().sync();
            atomicFile.finishWrite(output);
        } catch (Exception error) {
            if (output != null) atomicFile.failWrite(output);
            throw error;
        }
    }

    private synchronized JSONObject readLibraryStateOutbox() throws Exception {
        if (!libraryStateOutboxFile.isFile()) return new JSONObject();
        try (FileInputStream input = new FileInputStream(libraryStateOutboxFile)) {
            return new JSONObject(new String(readAll(input, 256 * 1024), StandardCharsets.UTF_8));
        }
    }

    private synchronized void writeLibraryStateOutbox(JSONObject outbox) throws Exception {
        AtomicFile atomicFile = new AtomicFile(libraryStateOutboxFile); FileOutputStream output = null;
        try { output = atomicFile.startWrite(); output.write(outbox.toString().getBytes(StandardCharsets.UTF_8)); output.getFD().sync(); atomicFile.finishWrite(output); }
        catch (Exception error) { if (output != null) atomicFile.failWrite(output); throw error; }
    }

    private void removeCompanionEntry(String gameId) throws Exception {
        JSONObject outbox = readCompanionOutbox();
        outbox.remove(String.valueOf(gameId));
        writeCompanionOutbox(outbox);
    }

    private void markCompanionConflict(String gameId, JSONObject latest) throws Exception {
        JSONObject outbox = readCompanionOutbox();
        JSONObject entry = outbox.optJSONObject(gameId);
        if (entry != null) { entry.put("conflict", true); entry.put("latest", latest == null ? new JSONObject() : latest); }
        writeCompanionOutbox(outbox);
    }

    private JSONObject noteObject(Game game) {
        JSONObject notes = new JSONObject();
        if (game == null) return notes;
        try {
            notes.put("whereStopped", game.whereStopped); notes.put("objectives", game.objectives);
            notes.put("tips", game.tips); notes.put("commands", game.commands);
            notes.put("revision", game.notesRevision); notes.put("updatedAt", game.notesUpdatedAt);
        } catch (Exception ignored) {}
        return notes;
    }

    private JSONObject sanitizeNoteObject(JSONObject input) throws Exception {
        JSONObject result = new JSONObject();
        for (String field : new String[]{"whereStopped", "objectives", "tips", "commands"}) {
            String value = input == null ? "" : input.optString(field, "");
            if (value.length() > 6000) throw new IllegalArgumentException("Cada campo aceita até 6.000 caracteres.");
            result.put(field, value);
        }
        return result;
    }

    private static final class CompanionResult {
        final String state; final String message; final JSONObject latest;
        CompanionResult(String state, String message, JSONObject latest) { this.state = state; this.message = message; this.latest = latest; }
    }

    public void startRealtime() {
        if (!isConfigured() || !realtimeActive.compareAndSet(false, true)) return;
        executor.execute(() -> {
            long retry = 1500;
            while (realtimeActive.get() && isConfigured()) {
                try {
                    postStatus("connecting", "Conectando ao launcher...");
                    eventConnection = open(baseUrl() + "/v1/events", "GET", true);
                    eventConnection.setReadTimeout(35_000);
                    if (eventConnection.getResponseCode() != 200) throw new IllegalStateException("Canal em tempo real indisponível.");
                    postStatus("connected", endpointLabel());
                    retry = 1500;
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(eventConnection.getInputStream(), StandardCharsets.UTF_8))) {
                        String eventType = "message";
                        String data = "";
                        String line;
                        while (realtimeActive.get() && (line = reader.readLine()) != null) {
                            if (line.startsWith("event:")) eventType = line.substring(6).trim();
                            else if (line.startsWith("data:")) data += line.substring(5).trim();
                            else if (line.isEmpty() && !data.isEmpty()) {
                                dispatchEvent(eventType, data);
                                eventType = "message"; data = "";
                            }
                        }
                    }
                } catch (Exception error) {
                    if (realtimeActive.get()) postStatus("offline", "Reconectando automaticamente...");
                } finally {
                    if (eventConnection != null) eventConnection.disconnect();
                    eventConnection = null;
                }
                if (!realtimeActive.get()) break;
                try { Thread.sleep(retry); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); break; }
                retry = Math.min(30_000, retry * 2);
            }
        });
    }

    private void dispatchEvent(String eventType, String raw) {
        try {
            JSONObject payload = new JSONObject(raw);
            String type = payload.optString("type", eventType);
            post(() -> { if (listener != null) listener.onEvent(type, payload); });
            boolean libraryEvent = "library_changed".equals(type) || "achievement_unlocked".equals(type)
                || "collections_changed".equals(type) || "session_completed".equals(type) || "activity_changed".equals(type)
                || "notes_changed".equals(type) || "profile_changed".equals(type) || "companion_changed".equals(type)
                || "notifications_changed".equals(type);
            boolean terminalInstall = false;
            if ("install_changed".equals(type)) {
                JSONObject update = payload.optJSONObject("update");
                String state = update == null ? "" : update.optString("state", "");
                terminalInstall = "installed".equals(state) || "installation_error".equals(state)
                    || "canceled".equals(state) || "client_not_found".equals(state)
                    || "authentication_required".equals(state);
            }
            if (libraryEvent || terminalInstall) fetchSnapshot();
        } catch (Exception ignored) {}
    }

    public void loadArtwork(Game game, BitmapCallback callback) {
        if (game == null || game.artworkPath.isEmpty()) return;
        final String requestKey;
        try { requestKey = artworkKey(game); } catch (Exception ignored) { return; }
        Bitmap remembered = memoryArtwork.get(requestKey);
        if (remembered != null && !remembered.isRecycled()) { post(() -> callback.onBitmap(remembered)); return; }
        CopyOnWriteArrayList<BitmapCallback> callbacks = new CopyOnWriteArrayList<>();
        callbacks.add(callback);
        CopyOnWriteArrayList<BitmapCallback> existing = pendingArtwork.putIfAbsent(requestKey, callbacks);
        if (existing != null) { existing.add(callback); return; }
        executor.execute(() -> {
            Bitmap bitmap = null;
            try {
                File cache = new File(artworkDirectory, requestKey + ".img");
                if (cache.isFile()) bitmap = decodeArtwork(cache);
                if (bitmap == null) {
                    if (!isConfigured()) throw new IllegalStateException("Capa ainda não armazenada offline.");
                    downloadArtwork(game, cache);
                    bitmap = decodeArtwork(cache);
                    if (bitmap == null) throw new IllegalStateException("Imagem inválida.");
                }
                memoryArtwork.put(requestKey, bitmap);
            } catch (Exception ignored) {
            } finally {
                Bitmap finalBitmap = bitmap;
                CopyOnWriteArrayList<BitmapCallback> waiting = pendingArtwork.remove(requestKey);
                if (finalBitmap != null && waiting != null) post(() -> { for (BitmapCallback item : waiting) item.onBitmap(finalBitmap); });
            }
        });
    }

    public void warmArtwork(java.util.List<Game> games, int maximum, Runnable callback) {
        if (games == null || games.isEmpty() || maximum <= 0) { post(callback); return; }
        executor.execute(() -> {
            int warmed = 0;
            java.util.Set<String> visited = new java.util.HashSet<>();
            for (Game game : games) {
                if (warmed >= maximum) break;
                if (game == null || game.artworkPath.isEmpty()) continue;
                try {
                    String key = artworkKey(game);
                    if (!visited.add(key) || memoryArtwork.get(key) != null) continue;
                    File cache = new File(artworkDirectory, key + ".img");
                    if (!cache.isFile()) continue;
                    Bitmap bitmap = decodeArtwork(cache);
                    if (bitmap != null) { memoryArtwork.put(key, bitmap); warmed += 1; }
                } catch (Exception ignored) {}
            }
            post(callback);
        });
    }

    public void prefetchArtwork(java.util.List<Game> games) {
        if (!isConfigured() || !offlineCovers() || games == null || games.isEmpty()) return;
        int generation = artworkSyncGeneration.incrementAndGet();
        java.util.List<Game> downloadable = new java.util.ArrayList<>();
        java.util.Set<String> retainedKeys = new java.util.HashSet<>();
        for (Game game : games) {
            if (game == null || game.artworkPath.isEmpty()) continue;
            try {
                String key = artworkKey(game);
                retainedKeys.add(key);
                if (!new File(artworkDirectory, key + ".img").isFile()) downloadable.add(game);
            } catch (Exception ignored) {}
        }
        if (downloadable.isEmpty()) {
            postStatus("connected", endpointLabel() + " · biblioteca offline completa");
            return;
        }
        postStatus("caching", "Salvando " + downloadable.size() + " capas para uso offline...");
        int total = downloadable.size();
        executor.execute(() -> {
            int failed = 0;
            int done = 0;
            for (Game game : downloadable) {
                if (generation != artworkSyncGeneration.get()) return;
                try {
                    String key = artworkKey(game);
                    File cache = new File(artworkDirectory, key + ".img");
                    if (!cache.isFile()) downloadArtwork(game, cache);
                } catch (Exception error) {
                    failed += 1;
                }
                done += 1;
                if (done % 20 == 0 && generation == artworkSyncGeneration.get()) {
                    postStatus("caching", "Capas offline " + done + "/" + total);
                }
            }
            if (generation != artworkSyncGeneration.get()) return;
            int pending = failed;
            postStatus("connected", pending == 0
                ? endpointLabel() + " · biblioteca offline completa"
                : endpointLabel() + " · " + pending + " capas pendentes");
        });
    }

    public String offlineSummary() {
        File[] files = artworkDirectory.listFiles((directory, name) -> name.endsWith(".img"));
        long bytes = snapshotFile.isFile() ? snapshotFile.length() : 0;
        int count = files == null ? 0 : files.length;
        if (files != null) for (File file : files) bytes += file.length();
        double megabytes = bytes / (1024d * 1024d);
        return String.format(Locale.ROOT, "Offline: %d capas · %.1f MB · jogos, conquistas e estatísticas salvos", count, megabytes);
    }

    public void disconnect(PairCallback callback) {
        executor.execute(() -> {
            try {
                if (isConfigured()) {
                    HttpURLConnection connection = open(baseUrl() + "/v1/unpair", "POST", true);
                    connection.setDoOutput(true);
                    connection.setFixedLengthStreamingMode(0);
                    connection.getResponseCode();
                }
            } catch (Exception ignored) {
            } finally {
                clearPairing();
                post(callback::onSuccess);
            }
        });
    }

    public void clearPairing() {
        realtimeActive.set(false);
        artworkSyncGeneration.incrementAndGet();
        if (eventConnection != null) eventConnection.disconnect();
        preferences.edit().clear().apply();
    }

    public void close() {
        realtimeActive.set(false);
        if (eventConnection != null) eventConnection.disconnect();
        executor.shutdownNow();
        companionExecutor.shutdownNow();
    }

    private HttpURLConnection open(String url, String method, boolean authenticated) throws Exception {
        return open(url, method, authenticated, 12000);
    }

    private HttpURLConnection open(String url, String method, boolean authenticated, int readTimeoutMs) throws Exception {
        HttpURLConnection connection = PinnedTls.open(url, preferences.getString("tls_pin", ""));
        configure(connection, method, authenticated, readTimeoutMs);
        return connection;
    }

    private void configure(HttpURLConnection connection, String method, boolean authenticated) throws Exception {
        configure(connection, method, authenticated, 12000);
    }

    private void configure(HttpURLConnection connection, String method, boolean authenticated, int readTimeoutMs) throws Exception {
        connection.setRequestMethod(method);
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(readTimeoutMs);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "BRUMCLASSICS-MOVEL/0.25.0 Android");
        if (authenticated) connection.setRequestProperty("Authorization", "Bearer " + preferences.getString("token", ""));
    }

    private String baseUrl() { return "https://" + preferredHost() + ":" + preferences.getInt("port", 46991); }

    private String preferredHost() {
        String local = preferences.getString("host", "");
        String alternates = preferences.getString("alternate_hosts", "");
        String remote = "";
        for (String candidate : alternates.split(",")) if (candidate.startsWith("100.")) { remote = candidate; break; }
        if (remote.isEmpty()) return local;
        try {
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager != null) for (android.net.Network network : manager.getAllNetworks()) {
                NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
                if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return remote;
            }
            return local;
        } catch (Exception ignored) { return local; }
    }

    private String normalizeHost(String value) {
        String host = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        host = host.replaceFirst("^https?://", "");
        int slash = host.indexOf('/'); if (slash >= 0) host = host.substring(0, slash);
        int colon = host.lastIndexOf(':'); if (colon > 0 && host.indexOf(':') == colon) host = host.substring(0, colon);
        if (!host.matches("[a-z0-9.-]{1,253}")) throw new IllegalArgumentException("Informe o endereço local exibido no launcher.");
        return host;
    }

    private String readResponse(HttpURLConnection connection, int maxBytes) throws Exception {
        InputStream stream = connection.getResponseCode() >= 400 ? connection.getErrorStream() : connection.getInputStream();
        return stream == null ? "" : new String(readAll(stream, maxBytes), StandardCharsets.UTF_8);
    }

    private byte[] readAll(InputStream input, int maxBytes) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192]; int read; int total = 0;
        while ((read = input.read(buffer)) >= 0) {
            total += read; if (total > maxBytes) throw new IllegalStateException("Resposta muito grande.");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private String artworkKey(Game game) throws Exception {
        return sha256(game.id + "|" + game.artworkPath);
    }

    private void downloadArtwork(Game game, File cache) throws Exception {
        if (cache.isFile()) return;
        HttpURLConnection connection = open(baseUrl() + game.artworkPath, "GET", true);
        if (connection.getResponseCode() == 401) throw new IllegalStateException("A autorização foi revogada no launcher.");
        if (connection.getResponseCode() != 200) throw new IllegalStateException("Capa indisponível.");
        byte[] bytes = readAll(connection.getInputStream(), 20 * 1024 * 1024);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IllegalStateException("Imagem inválida.");
        Bitmap decoded = decodeArtwork(bytes);
        if (decoded == null) throw new IllegalStateException("Imagem inválida.");
        int width = decoded.getWidth(), height = decoded.getHeight();
        float ratio = Math.min(1f, Math.min(480f / Math.max(1, width), 720f / Math.max(1, height)));
        Bitmap optimized = ratio < 1f ? Bitmap.createScaledBitmap(decoded, Math.max(1, Math.round(width * ratio)), Math.max(1, Math.round(height * ratio)), true) : decoded;
        File temporary = new File(cache.getAbsolutePath() + ".tmp-" + Thread.currentThread().getId() + "-" + System.nanoTime());
        try (FileOutputStream output = new FileOutputStream(temporary)) { optimized.compress(Bitmap.CompressFormat.JPEG, 78, output); output.getFD().sync(); }
        if (optimized != decoded) optimized.recycle();
        decoded.recycle();
        if (cache.isFile()) { temporary.delete(); return; }
        if (!temporary.renameTo(cache)) { temporary.delete(); if (!cache.isFile()) throw new IllegalStateException("Não foi possível salvar a capa."); }
    }

    private void pruneArtwork(java.util.Set<String> retainedKeys) {
        File[] files = artworkDirectory.listFiles();
        if (files == null) return;
        for (File file : files) {
            String name = file.getName();
            if (!name.endsWith(".img")) continue;
            String key = name.substring(0, name.length() - 4);
            if (!retainedKeys.contains(key)) file.delete();
        }
    }

    private void migrateLegacyArtworkCache(File legacyDirectory) {
        if (legacyDirectory == null || !legacyDirectory.isDirectory() || legacyDirectory.equals(artworkDirectory)) return;
        File[] files = legacyDirectory.listFiles((directory, name) -> name.endsWith(".img"));
        if (files == null) return;
        for (File source : files) {
            File destination = new File(artworkDirectory, source.getName());
            if (destination.isFile()) continue;
            try (FileInputStream input = new FileInputStream(source); FileOutputStream output = new FileOutputStream(destination)) {
                byte[] buffer = new byte[8192]; int read;
                while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
                output.getFD().sync();
            } catch (Exception ignored) { destination.delete(); }
        }
    }

    private Bitmap decodeArtwork(File file) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = artworkSampleSize(bounds.outWidth, bounds.outHeight);
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    private Bitmap decodeArtwork(byte[] bytes) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = artworkSampleSize(bounds.outWidth, bounds.outHeight);
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private int artworkSampleSize(int width, int height) {
        int sample = 1;
        while (width / sample > 640 || height / sample > 960) sample *= 2;
        return sample;
    }

    private void writeSnapshotAtomically(String raw) throws Exception {
        JSONObject cached = new JSONObject(raw);
        if (!offlineActivity()) cached.put("activity", new org.json.JSONArray());
        if (!offlineNotifications()) cached.remove("notifications");
        raw = cached.toString();
        AtomicFile atomicFile = new AtomicFile(snapshotFile);
        FileOutputStream output = null;
        try {
            output = atomicFile.startWrite();
            output.write(raw.getBytes(StandardCharsets.UTF_8));
            output.getFD().sync();
            atomicFile.finishWrite(output);
        } catch (Exception error) {
            if (output != null) atomicFile.failWrite(output);
            throw error;
        }
    }

    private String pairingError(String raw, int code) {
        try {
            String error = new JSONObject(raw).optString("error", "");
            if ("PAIRING_CODE_INVALID".equals(error)) return "Código incorreto. Gere um novo código no launcher.";
            if ("PAIRING_EXPIRED".equals(error)) return "O código expirou. Gere outro no launcher.";
            if ("PAIRING_RATE_LIMIT".equals(error)) return "Muitas tentativas. Aguarde alguns minutos.";
        } catch (Exception ignored) {}
        return "Não foi possível parear com o launcher (" + code + ").";
    }

    private String safeMessage(Exception error) {
        if (error instanceof java.net.SocketTimeoutException) return "O computador não respondeu. No launcher, abra Configurações → MOVEL e use REPARAR CONEXÃO.";
        if (error instanceof java.net.ConnectException || error instanceof java.net.NoRouteToHostException) return "Launcher não alcançável. Gere um novo QR Code e confirme REPARAR CONEXÃO no computador.";
        String message = error.getMessage();
        if (message == null || message.isEmpty()) return "Não foi possível comunicar com o launcher.";
        if (message.contains("failed to connect") || message.contains("Connection refused") || message.contains("timed out")) return "Launcher não encontrado. Confirme o Wi-Fi e o endereço.";
        return message.length() > 180 ? message.substring(0, 180) : message;
    }

    private String sha256(String value) throws Exception {
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder(); for (byte item : bytes) result.append(String.format(Locale.ROOT, "%02x", item)); return result.toString();
    }

    private void postStatus(String state, String detail) { post(() -> { if (listener != null) listener.onStatus(state, detail); }); }
    private void postError(String message) { post(() -> { if (listener != null) listener.onError(message); }); }
    private void post(Runnable runnable) { main.post(runnable); }

    public JSONObject fetchPokedexStateBlocking(int timeoutMs) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("Conecte este celular ao launcher primeiro.");
        HttpURLConnection conn = openWithTimeout(baseUrl() + "/v1/extensions/pokedex/state?platform=android&view=1", "GET", true, timeoutMs);
        int code = conn.getResponseCode();
        String raw = readResponse(conn, 2 * 1024 * 1024);
        if (code == 401) {
            clearPairing();
            throw new IllegalStateException("A autorização foi revogada no launcher.");
        }
        if (code < 200 || code >= 300) {
            throw new IllegalStateException("Não foi possível consultar a Pokédex Universal (" + code + ").");
        }
        return new JSONObject(raw);
    }

    public JSONObject syncPokedexBlocking(JSONObject localSyncState, int timeoutMs) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("Conecte este celular ao launcher primeiro.");
        HttpURLConnection conn = openWithTimeout(baseUrl() + "/v1/extensions/pokedex/sync?platform=android", "POST", true, timeoutMs);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        byte[] payload = (localSyncState != null ? localSyncState.toString() : "{}").getBytes(StandardCharsets.UTF_8);
        try (OutputStream out = conn.getOutputStream()) {
            out.write(payload);
        }
        int code = conn.getResponseCode();
        String raw = readResponse(conn, 2 * 1024 * 1024);
        if (code == 401) {
            clearPairing();
            throw new IllegalStateException("A autorização foi revogada no launcher.");
        }
        if (code < 200 || code >= 300) {
            throw new IllegalStateException("Não foi possível sincronizar a Pokédex Universal (" + code + ").");
        }
        return new JSONObject(raw);
    }
}
