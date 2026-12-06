package com.brumclassics.mobile.emulation;

import com.brumclassics.mobile.BuildConfig;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class BrumCoreBridge implements AutoCloseable {
    public interface RetroAchievementsListener {
        void onAchievementConfirmed(String eventId, int gameId, int achievementId, String title, String description, int points, String badgeUrl);
        void onStatusChanged(String state, String message);
        default void onStatusChanged(String state, String message, int gameId, String gameTitle, String hash, int unlockedCount, int totalAchievements) {
            onStatusChanged(state, message);
        }
    }

    static {
        System.loadLibrary("brumcore");
    }

    private volatile long handle;
    private final ExecutorService raHttpExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "brum-ra-http");
        t.setDaemon(true);
        return t;
    });
    private volatile RetroAchievementsListener raListener;

    public BrumCoreBridge(String corePath, String romPath, IntegratedEmulatorLaunch launch) {
        this(corePath, romPath, launch, null);
    }

    public BrumCoreBridge(String corePath, String romPath, IntegratedEmulatorLaunch launch, java.util.Map<String, String> coreVariables) {
        if (coreVariables != null && !coreVariables.isEmpty()) {
            String[] pairs = new String[coreVariables.size() * 2];
            int idx = 0;
            for (java.util.Map.Entry<String, String> entry : coreVariables.entrySet()) {
                pairs[idx++] = entry.getKey() == null ? "" : entry.getKey();
                pairs[idx++] = entry.getValue() == null ? "" : entry.getValue();
            }
            handle = nativeCreateWithOptions(corePath, romPath, launch.systemDirectory.getAbsolutePath(),
                launch.saveFile.getParentFile().getAbsolutePath(), launch.saveFile.getAbsolutePath(), pairs);
        } else {
            handle = nativeCreate(corePath, romPath, launch.systemDirectory.getAbsolutePath(),
                launch.saveFile.getParentFile().getAbsolutePath(), launch.saveFile.getAbsolutePath());
        }
        if (handle == 0) throw new IllegalStateException("O BRUM Core não pôde iniciar esta ROM.");
    }

    public String diagnosticsJson() {
        if (handle == 0) return "{}";
        String raw = nativeDiagnostics(handle);
        return raw == null ? "{}" : raw;
    }

    public void configureRetroAchievements(int consoleId, String username, String runtimeToken, RetroAchievementsListener listener) {
        configureRetroAchievements(
            consoleId,
            username,
            runtimeToken,
            BrumAchievementModel.formatUserAgent(BuildConfig.VERSION_NAME),
            listener
        );
    }

    public void configureRetroAchievements(int consoleId, String username, String runtimeToken, String userAgent, RetroAchievementsListener listener) {
        if (handle == 0) return;
        this.raListener = listener;
        String ua = (userAgent == null || userAgent.trim().isEmpty())
            ? BrumAchievementModel.formatUserAgent(BuildConfig.VERSION_NAME)
            : userAgent.trim();
        nativeConfigureRetroAchievements(
            handle,
            consoleId,
            username == null ? "" : username,
            runtimeToken == null ? "" : runtimeToken,
            ua,
            this
        );
    }

    public static String hashRomForRetroAchievements(String romPath, int consoleId) {
        if (romPath == null || romPath.isEmpty() || consoleId <= 0) return "";
        String hash = nativeHashRomForRetroAchievements(romPath, consoleId);
        return hash == null ? "" : hash;
    }

    @SuppressWarnings("unused")
    private void onNativeHttpRequest(long requestId, String urlString, String postData, String contentType) {
        if (handle == 0 || raHttpExecutor.isShutdown()) {
            nativeCompleteHttp(requestId, -1, "");
            return;
        }
        try {
            raHttpExecutor.execute(() -> {
                int finalStatus = -1;
                String finalBody = "";
                HttpURLConnection conn = null;
                try {
                    if (handle == 0) {
                        return;
                    }
                    URL url = new URL(urlString);
                    String host = url.getHost() == null ? "" : url.getHost().toLowerCase(java.util.Locale.ROOT);
                    if (!"https".equalsIgnoreCase(url.getProtocol())
                        || (!"retroachievements.org".equals(host) && !host.endsWith(".retroachievements.org"))) {
                        finalStatus = -3;
                        return;
                    }
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(15000);
                    conn.setRequestProperty("User-Agent", BrumAchievementModel.formatUserAgent(BuildConfig.VERSION_NAME));
                    if (postData != null && !postData.isEmpty()) {
                        conn.setRequestMethod("POST");
                        conn.setDoOutput(true);
                        conn.setRequestProperty("Content-Type", contentType == null || contentType.isEmpty()
                            ? "application/x-www-form-urlencoded" : contentType);
                        byte[] payload = postData.getBytes(StandardCharsets.UTF_8);
                        try (OutputStream out = conn.getOutputStream()) {
                            out.write(payload);
                        }
                    } else {
                        conn.setRequestMethod("GET");
                    }
                    int responseCode = conn.getResponseCode();
                    InputStream stream = responseCode >= 200 && responseCode < 400 ? conn.getInputStream() : conn.getErrorStream();
                    String responseText = "";
                    if (stream != null) {
                        try (InputStream in = stream) {
                            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                            byte[] chunk = new byte[8192];
                            int read;
                            int total = 0;
                            while ((read = in.read(chunk)) >= 0) {
                                total += read;
                                if (total > 4 * 1024 * 1024) break;
                                buffer.write(chunk, 0, read);
                            }
                            responseText = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
                        }
                    }
                    finalStatus = responseCode;
                    finalBody = responseText;
                } catch (Throwable ignored) {
                    finalStatus = -1;
                    finalBody = "";
                } finally {
                    if (conn != null) conn.disconnect();
                    nativeCompleteHttp(requestId, finalStatus, finalBody);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            nativeCompleteHttp(requestId, -1, "");
        }
    }

    @SuppressWarnings("unused")
    private void onNativeAchievementConfirmed(String eventId, int gameId, int achievementId, String title, String description, int points, String badgeUrl) {
        RetroAchievementsListener listener = this.raListener;
        if (listener != null) {
            listener.onAchievementConfirmed(eventId, gameId, achievementId, title, description, points, badgeUrl);
        }
    }

    @SuppressWarnings("unused")
    private void onNativeRetroAchievementsStatus(String state, String message, int gameId, String gameTitle, String hash, int unlockedCount, int totalAchievements) {
        RetroAchievementsListener listener = this.raListener;
        if (listener != null) {
            listener.onStatusChanged(state, message, gameId, gameTitle == null ? "" : gameTitle, hash == null ? "" : hash, unlockedCount, totalAchievements);
        }
    }

    public void setVideoFilterMode(String mode) {
        if (handle != 0) nativeSetVideoFilterMode(handle, mode == null ? "none" : mode);
    }

    public void setDisplaySurface(android.view.Surface surface) {
        if (handle != 0) nativeSetDisplaySurface(handle, surface);
    }

    public void setDisplayOptions(boolean fillDisplay, boolean integerScaling) {
        if (handle != 0) nativeSetDisplayOptions(handle, fillDisplay, integerScaling);
    }

    public void setScreenConfig(String systemId, int layoutOrdinal, int quarterTurns, float scale) {
        if (handle != 0) {
            nativeSetScreenConfig(handle, systemId == null ? "" : systemId, layoutOrdinal, quarterTurns, scale);
        }
    }

    public float[] placeScreens(float viewWidth, float viewHeight) {
        if (handle == 0 || viewWidth <= 0f || viewHeight <= 0f) return new float[0];
        float[] res = nativePlaceScreens(handle, viewWidth, viewHeight);
        return res != null ? res : new float[0];
    }

    public float[] hitTestScreen(float x, float y, float viewWidth, float viewHeight) {
        if (handle == 0 || viewWidth <= 0f || viewHeight <= 0f) return new float[]{0f, 0f, 0f};
        float[] res = nativeHitTestScreen(handle, x, y, viewWidth, viewHeight);
        return (res != null && res.length >= 3) ? res : new float[]{0f, 0f, 0f};
    }

    public static int[] virtualControlProfile(String systemId) {
        int[] res = nativeVirtualControlProfile(systemId == null ? "" : systemId);
        return (res != null && res.length >= 7) ? res : new int[]{0, 0, 0, 0, 0, 0, 0};
    }

    public void runFrames(int count, int inputMask) { ensureOpen(); nativeRunFrames(handle, Math.max(1, count), inputMask); }
    public void setPortMask(int port, int mask) { if (handle != 0 && port >= 0 && port < 4) nativeSetPortMask(handle, port, mask); }
    public void setPointer(float normalizedX, float normalizedY, boolean pressed) {
        ensureOpen();
        int x = Math.round(Math.max(-1f, Math.min(1f, normalizedX)) * 32767f);
        int y = Math.round(Math.max(-1f, Math.min(1f, normalizedY)) * 32767f);
        if (pressed && y == 0) y = 1;
        nativeSetPointer(handle, x, y, pressed);
    }
    public void setAnalog(int port, int stick, int axis, float normalized) {
        if (handle == 0 || port < 0 || port >= 4) return;
        int scaled = Math.round(Math.max(-1f, Math.min(1f, normalized)) * 32767f);
        nativeSetAnalog(handle, port, stick, axis, scaled);
    }
    public long copyFrame(int[] target) { ensureOpen(); return nativeCopyFrame(handle, target); }
    public int drainAudio(short[] target) { ensureOpen(); return nativeDrainAudio(handle, target); }
    public void clearAudio() { if (handle != 0) nativeClearAudio(handle); }
    public int sampleRate() { ensureOpen(); return nativeSampleRate(handle); }
    public double frameRate() { ensureOpen(); return nativeFrameRate(handle); }
    public void persist() { if (handle != 0) nativePersist(handle); }
    public boolean saveState(String path) { ensureOpen(); return nativeSaveState(handle, path); }
    public boolean loadState(String path) { ensureOpen(); return nativeLoadState(handle, path); }
    public String[] drainPokedexCaptures() {
        if (handle == 0) return new String[0];
        String[] raw = nativeDrainPokedexCaptures(handle);
        return raw != null ? raw : new String[0];
    }

    public String[] flushAndDrainPokedexCaptures() {
        if (handle == 0) return new String[0];
        String[] raw = nativeFlushAndDrainPokedexCaptures(handle);
        return raw != null ? raw : new String[0];
    }

    @Override public void close() {
        long h = handle;
        handle = 0;
        raListener = null;
        if (h != 0) nativeDestroy(h);
        for (Runnable pending : raHttpExecutor.shutdownNow()) {
            pending.run();
        }
    }

    private void ensureOpen() { if (handle == 0) throw new IllegalStateException("A sessão de emulação já foi encerrada."); }

    private static native long nativeCreate(String corePath, String romPath, String systemDirectory, String saveDirectory, String savePath);
    private static native long nativeCreateWithOptions(String corePath, String romPath, String systemDirectory, String saveDirectory, String savePath, String[] coreVarPairs);
    private static native String nativeDiagnostics(long handle);
    private static native void nativeRunFrames(long handle, int count, int inputMask);
    private static native void nativeSetPortMask(long handle, int port, int mask);
    private static native void nativeSetPointer(long handle, int x, int y, boolean pressed);
    private static native void nativeSetAnalog(long handle, int port, int stick, int axis, int value);
    private static native long nativeCopyFrame(long handle, int[] target);
    private static native void nativeSetVideoFilterMode(long handle, String mode);
    private static native void nativeSetDisplaySurface(long handle, android.view.Surface surface);
    private static native void nativeSetDisplayOptions(long handle, boolean fillDisplay, boolean integerScaling);
    private static native void nativeSetScreenConfig(long handle, String systemId, int layoutOrdinal, int quarterTurns, float scale);
    private static native float[] nativePlaceScreens(long handle, float viewWidth, float viewHeight);
    private static native float[] nativeHitTestScreen(long handle, float x, float y, float viewWidth, float viewHeight);
    private static native int[] nativeVirtualControlProfile(String systemId);
    private static native int nativeDrainAudio(long handle, short[] target);
    private static native void nativeClearAudio(long handle);
    private static native int nativeSampleRate(long handle);
    private static native double nativeFrameRate(long handle);
    private static native void nativePersist(long handle);
    private static native boolean nativeSaveState(long handle, String path);
    private static native boolean nativeLoadState(long handle, String path);
    private static native String nativeHashRomForRetroAchievements(String romPath, int consoleId);
    private static native void nativeConfigureRetroAchievements(long handle, int consoleId, String username, String token, String userAgent, Object callbackTarget);
    private static native void nativeCompleteHttp(long requestId, int httpStatus, String responseBody);
    private static native String[] nativeDrainPokedexCaptures(long handle);
    private static native String[] nativeFlushAndDrainPokedexCaptures(long handle);
    private static native void nativeDestroy(long handle);
}
