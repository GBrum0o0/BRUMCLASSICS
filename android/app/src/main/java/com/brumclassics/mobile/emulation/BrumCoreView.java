package com.brumclassics.mobile.emulation;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

final class BrumCoreView extends FrameLayout implements Runnable, SurfaceHolder.Callback {
    interface RuntimeErrorListener { void onRuntimeError(String message); }
    interface PokedexCaptureListener { void onPokedexCaptureJson(String json); }

    private final BrumCoreBridge core;
    private final RuntimeErrorListener errorListener;
    private volatile PokedexCaptureListener pokedexListener;
    private final AtomicInteger[] portMasks = {
        new AtomicInteger(), new AtomicInteger(), new AtomicInteger(), new AtomicInteger()
    };
    private int virtualPadPort = 0;
    private int[] pixels = new int[2048 * 2048];
    private final short[] audioSamples = new short[16 * 1024];
    private final Object bitmapLock = new Object();
    private final Paint paint = new Paint();
    private Bitmap bitmap;
    private Thread emulationThread;
    private volatile boolean running;
    private volatile boolean fastForward;
    private volatile boolean fillDisplay;
    private AudioTrack audioTrack;
    private long playedNanos;
    private final Rect sourceRect = new Rect();
    private final RectF targetRect = new RectF();
    private final RectF rotatedRect = new RectF();
    private final RectF touchTarget = new RectF();
    private final RectF displayTarget = new RectF();
    private final RectF[] pendingFilterRects = { new RectF(), new RectF(), new RectF(), new RectF() };
    private int pendingFilterRectCount;
    private final Paint reticlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overlayEffectPaint = new Paint();
    private String cachedFilterMode = "";
    private Bitmap filterTileBitmap;
    private BitmapShader filterShader;
    private volatile boolean integerScaling;
    private volatile String videoFilterMode = "none";
    private volatile int screenLayoutOrdinal = 0;
    private volatile int screenQuarterTurns = 0;
    private volatile float screenScale = 1.0f;
    private volatile boolean softwareRendererDetected;
    private float touchScreenX;
    private float touchScreenY;
    private boolean touchActive;
    private String systemId = "";
    private String coreName = "";

    private final SurfaceView directSurfaceView;
    private final RenderCanvasView canvasView;

