package com.brumclassics.mobile.sync;

import android.content.Context;
import android.content.SharedPreferences;
import com.brumclassics.mobile.emulation.NativePspSaveTransfer;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Explicit one-folder PSP operations. Does not participate in automatic SRM sync. */
public final class PspSaveSyncClient {
    public static final class Session {
        public final String identity, gameId, profileId, fingerprint;
        public final List<NativePspSaveTransfer.Folder> localFolders;
        public final JSONArray pcFolders;
        private final String endpoint, token;
        private String folder, baseRevision, localRevision;
        private String uploadConflictRevision, uploadConflictTarget, downloadConflictRevision;
        Session(String identity, String gameId, String profileId, String pin, String endpoint, String token,
                List<NativePspSaveTransfer.Folder> local, JSONArray pc) {
            this.identity = identity; this.gameId = gameId; this.profileId = profileId;
            fingerprint = pin; this.endpoint = endpoint; this.token = token; localFolders = local; pcFolders = pc;
        }
        public String folder() { return folder; }
    }
    public static final class Conflict extends IOException {
        public Conflict(String message) { super(message); }
    }
    private final SharedPreferences preferences;
    private final NativePspSaveTransfer local;
    private final String endpoint;
    private final String pairedPin, pairedToken;
    PspSaveSyncClient(Context context, SharedPreferences preferences, String endpoint) throws IOException {
        this.preferences = preferences; this.endpoint = endpoint;
        pairedPin = preferences.getString("tls_pin", ""); pairedToken = preferences.getString("token", "");
        // Android may expose its own app-data directory through a system alias (/data/user/0).
        // Resolve that trusted base only; links below it remain forbidden by the transfer helper.
        File appFiles = context.getFilesDir().getCanonicalFile();
        local = new NativePspSaveTransfer(new File(appFiles, "integrated-emulator/saves/psp/PSP/SAVEDATA"),
                () -> !pairedPin.equals(preferences.getString("tls_pin", "")) || !pairedToken.equals(preferences.getString("token", "")));
    }
    private void current(Session s) throws Exception {
        if (!s.fingerprint.equals(preferences.getString("tls_pin", "")) || !s.token.equals(preferences.getString("token", "")) ||
                s.token.isEmpty() || s.fingerprint.isEmpty()) throw new IOException("O pareamento mudou. Abra a sincronização PSP novamente.");
    }
    private String query(Session s) throws Exception {
        return "?canonicalGameId=" + URLEncoder.encode(s.identity, "UTF-8") + "&gameId=" + URLEncoder.encode(s.gameId, "UTF-8");
    }
    private JSONObject request(Session s, String route, String method, JSONObject body, boolean allowConflict) throws Exception {
        current(s);
        HttpURLConnection connection = PinnedTls.open(s.endpoint + "/v1/classics/saves/psp" + route, s.fingerprint);
        try {
            connection.setRequestMethod(method); connection.setConnectTimeout(6000); connection.setReadTimeout(30000);
            connection.setUseCaches(false); connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Authorization", "Bearer " + s.token);
            connection.setRequestProperty("X-BrumClassics-Profile-Id", s.profileId);
            connection.setRequestProperty("Accept", "application/json");
            if (body != null) {
                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                if (data.length > NativePspSaveTransfer.MAX_BODY) throw new IOException("Pacote PSP excede o limite.");
                connection.setRequestProperty("Content-Type", "application/json"); connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(data.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(data); }
            }
            int code = connection.getResponseCode();
            if (code == 404 && !route.startsWith("/export") || code == 501 || code == 503)
                throw new IOException("Save Sync PSP indisponível neste PC. Atualize o Launcher.");
            InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (stream != null) try (InputStream in = stream) {
                byte[] buffer = new byte[65536]; int count;
                while ((count = in.read(buffer)) != -1) {
                    if ((long) bytes.size() + count > NativePspSaveTransfer.MAX_BODY) throw new IOException("Resposta PSP excede o limite.");
                    bytes.write(buffer, 0, count);
                }
            }
            current(s);
            JSONObject result = bytes.size() == 0 ? new JSONObject() : new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            if (allowConflict && code == 409 && "conflict".equals(result.optString("status"))) return result;
            if (code < 200 || code >= 300) throw new IOException(result.optString("message", "Operação PSP recusada pelo PC (" + code + ")."));
            return result;
        } finally { connection.disconnect(); }
    }
    private JSONObject catalog(Session s) throws Exception {
        JSONObject result = request(s, query(s), "GET", null, false);
        if (result.optInt("protocolVersion") != 1 || !NativePspSaveTransfer.FORMAT.equals(result.optString("format")) ||
                !result.optBoolean("available") || !s.profileId.equals(result.getString("profileId")) ||
                !s.gameId.equals(result.getString("gameId"))) throw new IOException("Perfil ou jogo do PC mudou. Abra a sincronização PSP novamente.");
        if (result.optBoolean("gameRunning")) throw new IOException("Feche todas as sessões PSP no PC antes de sincronizar.");
        return result;
    }
    public Session open(String identity, String linkedGameId) throws Exception {
        return local.withClosedEmulators(() -> {
            String pin = pairedPin, token = pairedToken;
            Session probe = new Session(identity, linkedGameId == null ? "" : linkedGameId, "", pin, endpoint, token, null, null);
            JSONObject data = request(probe, query(probe), "GET", null, false);
            String profile = data.getString("profileId"), gameId = data.getString("gameId");
            NativePspSaveTransfer.validateIdentity(identity, profile);
            if (!profile.matches("[A-Za-z0-9_-]{1,100}") || gameId.isEmpty()) throw new IOException("Perfil ou jogo PSP do PC inválido.");
            Session s = new Session(identity, gameId, profile, pin, endpoint, token, local.folders(), data.getJSONArray("folders"));
            if (s.pcFolders.length() > 128) throw new IOException("Lista PSP do PC excede o limite.");
            for (int i = 0; i < s.pcFolders.length(); i++) NativePspSaveTransfer.validateFolder(s.pcFolders.getJSONObject(i).getString("name"));
            catalog(s); // No default profile and no association inferred from the ROM filename.
            return s;
        });
    }
    public void bind(Session s, String folder) throws Exception {
        local.withClosedEmulators(() -> {
            current(s); catalog(s); NativePspSaveTransfer.validateFolder(folder);
            JSONObject input = new JSONObject().put("canonicalGameId", s.identity).put("gameId", s.gameId).put("profileId", s.profileId).put("folder", folder);
            // Validate the local association before asking the PC; either side can be retried explicitly.
            local.bind(s.identity, s.profileId, s.fingerprint, folder);
            request(s, "/bind", "POST", input, false); catalog(s); current(s);
            NativePspSaveTransfer.Binding b = local.binding(s.identity, s.profileId, s.fingerprint);
            s.folder = folder; s.baseRevision = b.revisionId; s.localRevision = local.localRevision(folder);
            s.uploadConflictRevision = null; s.uploadConflictTarget = null; s.downloadConflictRevision = null;
            return null;
        });
    }
    private void associated(Session s) throws Exception {
        current(s); JSONObject c = catalog(s); JSONObject binding = c.optJSONObject("binding");
        NativePspSaveTransfer.Binding b = local.binding(s.identity, s.profileId, s.fingerprint);
        if (s.folder == null || binding == null || !s.folder.equals(binding.optString("folder")) || b == null || !s.folder.equals(b.folder))
            throw new IOException("O vínculo PSP mudou. Escolha e associe a pasta novamente.");
    }
    public String send(Session s, boolean explicitConflictOverride) throws Exception {
        return local.withClosedEmulators(() -> {
            associated(s); NativePspSaveTransfer.Bundle bundle = local.export(s.identity, s.profileId, s.fingerprint);
            if (explicitConflictOverride && !bundle.revisionId.equals(s.uploadConflictRevision)) throw new IOException("O save local mudou após o conflito. Reabra a sincronização.");
            if (explicitConflictOverride) {
                JSONObject binding = catalog(s).getJSONObject("binding");
                String target = binding.isNull("revisionId") ? null : binding.getString("revisionId");
                if (!Objects.equals(target, s.uploadConflictTarget)) throw new IOException("O save do PC mudou após o conflito. Reabra a sincronização.");
            }
            JSONObject body = new JSONObject().put("bundle", encode(bundle)).put("baseRevision", s.baseRevision == null ? JSONObject.NULL : s.baseRevision)
                    .put("forceApply", explicitConflictOverride);
            JSONObject response = request(s, "/" + UUID.randomUUID() + query(s), "PUT", body, true);
            if ("conflict".equals(response.optString("status"))) {
                s.uploadConflictRevision = bundle.revisionId;
                s.uploadConflictTarget = response.isNull("revisionId") ? null : response.getString("revisionId");
                throw new Conflict("O PC tem outra revisão. Escolha explicitamente se deseja substituir a pasta do PC pelo save deste celular.");
            }
            if (!("applied".equals(response.optString("status")) || "in-sync".equals(response.optString("status"))) || !bundle.revisionId.equals(response.optString("revisionId")))
                throw new IOException("O PC não confirmou a revisão PSP enviada.");
            associated(s); local.recordRevision(s.identity, s.profileId, s.fingerprint, s.folder, bundle.revisionId);
            s.baseRevision = bundle.revisionId; s.localRevision = bundle.revisionId; s.uploadConflictRevision = null; s.uploadConflictTarget = null;
            return "Pasta PSP enviada ao PC. O PC preservou o save anterior quando houve substituição.";
        });
    }
    public String receive(Session s, boolean explicitConflictOverride) throws Exception {
        return local.withClosedEmulators(() -> {
            associated(s); NativePspSaveTransfer.Bundle bundle = decode(request(s, "/export" + query(s), "GET", null, false));
            NativePspSaveTransfer.validate(bundle, s.identity, s.profileId, s.folder);
            String now = local.localRevision(s.folder);
            if (!Objects.equals(now, s.localRevision)) throw new IOException("O save local mudou desde a associação. Reabra a sincronização.");
            if (explicitConflictOverride && !bundle.revisionId.equals(s.downloadConflictRevision)) throw new IOException("O save do PC mudou após o conflito. Reabra a sincronização.");
            if (!explicitConflictOverride && now != null && !bundle.revisionId.equals(now) && !Objects.equals(now, s.baseRevision)) {
                s.downloadConflictRevision = bundle.revisionId;
                throw new Conflict("O celular tem outra revisão. Escolha explicitamente se deseja substituir a pasta local pelo save do PC.");
            }
            associated(s); current(s);
            boolean changed = local.install(bundle, s.identity, s.profileId, s.fingerprint, s.localRevision);
            current(s); local.recordRevision(s.identity, s.profileId, s.fingerprint, s.folder, bundle.revisionId);
            s.baseRevision = bundle.revisionId; s.localRevision = bundle.revisionId; s.downloadConflictRevision = null;
            return changed ? "Pasta PSP recebida. Backup local verificado e preservado." : "A pasta PSP já está sincronizada.";
        });
    }
    static JSONObject encode(NativePspSaveTransfer.Bundle b) throws Exception {
        JSONArray files = new JSONArray();
        for (NativePspSaveTransfer.Entry f : b.files) files.put(new JSONObject().put("path", f.path).put("size", f.size).put("sha256", f.sha256).put("dataBase64", f.dataBase64));
        return new JSONObject().put("schemaVersion", b.schemaVersion).put("format", b.format).put("canonicalGameId", b.canonicalGameId)
                .put("profileId", b.profileId).put("folder", b.folder).put("revisionId", b.revisionId).put("files", files);
    }
    static NativePspSaveTransfer.Bundle decode(JSONObject json) throws Exception {
        JSONArray rows = json.getJSONArray("files");
        if (rows.length() == 0 || rows.length() > NativePspSaveTransfer.MAX_FILES) throw new IOException("Quantidade de arquivos PSP inválida.");
        List<NativePspSaveTransfer.Entry> entries = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject f = rows.getJSONObject(i); Object size = f.get("size");
            if (!(size instanceof Integer || size instanceof Long)) throw new IOException("Tamanho PSP deve ser inteiro.");
            entries.add(new NativePspSaveTransfer.Entry(f.getString("path"), ((Number) size).longValue(), f.getString("sha256"), f.getString("dataBase64")));
        }
        if (!(json.get("schemaVersion") instanceof Integer) || json.getInt("schemaVersion") != 1) throw new IOException("Versão PSP inválida.");
        return new NativePspSaveTransfer.Bundle(1, json.getString("format"), json.getString("canonicalGameId"), json.getString("profileId"),
                json.getString("folder"), json.getString("revisionId"), entries);
    }
}
