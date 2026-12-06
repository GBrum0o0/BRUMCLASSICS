package com.brumclassics.mobile.murb;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Android Keystore AES/GCM/NoPadding store for MURB and MYbrumCONTROL pairing targets.
 * Migrates legacy plaintext tokens on read and purges plaintext "token" keys from legacy prefs.
 */
public final class MurbTokenStore {
    public static final String NAMESPACE_REMOTE = "brum_murb_remote";
    public static final String NAMESPACE_MYBRUM = "brum_mybrumcontrol";

    private static final String ALIAS = "brumclassics_mobile_murb_v1";
    private static final String PREFS_NAME = "brum_murb_secure";
    private static final int DEFAULT_PORT = 8089;

    public static final class Target {
        public final String host;
        public final int port;
        public final String token;
        public final String system;
        public final String pcName;

        public Target(String host, int port, String token, String system, String pcName) {
            this.host = host == null ? "" : host.trim();
            this.port = port;
            this.token = MurbTokenMigrationRules.normalizeToken(token);
            this.system = system == null ? "" : system.trim();
            this.pcName = pcName == null ? "" : pcName.trim();
        }

        public boolean isComplete() {
            return MurbTokenMigrationRules.isValidTarget(host, port, token);
        }
    }

    private final Context appContext;
    private final SharedPreferences securePrefs;

