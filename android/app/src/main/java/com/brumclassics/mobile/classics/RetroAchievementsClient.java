package com.brumclassics.mobile.classics;

import android.os.Handler;
import android.os.Looper;

import com.brumclassics.mobile.BuildConfig;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class RetroAchievementsClient {
    public interface Callback {
        void onSuccess(String title, List<LocalClassic.Achievement> achievements);
        void onError(String message);
    }

    public interface GameIdCallback {
        void onResolved(int gameId);
        void onError(String message);
    }

    public static final class ProgressResult {
        public final String title;
        public final List<LocalClassic.Achievement> achievements;

        public ProgressResult(String title, List<LocalClassic.Achievement> achievements) {
            this.title = title;
            this.achievements = Collections.unmodifiableList(achievements);
        }
    }

    private static final int MAX_RESPONSE_BYTES = 12 * 1024 * 1024;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    public static String userAgent() {
        return "BRUMCLASSICSAndroid/" + BuildConfig.VERSION_NAME;
    }

    public void fetch(int gameId, String username, String key, Callback callback) {
        if (gameId <= 0 || username == null || username.trim().isEmpty() || key == null || key.trim().isEmpty()) {
            callback.onError("Informe usuário, Web API Key e ID oficial do jogo."); return;
        }
        executor.execute(() -> {
            try {
                ProgressResult result = fetchProgressBlocking(gameId, username, key);
                main.post(() -> callback.onSuccess(result.title, result.achievements));
                throttle();
            } catch (Exception error) {
                String message = error instanceof IllegalStateException ? error.getMessage() : "Não foi possível consultar o RetroAchievements.";
                main.post(() -> callback.onError(message + " O progresso salvo foi preservado."));
                throttle();
            }
        });
    }

    public ProgressResult fetchProgressBlocking(int gameId, String username, String key) throws Exception {
        if (gameId <= 0 || username == null || username.trim().isEmpty() || key == null || key.trim().isEmpty()) {
            throw new IllegalArgumentException("Informe usuário, Web API Key e ID oficial do jogo.");
        }
        String endpoint = "https://retroachievements.org/API/API_GetGameInfoAndUserProgress.php?y="
            + URLEncoder.encode(key.trim(), "UTF-8")
            + "&u=" + URLEncoder.encode(username.trim(), "UTF-8")
            + "&g=" + gameId;
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        String raw;
        try {
            connection.setConnectTimeout(8_000);
            connection.setReadTimeout(20_000);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", userAgent());
            int code = connection.getResponseCode();
            if (code != 200) throw new IllegalStateException("RetroAchievements indisponível ou credencial inválida (" + code + ").");
            try (InputStream input = connection.getInputStream()) {
                raw = new String(readAll(input, MAX_RESPONSE_BYTES), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
        return parseLegacyProgress(raw, gameId);
    }

    public Future<Integer> resolveGameId(String hash) {
        return executor.submit(() -> resolveGameIdBlocking(hash));
    }

    public void resolveGameId(String hash, GameIdCallback callback) {
        executor.execute(() -> {
            try {
                int gameId = resolveGameIdBlocking(hash);
                main.post(() -> callback.onResolved(gameId));
            } catch (Exception error) {
                String msg = error.getMessage() == null ? "RetroAchievements indisponível ao consultar o hash oficial." : error.getMessage();
                main.post(() -> callback.onError(msg));
            }
        });
    }

    public int resolveGameIdBlocking(String hash) throws Exception {
        String cleanHash = hash == null ? "" : hash.trim().toLowerCase(Locale.ROOT);
        if (!cleanHash.matches("[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Hash RetroAchievements inválido para consulta.");
        }
        String body = "r=gameid&m=" + URLEncoder.encode(cleanHash, "UTF-8");
        String raw = postDoRequest(body, 15_000);
        return parseGameIdResponse(raw);
    }

    public void fetchProgressViaRuntime(int gameId, String username, String runtimeToken, Callback callback) {
        if (gameId <= 0 || username == null || username.trim().isEmpty() || runtimeToken == null || runtimeToken.trim().isEmpty()) {
            callback.onError("Entre com usuário e senha em Perfil → RetroAchievements.");
            return;
        }
        executor.execute(() -> {
            try {
                ProgressResult result = fetchProgressViaRuntimeBlocking(gameId, username, runtimeToken);
                main.post(() -> callback.onSuccess(result.title, result.achievements));
                throttle();
            } catch (Exception error) {
                String message = error instanceof IllegalStateException ? error.getMessage() : "Não foi possível consultar o RetroAchievements.";
                main.post(() -> callback.onError(message + " O progresso salvo foi preservado."));
                throttle();
            }
        });
    }

    public ProgressResult fetchProgressViaRuntimeBlocking(int gameId, String username, String runtimeToken) throws Exception {
        String cleanUser = username == null ? "" : username.trim();
        String cleanToken = runtimeToken == null ? "" : runtimeToken.trim();
        if (gameId <= 0 || cleanUser.isEmpty() || cleanToken.isEmpty()) {
            throw new IllegalArgumentException("Entre com usuário e senha em Perfil → RetroAchievements.");
        }
        String encUser = URLEncoder.encode(cleanUser, "UTF-8");
        String encToken = URLEncoder.encode(cleanToken, "UTF-8");
        String baseParams = "u=" + encUser + "&t=" + encToken + "&g=" + gameId;

        String patchRaw = postDoRequest("r=patch&" + baseParams, 20_000);
        String softcoreRaw = postDoRequest("r=unlocks&" + baseParams + "&h=0", 20_000);
        String hardcoreRaw = null;
        try {
            hardcoreRaw = postDoRequest("r=unlocks&" + baseParams + "&h=1", 20_000);
        } catch (Exception ignored) {
            // Hardcore unlocks query is best-effort, matching iOS progressWithRuntimeToken.
        }
        return parsePatchAndUnlocks(patchRaw, softcoreRaw, hardcoreRaw, gameId);
    }

    static int parseGameIdResponse(String raw) throws Exception {
        JSONObject json = new JSONObject(raw);
        if (!json.optBoolean("Success", false)) {
            String reason = json.optString("Error", "");
            throw new IllegalStateException(reason.isEmpty() ? "RetroAchievements indisponível ao consultar o hash oficial." : reason);
        }
        return Math.max(0, json.optInt("GameID", 0));
    }

    static ProgressResult parseLegacyProgress(String raw, int expectedGameId) throws Exception {
        JSONObject root = new JSONObject(raw);
        if (root.has("Error") || root.optInt("ID", -1) != expectedGameId) {
            throw new IllegalStateException("O RetroAchievements não retornou o jogo solicitado.");
        }
        String title = root.optString("Title", "Jogo " + expectedGameId);
        JSONObject rows = root.optJSONObject("Achievements");
        if (rows == null) throw new IllegalStateException("O conjunto de conquistas não pôde ser lido.");
        List<LocalClassic.Achievement> achievements = new ArrayList<>();
        Iterator<String> ids = rows.keys();
        while (ids.hasNext()) {
            String id = ids.next();
            JSONObject item = rows.optJSONObject(id);
            if (item == null) continue;
            String soft = item.isNull("DateEarned") ? "" : item.optString("DateEarned");
            String hard = item.isNull("DateEarnedHardcore") ? "" : item.optString("DateEarnedHardcore");
            achievements.add(new LocalClassic.Achievement(
                id,
                item.optString("Title", "Conquista"),
                item.optString("Description"),
                Math.max(0, item.optInt("Points")),
                !soft.isEmpty() || !hard.isEmpty(),
                !hard.isEmpty(),
                hard.isEmpty() ? soft : hard,
                item.optString("BadgeName")
            ));
        }
        Collections.sort(achievements, Comparator.comparing(item -> item.title.toLowerCase(Locale.ROOT)));
        return new ProgressResult(title, achievements);
    }

    static ProgressResult parsePatchAndUnlocks(String patchRaw, String softcoreRaw, String hardcoreRaw, int expectedGameId) throws Exception {
        JSONObject patchRoot = new JSONObject(patchRaw);
        JSONObject patch = patchRoot.optJSONObject("PatchData");
        if (!patchRoot.optBoolean("Success", false) || patch == null || patch.optInt("ID", -1) != expectedGameId) {
            throw new IllegalStateException("O RetroAchievements não retornou o conjunto de conquistas para o jogo.");
        }
        Set<Integer> hardcoreUnlocked = parseUnlockSet(hardcoreRaw);
        Set<Integer> allUnlocked = new HashSet<>(parseUnlockSet(softcoreRaw));
        allUnlocked.addAll(hardcoreUnlocked);

        String title = patch.optString("Title", "Jogo RetroAchievements");
        JSONArray rows = patch.optJSONArray("Achievements");
        List<LocalClassic.Achievement> achievements = new ArrayList<>();
        if (rows != null) {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                if (row.has("Flags") && row.optInt("Flags", 3) != 3) continue;
                int idNum = row.optInt("ID", 0);
                String achTitle = row.optString("Title", "");
                if (idNum <= 0 || achTitle.isEmpty()) continue;
                boolean isHardcore = hardcoreUnlocked.contains(idNum);
                boolean isUnlocked = allUnlocked.contains(idNum);
                String badge = row.isNull("BadgeName") ? "" : row.optString("BadgeName", "");
                achievements.add(new LocalClassic.Achievement(
                    String.valueOf(idNum),
                    achTitle,
                    row.optString("Description", ""),
                    Math.max(0, row.optInt("Points", 0)),
                    isUnlocked,
                    isHardcore,
                    "",
                    badge
                ));
            }
        }
        Collections.sort(achievements, Comparator.comparing(item -> item.title.toLowerCase(Locale.ROOT)));
        return new ProgressResult(title, achievements);
    }

    private static Set<Integer> parseUnlockSet(String raw) {
        Set<Integer> out = new HashSet<>();
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONObject root = new JSONObject(raw);
            if (!root.optBoolean("Success", false)) return out;
            JSONArray ids = root.optJSONArray("UserUnlocks");
            if (ids != null) {
                for (int i = 0; i < ids.length(); i++) {
                    int id = ids.optInt(i, 0);
                    if (id > 0) out.add(id);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private String postDoRequest(String formBody, int timeoutMs) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL("https://retroachievements.org/dorequest.php").openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            connection.setRequestProperty("User-Agent", userAgent());
            byte[] payload = formBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }
            int code = connection.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("RetroAchievements indisponível ou credencial inválida (" + code + ").");
            }
            try (InputStream input = connection.getInputStream()) {
                return new String(readAll(input, MAX_RESPONSE_BYTES), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    public void close() { executor.shutdownNow(); }

    private static void throttle() {
        try { Thread.sleep(1_000L); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    private static byte[] readAll(InputStream input, int maximum) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream(); byte[] buffer = new byte[8192]; int read; int total = 0;
        while ((read = input.read(buffer)) >= 0) { total += read; if (total > maximum) throw new IllegalStateException("Resposta grande demais."); output.write(buffer, 0, read); }
        return output.toByteArray();
    }
}