    BrumCoreView(Context context, BrumCoreBridge core, RuntimeErrorListener errorListener) {
        super(context);
        this.core = core;
        this.errorListener = errorListener;
        setBackgroundColor(Color.BLACK);
        paint.setAntiAlias(false);
        paint.setFilterBitmap(false);
        overlayEffectPaint.setStyle(Paint.Style.FILL);
        overlayEffectPaint.setAntiAlias(false);
        overlayEffectPaint.setFilterBitmap(false);
        reticlePaint.setStyle(Paint.Style.STROKE);
        reticlePaint.setStrokeWidth(4f);
        reticlePaint.setColor(Color.rgb(157, 255, 59));

        directSurfaceView = new SurfaceView(context);
        directSurfaceView.getHolder().addCallback(this);
        addView(directSurfaceView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        canvasView = new RenderCanvasView(context);
        addView(canvasView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        prepareAudio();
        updateDirectSurfaceVisibility();
    }

    void setSystemContext(String systemId, String coreName) {
        this.systemId = systemId == null ? "" : systemId.toLowerCase(Locale.ROOT);
        this.coreName = coreName == null ? "" : coreName.toLowerCase(Locale.ROOT);
        core.setScreenConfig(this.systemId, screenLayoutOrdinal, screenQuarterTurns, screenScale);
        core.setDisplayOptions(fillDisplay, integerScaling);
        updateDirectSurfaceVisibility();
    }

    void setGraphicsPresentation(boolean integerScaling, String filterMode) {
        this.integerScaling = integerScaling;
        this.videoFilterMode = filterMode == null ? "none" : filterMode;
        boolean linear = "bilinear_subtle".equals(this.videoFilterMode) || "sharp_bilinear".equals(this.videoFilterMode);
        paint.setFilterBitmap(linear);
        core.setDisplayOptions(fillDisplay, this.integerScaling);
        core.setVideoFilterMode(this.videoFilterMode);
        updateDirectSurfaceVisibility();
        canvasView.postInvalidateOnAnimation();
    }

    void setScreenConfig(int layoutOrdinal, int quarterTurns, float scale) {
        this.screenLayoutOrdinal = Math.max(0, Math.min(7, layoutOrdinal));
        this.screenQuarterTurns = ((quarterTurns % 4) + 4) % 4;
        this.screenScale = Math.max(0.25f, Math.min(1.0f, scale));
        core.setScreenConfig(systemId, this.screenLayoutOrdinal, this.screenQuarterTurns, this.screenScale);
        clearTouchPointer();
        updateDirectSurfaceVisibility();
        canvasView.postInvalidateOnAnimation();
    }

    int getScreenLayoutOrdinal() { return screenLayoutOrdinal; }
    int getScreenQuarterTurns() { return screenQuarterTurns; }
    float getScreenScale() { return screenScale; }

    private boolean isNdsSystem() {
        return "nds".equals(systemId) || "ds".equals(systemId)
            || coreName.contains("skyemu") || coreName.contains("desmume") || coreName.contains("melonds");
    }

    private boolean is3dsSystem() {
        return "3ds".equals(systemId) || "n3ds".equals(systemId)
            || coreName.contains("azahar") || coreName.contains("citra");
    }

    private boolean isCustomSplitLayoutActive() {
        if (screenQuarterTurns != 0 || screenScale < 0.99f) return true;
        if (isNdsSystem()) return true;
        return is3dsSystem() && screenLayoutOrdinal != 0;
    }

    private boolean shouldUseDirectSurface() {
        return !softwareRendererDetected
            && "none".equals(videoFilterMode)
            && !isCustomSplitLayoutActive();
    }

    private void updateDirectSurfaceVisibility() {
        boolean useDirect = shouldUseDirectSurface();
        if (!useDirect) {
            core.setDisplaySurface(null);
            if (directSurfaceView.getVisibility() != View.GONE) {
                directSurfaceView.setVisibility(View.GONE);
            }
        } else {
            if (directSurfaceView.getVisibility() != View.VISIBLE) {
                directSurfaceView.setVisibility(View.VISIBLE);
            }
            if (directSurfaceView.getHolder().getSurface() != null && directSurfaceView.getHolder().getSurface().isValid()) {
                core.setDisplaySurface(directSurfaceView.getHolder().getSurface());
            }
        }
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (shouldUseDirectSurface() && holder != null && holder.getSurface() != null) {
            core.setDisplaySurface(holder.getSurface());
        }
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (shouldUseDirectSurface() && holder != null && holder.getSurface() != null && width > 0 && height > 0) {
            core.setDisplaySurface(holder.getSurface());
        }
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        core.setDisplaySurface(null);
    }

    private void clearTouchPointer() {
        if (touchActive) {
            touchActive = false;
            core.setPointer(0f, 0f, false);
            canvasView.postInvalidateOnAnimation();
        }
    }

    void resumeEmulation() {
        if (running) return;
        running = true;
        if (audioTrack != null && !fastForward) audioTrack.play();
        emulationThread = new Thread(this, "brum-core-loop");
        emulationThread.start();
    }

    void pauseEmulation() {
        running = false;
        for (int p = 0; p < 4; p++) {
            portMasks[p].set(0);
            core.setPortMask(p, 0);
            core.setAnalog(p, 0, 0, 0f);
            core.setAnalog(p, 0, 1, 0f);
            core.setAnalog(p, 1, 0, 0f);
            core.setAnalog(p, 1, 1, 0f);
        }
        clearTouchPointer();
        touchActive = false;
        core.setPointer(0, 0, false);
        if (audioTrack != null) { audioTrack.pause(); audioTrack.flush(); }
        Thread thread = emulationThread;
        if (thread != null && thread != Thread.currentThread()) {
            try { thread.join(3000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        emulationThread = null;
        core.clearAudio();
        core.persist();
    }

    void destroy() {
        pauseEmulation();
        PokedexCaptureListener listener = this.pokedexListener;
        if (listener != null) {
            try {
                String[] finalCaptures = core.flushAndDrainPokedexCaptures();
                if (finalCaptures != null) {
                    for (String cap : finalCaptures) {
                        if (cap != null && !cap.isEmpty()) {
                            listener.onPokedexCaptureJson(cap);
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        synchronized (bitmapLock) {
            if (bitmap != null) {
                bitmap.recycle();
                bitmap = null;
            }
        }
        if (filterTileBitmap != null) {
            filterTileBitmap.recycle();
            filterTileBitmap = null;
        }
        filterShader = null;
        overlayEffectPaint.setShader(null);
        core.setDisplaySurface(null);
        if (audioTrack != null) { audioTrack.release(); audioTrack = null; }
        core.close();
    }

    void setVirtualPadPort(int port) {
        virtualPadPort = (port >= 0 && port < 4) ? port : 0;
    }

    void setPokedexCaptureListener(PokedexCaptureListener listener) {
        this.pokedexListener = listener;
    }

    void setButton(int id, boolean pressed) {
        setPortButton(virtualPadPort, id, pressed);
    }

    void setPortButton(int port, int id, boolean pressed) {
        if (port < 0 || port >= 4 || id < 0 || id >= 20) return;
        int bit = 1 << id;
        AtomicInteger target = portMasks[port];
        while (true) {
            int current = target.get();
            int next = pressed ? current | bit : current & ~bit;
            if (target.compareAndSet(current, next)) {
                core.setPortMask(port, next);
                return;
            }
        }
    }

    void setAnalog(int stick, int axis, float value) {
        core.setAnalog(virtualPadPort, stick, axis, value);
    }

    void setPortAnalog(int port, int stick, int axis, float value) {
        core.setAnalog(port, stick, axis, value);
    }

    void setFastForward(boolean enabled) {
        fastForward = enabled;
        if (audioTrack == null) return;
        if (enabled) { audioTrack.pause(); audioTrack.flush(); core.clearAudio(); }
        else if (running) audioTrack.play();
    }

    boolean isFastForward() { return fastForward; }

    void toggleFillDisplay() {
        fillDisplay = !fillDisplay;
        core.setDisplayOptions(fillDisplay, integerScaling);
        clearTouchPointer();
        canvasView.postInvalidateOnAnimation();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clearTouchPointer();
    }

    void onDisplayConfigurationChanged() {
        clearTouchPointer();
        synchronized (bitmapLock) { displayTarget.setEmpty(); }
        requestLayout();
        canvasView.postInvalidateOnAnimation();
    }

    boolean fillsDisplay() { return fillDisplay; }
    long playedSeconds() { return Math.max(0L, playedNanos / 1_000_000_000L); }

    boolean saveState(String path) {
        boolean wasRunning = running; pauseEmulation();
        boolean saved = core.saveState(path);
        if (wasRunning) resumeEmulation();
        return saved;
    }

    boolean loadState(String path) {
        boolean wasRunning = running; pauseEmulation();
        boolean loaded = core.loadState(path);
        if (audioTrack != null) audioTrack.flush();
        if (wasRunning) resumeEmulation();
        return loaded;
    }

    String diagnosticsJson() {
        try {
            return core.diagnosticsJson();
        } catch (Throwable ignored) {
            return "{}";
        }
    }

    @Override public void run() {
        long nextFrame = System.nanoTime();
        long lastAccounting = System.nanoTime();
        try {
            final long frameDuration = CoreTiming.frameDurationNanos(core.frameRate());
            int pokedexPollCounter = 0;
            int runLoops = 0;
            boolean anyFramePresented = false;
            boolean pspWarned = false;
            while (running) {
                for (int p = 0; p < 4; p++) core.setPortMask(p, portMasks[p].get());
                core.runFrames(fastForward ? 5 : 1, 0);
                ++runLoops;
                if (++pokedexPollCounter >= 15) {
                    pokedexPollCounter = 0;
                    PokedexCaptureListener listener = this.pokedexListener;
                    if (listener != null) {
                        String[] captures = core.drainPokedexCaptures();
                        if (captures != null && captures.length > 0) {
                            for (String cap : captures) {
                                if (cap != null && !cap.isEmpty()) {
                                    final String payload = cap;
                                    post(() -> listener.onPokedexCaptureJson(payload));
                                }
                            }
                        }
                    }
                }
                long dimensions = core.copyFrame(pixels);
                int width = (int) (dimensions >>> 32);
                int height = (int) dimensions;
                if (width > 0 && height > 0) {
                    if ((long) width * height > pixels.length && width <= 4096 && height <= 4096) {
                        pixels = new int[width * height];
                        dimensions = core.copyFrame(pixels);
                        width = (int) (dimensions >>> 32);
                        height = (int) dimensions;
                    }
                    if (width > 0 && height > 0 && (long) width * height <= pixels.length) {
                        anyFramePresented = true;
                        if (shouldUseDirectSurface() && !isCustomSplitLayoutActive() && "none".equals(videoFilterMode)) {
                            // CopyFrame returned non-zero in software mode or while surface was unavailable; check diagnostics lazily via frame path.
                            if (!softwareRendererDetected && directSurfaceView.getHolder().getSurface() != null
                                    && directSurfaceView.getHolder().getSurface().isValid()) {
                                String diag = diagnosticsJson();
                                if (diag.contains("\"hwActive\":false")) {
                                    softwareRendererDetected = true;
                                    post(this::updateDirectSurfaceVisibility);
                                }
                            }
                        }
                        synchronized (bitmapLock) {
                            if (bitmap == null || bitmap.getWidth() != width || bitmap.getHeight() != height) {
                                if (bitmap != null) bitmap.recycle();
                                bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                                bitmap.setHasAlpha(false);
                            }
                            bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
                        }
                        canvasView.postInvalidateOnAnimation();
                    }
                } else {
                    boolean hadBitmap = false;
                    synchronized (bitmapLock) {
                        if (bitmap != null) {
                            bitmap.recycle();
                            bitmap = null;
                            hadBitmap = true;
                        }
                    }
                    if (hadBitmap) {
                        canvasView.postInvalidateOnAnimation();
                    }
                    if (!anyFramePresented && !pspWarned && runLoops >= 120
                            && ("psp".equals(systemId) || coreName.contains("ppsspp"))) {
                        pspWarned = true;
                        android.util.Log.w("BrumCoreView",
                            "PSP 120 frames sem video visivel: " + diagnosticsJson());
                    }
                }
                if (!fastForward && audioTrack != null) {
                    int count;
                    while ((count = core.drainAudio(audioSamples)) > 0) {
                        int written = audioTrack.write(audioSamples, 0, count, AudioTrack.WRITE_BLOCKING);
                        if (written < 0) throw new IllegalStateException("A saída de áudio do Android falhou (código " + written + ").");
                    }
                } else {
                    core.clearAudio();
                }
                long now = System.nanoTime();
                playedNanos += Math.max(0L, Math.min(5_000_000_000L, now - lastAccounting));
                lastAccounting = now;
                if (fastForward) { nextFrame = now; continue; }
                nextFrame += frameDuration;
                if (nextFrame < now - frameDuration * 3) nextFrame = now;
                long remaining;
                while (running && (remaining = nextFrame - System.nanoTime()) > 0) LockSupport.parkNanos(remaining);
            }
        } catch (Throwable error) {
            boolean unexpected = running;
            running = false;
            core.clearAudio();
            String diag = diagnosticsJson();
            android.util.Log.e("BrumCoreView", "Falha em brum-core-loop: " + diag, error);
            String base = error.getMessage() == null ? "O núcleo encontrou uma falha durante a emulação." : error.getMessage();
            String message = (diag != null && diag.length() > 2) ? (base + "\nDiagnóstico: " + diag) : base;
            if (unexpected) post(() -> errorListener.onRuntimeError(message));
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE
                && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            clearTouchPointer();
            return true;
        }
        boolean is3ds = is3dsSystem();
        boolean isNds = isNdsSystem();
        if (isNds || is3ds) {
            float[] hit = core.hitTestScreen(event.getX(), event.getY(), getWidth(), getHeight());
            if (hit.length >= 3 && hit[0] > 0.5f) {
                touchActive = true;
                touchScreenX = event.getX();
                touchScreenY = event.getY();
                core.setPointer(hit[1], hit[2], true);
                canvasView.postInvalidateOnAnimation();
            } else if (action == MotionEvent.ACTION_DOWN || touchActive) {
                clearTouchPointer();
            }
            return true;
        }

        synchronized (bitmapLock) { touchTarget.set(displayTarget); }
        float tw = touchTarget.width();
        float th = touchTarget.height();
        if (tw <= 0f || th <= 0f) {
            clearTouchPointer();
            return true;
        }
        boolean inside = event.getX() >= touchTarget.left && event.getX() <= touchTarget.right
            && event.getY() >= touchTarget.top && event.getY() <= touchTarget.bottom;
        boolean pressed = action == MotionEvent.ACTION_DOWN ? inside : touchActive;
        if (!pressed) {
            clearTouchPointer();
            return true;
        }
        float clampedX = Math.max(touchTarget.left, Math.min(touchTarget.right, event.getX()));
        float clampedY = Math.max(touchTarget.top, Math.min(touchTarget.bottom, event.getY()));
        float x = Math.max(-1f, Math.min(1f, ((clampedX - touchTarget.left) / tw) * 2f - 1f));
        float y = Math.max(-1f, Math.min(1f, ((clampedY - touchTarget.top) / th) * 2f - 1f));
        touchActive = true;
        touchScreenX = clampedX;
        touchScreenY = clampedY;
        core.setPointer(x, y, true);
        canvasView.postInvalidateOnAnimation();
        return true;
    }

    private void ensureFilterShader() {
        String mode = videoFilterMode;
        if (mode.equals(cachedFilterMode)) return;
        cachedFilterMode = mode;
        if (filterTileBitmap != null) {
            filterTileBitmap.recycle();
            filterTileBitmap = null;
        }
        filterShader = null;
        overlayEffectPaint.setShader(null);

        if ("crt_scanlines".equals(mode)) {
            Bitmap tile = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
            int strong = Color.argb(48, 0, 0, 0);
            int soft = Color.argb(24, 0, 0, 0);
            for (int x = 0; x < 4; x++) {
                tile.setPixel(x, 2, strong);
                tile.setPixel(x, 3, soft);
            }
            filterTileBitmap = tile;
            filterShader = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            overlayEffectPaint.setShader(filterShader);
        } else if ("lcd_grid".equals(mode)) {
            Bitmap tile = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
            int grid = Color.argb(34, 0, 0, 0);
            for (int y = 0; y < 4; y++) {
                for (int x = 0; x < 4; x++) {
                    if (x == 3 || y == 3) {
                        tile.setPixel(x, y, grid);
                    }
                }
            }
            filterTileBitmap = tile;
            filterShader = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            overlayEffectPaint.setShader(filterShader);
        }
    }

    private void drawScanlineOrGrid(Canvas canvas, RectF bounds) {
        ensureFilterShader();
        if (filterShader != null && !bounds.isEmpty()) {
            canvas.drawRect(bounds, overlayEffectPaint);
        }
    }

    private final class RenderCanvasView extends View {
        RenderCanvasView(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            pendingFilterRectCount = 0;
            synchronized (bitmapLock) {
                if (bitmap != null) {
                    canvas.drawColor(Color.BLACK);
                    int bw = bitmap.getWidth();
                    int bh = bitmap.getHeight();
                    boolean useManager = isNdsSystem() || is3dsSystem()
                        || screenLayoutOrdinal != 0 || screenQuarterTurns != 0 || screenScale < 0.99f;
                    float[] placements = useManager ? core.placeScreens(getWidth(), getHeight()) : null;
                    if (placements != null && placements.length >= 10) {
                        displayTarget.setEmpty();
                        for (int i = 0; i + 9 < placements.length; i += 10) {
                            float cropX = placements[i];
                            float cropY = placements[i + 1];
                            float cropW = placements[i + 2];
                            float cropH = placements[i + 3];
                            float dstX = placements[i + 4];
                            float dstY = placements[i + 5];
                            float dstW = placements[i + 6];
                            float dstH = placements[i + 7];
                            int qTurns = ((Math.round(placements[i + 8]) % 4) + 4) % 4;

                            int sx0 = Math.max(0, Math.min(bw - 1, Math.round(cropX * bw)));
                            int sy0 = Math.max(0, Math.min(bh - 1, Math.round(cropY * bh)));
                            int sx1 = Math.max(sx0 + 1, Math.min(bw, Math.round((cropX + cropW) * bw)));
                            int sy1 = Math.max(sy0 + 1, Math.min(bh, Math.round((cropY + cropH) * bh)));
                            sourceRect.set(sx0, sy0, sx1, sy1);

                            targetRect.set(dstX, dstY, dstX + dstW, dstY + dstH);
                            if (displayTarget.isEmpty()) displayTarget.set(targetRect);
                            else displayTarget.union(targetRect);

                            if (qTurns == 0) {
                                canvas.drawBitmap(bitmap, sourceRect, targetRect, paint);
                            } else {
                                canvas.save();
                                float cx = dstX + dstW * 0.5f;
                                float cy = dstY + dstH * 0.5f;
                                canvas.translate(cx, cy);
                                canvas.rotate(qTurns * 90f);
                                float uw = (qTurns % 2 == 1) ? dstH : dstW;
                                float uh = (qTurns % 2 == 1) ? dstW : dstH;
                                rotatedRect.set(-uw * 0.5f, -uh * 0.5f, uw * 0.5f, uh * 0.5f);
                                canvas.drawBitmap(bitmap, sourceRect, rotatedRect, paint);
                                canvas.restore();
                            }
                            if (pendingFilterRectCount < pendingFilterRects.length) {
                                pendingFilterRects[pendingFilterRectCount++].set(targetRect);
                            }
                        }
                    } else {
                        float scaleX = getWidth() / (float) bw;
                        float scaleY = getHeight() / (float) bh;
                        float scale = fillDisplay ? Math.max(scaleX, scaleY) : Math.min(scaleX, scaleY);
                        if (!fillDisplay && integerScaling && scale >= 1f) {
                            scale = (float) Math.floor(scale);
                        }
                        float width = bw * scale;
                        float height = bh * scale;
                        sourceRect.set(0, 0, bw, bh);
                        targetRect.set((getWidth() - width) / 2f, (getHeight() - height) / 2f,
                            (getWidth() + width) / 2f, (getHeight() + height) / 2f);
                        displayTarget.set(targetRect);
                        canvas.drawBitmap(bitmap, sourceRect, targetRect, paint);
                        pendingFilterRects[0].set(targetRect);
                        pendingFilterRectCount = 1;
                    }
                }
            }
            for (int i = 0; i < pendingFilterRectCount; i++) {
                drawScanlineOrGrid(canvas, pendingFilterRects[i]);
            }
            if (touchActive) {
                canvas.drawCircle(touchScreenX, touchScreenY, 24f, reticlePaint);
            }
        }
    }

    private void prepareAudio() {
        int reportedRate = core.sampleRate();
        int sampleRate = reportedRate >= 8000 && reportedRate <= 192000 ? reportedRate : 48000;
        int minimum = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) return;
        AudioAttributes attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        AudioFormat format = new AudioFormat.Builder().setSampleRate(sampleRate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
        audioTrack = new AudioTrack(attributes, format, minimum * 2, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
        if (audioTrack.getState() != AudioTrack.STATE_INITIALIZED) { audioTrack.release(); audioTrack = null; }
    }
}