    public MurbTokenStore(Context context) {
        Context base = context.getApplicationContext();
        this.appContext = base != null ? base : context;
        this.securePrefs = this.appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public synchronized Target load(String namespace) {
        String ns = normalizeNamespace(namespace);
        if (ns.isEmpty()) {
            return new Target("", DEFAULT_PORT, "", "gamepad", "");
        }

        String encryptedToken = MurbTokenMigrationRules.normalizeToken(decryptToken(ns));
        boolean encryptedTokenPresent = !encryptedToken.isEmpty();

        SharedPreferences legacy = appContext.getSharedPreferences(ns, Context.MODE_PRIVATE);
        String legacyPlaintextToken = legacy.getString("token", "");
        String legacyHost = safeTrim(legacy.getString("host", ""));
        int legacyPort = legacy.getInt("port", DEFAULT_PORT);
        String legacySys = readLegacySystem(legacy, ns);
        String legacyPcName = safeTrim(legacy.getString("pcName", ""));

        MurbTokenMigrationRules.Decision decision =
                MurbTokenMigrationRules.decide(legacyPlaintextToken, encryptedTokenPresent);

        if (decision == MurbTokenMigrationRules.Decision.KEEP_ENCRYPTED) {
            String host = safeTrim(securePrefs.getString(keyHost(ns), ""));
            if (host.isEmpty()) host = legacyHost;
            int port = securePrefs.contains(keyPort(ns)) ? securePrefs.getInt(keyPort(ns), legacyPort) : legacyPort;
            String system = safeTrim(securePrefs.getString(keySystem(ns), ""));
            if (system.isEmpty()) system = legacySys;
            String pcName = safeTrim(securePrefs.getString(keyPcName(ns), ""));
            if (pcName.isEmpty()) pcName = legacyPcName;

            if (MurbTokenMigrationRules.shouldPurgeLegacyPlaintext(legacyPlaintextToken)) {
                legacy.edit().remove("token").commit();
            }
            return new Target(host, port, encryptedToken, normalizeSystemForNamespace(ns, system), pcName);
        }

        if (decision == MurbTokenMigrationRules.Decision.MIGRATE) {
            String normalizedToken = MurbTokenMigrationRules.normalizeToken(legacyPlaintextToken);
            String normalizedSystem = normalizeSystemForNamespace(ns, legacySys);
            if (writeSecureTarget(ns, legacyHost, legacyPort, normalizedToken, normalizedSystem, legacyPcName)
                    && MurbTokenMigrationRules.shouldPurgeLegacyPlaintext(legacyPlaintextToken)) {
                legacy.edit().remove("token").commit();
            }
            return new Target(legacyHost, legacyPort, normalizedToken, normalizedSystem, legacyPcName);
        }

        String host = safeTrim(securePrefs.getString(keyHost(ns), ""));
        if (host.isEmpty()) host = legacyHost;
        int port = securePrefs.contains(keyPort(ns)) ? securePrefs.getInt(keyPort(ns), legacyPort) : legacyPort;
        String system = safeTrim(securePrefs.getString(keySystem(ns), ""));
        if (system.isEmpty()) system = legacySys;
        String pcName = safeTrim(securePrefs.getString(keyPcName(ns), ""));
        if (pcName.isEmpty()) pcName = legacyPcName;
        return new Target(host, port, "", normalizeSystemForNamespace(ns, system), pcName);
    }

    public synchronized void save(String namespace, String host, int port, String token, String system, String pcName) {
        String ns = normalizeNamespace(namespace);
        if (ns.isEmpty()) return;

        String cleanHost = safeTrim(host);
        String cleanToken = MurbTokenMigrationRules.normalizeToken(token);
        String cleanSystem = normalizeSystemForNamespace(ns, system);
        String cleanPcName = safeTrim(pcName);

        boolean stored = writeSecureTarget(ns, cleanHost, port, cleanToken, cleanSystem, cleanPcName);
        if (stored || cleanToken.isEmpty()) {
            SharedPreferences legacy = appContext.getSharedPreferences(ns, Context.MODE_PRIVATE);
            if (legacy.contains("token")) {
                legacy.edit().remove("token").commit();
            }
        }
    }

    public synchronized void clear(String namespace) {
        String ns = normalizeNamespace(namespace);
        if (ns.isEmpty()) return;

        securePrefs.edit()
                .remove(keyIv(ns))
                .remove(keyData(ns))
                .remove(keyHost(ns))
                .remove(keyPort(ns))
                .remove(keySystem(ns))
                .remove(keyPcName(ns))
                .commit();

        appContext.getSharedPreferences(ns, Context.MODE_PRIVATE).edit().clear().commit();
    }

    private boolean writeSecureTarget(String ns, String host, int port, String normalizedToken, String system, String pcName) {
        SharedPreferences.Editor editor = securePrefs.edit()
                .putString(keyHost(ns), host)
                .putInt(keyPort(ns), port)
                .putString(keySystem(ns), system)
                .putString(keyPcName(ns), pcName);

        if (normalizedToken.isEmpty()) {
            editor.remove(keyIv(ns)).remove(keyData(ns));
            return editor.commit();
        }

        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] encrypted = cipher.doFinal(normalizedToken.getBytes(StandardCharsets.UTF_8));
            editor.putString(keyIv(ns), Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP));
            editor.putString(keyData(ns), Base64.encodeToString(encrypted, Base64.NO_WRAP));
            return editor.commit();
        } catch (Exception ignored) {
            return false;
        }
    }

    private String decryptToken(String ns) {
        try {
            String iv = securePrefs.getString(keyIv(ns), "");
            String data = securePrefs.getString(keyData(ns), "");
            if (iv.isEmpty() || data.isEmpty()) {
                return "";
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "";
        }
    }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        Key existing = store.getKey(ALIAS, null);
        if (existing instanceof SecretKey) {
            return (SecretKey) existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }

    private static String readLegacySystem(SharedPreferences legacy, String ns) {
        if (NAMESPACE_REMOTE.equals(ns)) {
            String sys = safeTrim(legacy.getString("sys", ""));
            return sys.isEmpty() ? safeTrim(legacy.getString("system", "")) : sys;
        }
        String sys = safeTrim(legacy.getString("system", ""));
        return sys.isEmpty() ? safeTrim(legacy.getString("sys", "")) : sys;
    }

    private static String normalizeSystemForNamespace(String ns, String rawSystem) {
        String clean = safeTrim(rawSystem);
        if (clean.isEmpty()) {
            return NAMESPACE_REMOTE.equals(ns) ? "ds" : "gamepad";
        }
        return MurbRemoteProtocol.normalizeSystem(clean);
    }

    private static String normalizeNamespace(String namespace) {
        return namespace == null ? "" : namespace.trim();
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String keyIv(String ns) { return ns + "_token_iv"; }
    private static String keyData(String ns) { return ns + "_token_data"; }
    private static String keyHost(String ns) { return ns + "_host"; }
    private static String keyPort(String ns) { return ns + "_port"; }
    private static String keySystem(String ns) { return ns + "_system"; }
    private static String keyPcName(String ns) { return ns + "_pcName"; }
}
