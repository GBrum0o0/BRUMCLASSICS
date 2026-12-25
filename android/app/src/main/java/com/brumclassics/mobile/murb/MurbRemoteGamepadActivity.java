package com.brumclassics.mobile.murb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.res.Configuration;
import com.brumclassics.mobile.ui.ConfigurationLayout;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.brumclassics.mobile.extensions.KantoPokedexUiHelper;
import com.brumclassics.mobile.extensions.PokedexUniversalEngine;
import com.brumclassics.mobile.extensions.PokedexUniversalStore;
import com.brumclassics.mobile.ui.QrCodeBitmap;
import com.brumclassics.mobile.ui.UiMotion;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MurbRemoteGamepadActivity extends Activity implements MurbRemoteClient.Listener {
    private ConfigurationLayout configurationLayout;
    private String host;
    private int port;
    private String token;
    private String system = "ds";
    private String gameTitle = "";
    private String pcName = "";
    private int playerNumber = 1;
    private String p2Uri = "";

    public static final String ACTION_ACHIEVEMENT_UNLOCKED = "com.brumclassics.mobile.ACHIEVEMENT_UNLOCKED";
    public static volatile boolean activeOnForeground = false;

    private MurbRemoteClient client;
    private RemoteCanvasView canvasView;
    private com.brumclassics.mobile.emulation.BrumAchievementOverlay achievementOverlay;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private boolean activityPaused;
    private final Runnable reconnectRunnable = () -> {
        if (!activityPaused && !isFinishing() && !isDestroyed() && (client == null || !client.isConnected())) {
            startClient();
        }
    };
    private final BroadcastReceiver achievementReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String raw = intent == null ? null : intent.getStringExtra("payload");
            if (raw == null || raw.isEmpty() || achievementOverlay == null) return;
            try {
                org.json.JSONObject json = new org.json.JSONObject(raw);
                com.brumclassics.mobile.emulation.BrumAchievementOverlay.Payload popup =
                    ("pokedex_discovery".equals(json.optString("type")) || json.optJSONObject("discovery") != null)
                        ? com.brumclassics.mobile.emulation.BrumAchievementOverlay.Payload.fromPokedexBridgeEvent(json)
                        : com.brumclassics.mobile.emulation.BrumAchievementOverlay.Payload.fromBridgeEvent(json);
                if (popup != null) achievementOverlay.enqueue(popup);
            } catch (Exception ignored) {}
        }
    };
    private TextView statusPill;
    private TextView modeToggle;
    private TextView scaleToggle;

    private int physicalButtons;
    private int physicalStickX;
    private int physicalStickY;
    private int physicalRStickX;
    private int physicalRStickY;
    private int virtualButtons;
    private boolean virtualTouching;
    private int virtualTouchX;
    private int virtualTouchY;
    private int virtualStickX;
    private int virtualStickY;

    private int fps;
    private int frameCounter;
    private long lastFpsTick;
    private int lastRtt;

    public static Intent intent(Context context, String host, int port, String token, String system) {
        return intent(context, host, port, token, system, "", 1, "");
    }

    public static Intent intent(Context context, String host, int port, String token, String system,
                                String gameTitle, int playerNumber, String p2Uri) {
        Intent intent = new Intent(context, MurbRemoteGamepadActivity.class);
        intent.putExtra("host", host);
        intent.putExtra("port", port);
        intent.putExtra("token", token);
        intent.putExtra("sys", system);
        intent.putExtra("gameTitle", gameTitle == null ? "" : gameTitle);
        intent.putExtra("playerNumber", Math.max(1, Math.min(4, playerNumber)));
        intent.putExtra("p2Uri", p2Uri == null ? "" : p2Uri);
        return intent;
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configurationLayout = new ConfigurationLayout(this);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        UiMotion.configureActivityTransitions(this);
        hideSystemUI();

        host = getIntent().getStringExtra("host");
        port = getIntent().getIntExtra("port", 8089);
        token = getIntent().getStringExtra("token");
        system = MurbRemoteClient.normalizeSystem(getIntent().getStringExtra("sys"));
        gameTitle = getIntent().getStringExtra("gameTitle");
        if (gameTitle == null) gameTitle = "";
        pcName = getIntent().getStringExtra("pcName");
        if (pcName == null) pcName = "";
        playerNumber = Math.max(1, Math.min(4, getIntent().getIntExtra("playerNumber", 1)));
        p2Uri = getIntent().getStringExtra("p2Uri");
        if (p2Uri == null) p2Uri = "";

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(6, 7, 10));

        canvasView = new RemoteCanvasView(this);
        canvasView.setSystem(system);
        canvasView.setListener((buttons, touching, tx, ty, sx, sy) -> {
            virtualButtons = buttons;
            virtualTouching = touching;
            virtualTouchX = tx;
            virtualTouchY = ty;
            virtualStickX = sx;
            virtualStickY = sy;
            dispatchCombinedInput();
        });
        root.addView(canvasView, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));

        TextView exit = pillButton("‹ Sair", false, v -> {
            finish();
            UiMotion.applyFinishTransition(this);
        });
        statusPill = pillButton("", false, null);
        statusPill.setTextColor(Color.rgb(220, 226, 232));

        modeToggle = pillButton("Touch puro", false, v -> {
            canvasView.setShowControls(!canvasView.isShowControls());
            updateControlsToggle();
        });
        scaleToggle = pillButton("Tela cheia", false, v -> {
            canvasView.setFillScreen(!canvasView.isFillScreen());
            scaleToggle.setText(canvasView.isFillScreen() ? ("wiiu".equals(system) ? "16:9" : "4:3") : "Tela cheia");
        });
        TextView reconnect = pillButton("Reconectar", false, v -> startClient());

        bar.addView(exit);
        bar.addView(statusPill, marginStart(dp(8)));
        View spacer = new View(this);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        if (!p2Uri.isEmpty()) {
            TextView p2Button = pillButton("P2 LAN", true, v -> showP2Dialog());
            bar.addView(p2Button, marginStart(dp(6)));
        }
        TextView pokedexButton = pillButton("Pokédex", false, v -> {
            canvasView.resetTouchesAndEmit();
            showPokedexOverlayDialog();
        });
        bar.addView(pokedexButton, marginStart(dp(6)));
        bar.addView(scaleToggle, marginStart(dp(6)));
        bar.addView(modeToggle, marginStart(dp(6)));
        bar.addView(reconnect, marginStart(dp(6)));
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2));

        setContentView(root);
        achievementOverlay = new com.brumclassics.mobile.emulation.BrumAchievementOverlay(this, root);
        updateDualScreenControls();
        updateStatusPill();
        startClient();
    }

    private LinearLayout.LayoutParams marginStart(int px) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
        lp.leftMargin = px;
        return lp;
    }

    private TextView pillButton(String title, boolean accent, View.OnClickListener click) {
        TextView view = new TextView(this);
        view.setText(title);
        view.setTextSize(12);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setTextColor(accent ? Color.BLACK : Color.WHITE);
        int fill = accent ? Color.rgb(157, 255, 59) : Color.argb(215, 22, 26, 33);
        int stroke = accent ? Color.rgb(157, 255, 59) : Color.argb(64, 255, 255, 255);
        int ripple = accent ? Color.argb(65, 9, 10, 12) : Color.argb(48, 157, 255, 59);
        view.setBackground(UiMotion.interactiveBackground(this, fill, 8, stroke, 1, ripple));
        view.setPadding(dp(12), dp(8), dp(12), dp(8));
        if (click != null) {
            view.setFocusable(true);
            UiMotion.attachPressScale(view, () -> UiMotion.areAnimationsEnabled(this));
            view.setOnClickListener(click);
        }
        return view;
    }

    private void startClient() {
        if (client != null) client.disconnect();
        client = new MurbRemoteClient(host, port, token, this);
        client.connect();
        updateStatusPill();
    }

    private void updateDualScreenControls() {
        boolean dual = MurbRemoteClient.supportsDualScreen(system);
        modeToggle.setVisibility(dual ? View.VISIBLE : View.GONE);
        scaleToggle.setVisibility(dual ? View.VISIBLE : View.GONE);
        scaleToggle.setText(canvasView.isFillScreen() ? ("wiiu".equals(system) ? "16:9" : "4:3") : "Tela cheia");
        if (!dual) canvasView.setShowControls(true);
        updateControlsToggle();
    }

    private void updateControlsToggle() {
        boolean show = canvasView.isShowControls();
        modeToggle.setText(show ? "Touch puro" : "Controles");
        modeToggle.setTextColor(show ? Color.WHITE : Color.BLACK);
        int fill = show ? Color.argb(215, 22, 26, 33) : Color.rgb(157, 255, 59);
        int stroke = show ? Color.argb(64, 255, 255, 255) : Color.rgb(157, 255, 59);
        int ripple = show ? Color.argb(48, 157, 255, 59) : Color.argb(65, 9, 10, 12);
        modeToggle.setBackground(UiMotion.interactiveBackground(this, fill, 8, stroke, 1, ripple));
    }

    private void dispatchCombinedInput() {
        if (client == null || !client.isConnected()) return;
        int combined = virtualButtons | physicalButtons;
        int sx = Math.abs(physicalStickX) > Math.abs(virtualStickX) ? physicalStickX : virtualStickX;
        int sy = Math.abs(physicalStickY) > Math.abs(virtualStickY) ? physicalStickY : virtualStickY;
        client.sendInput(combined, virtualTouching, virtualTouchX, virtualTouchY, sx, sy, physicalRStickX, physicalRStickY);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int bit = mapKeyBit(event.getKeyCode());
        if (bit != 0) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) physicalButtons |= bit;
            else if (event.getAction() == KeyEvent.ACTION_UP) physicalButtons &= ~bit;
            dispatchCombinedInput();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                && event.getAction() == MotionEvent.ACTION_MOVE) {
            float hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
            physicalButtons &= ~(MurbRemoteClient.BTN_LEFT | MurbRemoteClient.BTN_RIGHT
                | MurbRemoteClient.BTN_UP | MurbRemoteClient.BTN_DOWN);
            if (hatX < -0.45f) physicalButtons |= MurbRemoteClient.BTN_LEFT;
            if (hatX > 0.45f) physicalButtons |= MurbRemoteClient.BTN_RIGHT;
            if (hatY < -0.45f) physicalButtons |= MurbRemoteClient.BTN_UP;
            if (hatY > 0.45f) physicalButtons |= MurbRemoteClient.BTN_DOWN;

            physicalStickX = Math.round(clamp(event.getAxisValue(MotionEvent.AXIS_X)) * 32767f);
            physicalStickY = Math.round(clamp(event.getAxisValue(MotionEvent.AXIS_Y)) * 32767f);
            physicalRStickX = Math.round(clamp(event.getAxisValue(MotionEvent.AXIS_Z)) * 32767f);
            physicalRStickY = Math.round(clamp(event.getAxisValue(MotionEvent.AXIS_RZ)) * 32767f);
            float l2 = event.getAxisValue(MotionEvent.AXIS_LTRIGGER);
            float r2 = event.getAxisValue(MotionEvent.AXIS_RTRIGGER);
            if (l2 > 0.25f) physicalButtons |= MurbRemoteClient.BTN_L2; else physicalButtons &= ~MurbRemoteClient.BTN_L2;
            if (r2 > 0.25f) physicalButtons |= MurbRemoteClient.BTN_R2; else physicalButtons &= ~MurbRemoteClient.BTN_R2;
            dispatchCombinedInput();
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    private static float clamp(float value) { return Math.max(-1f, Math.min(1f, value)); }

    private static int mapKeyBit(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_B: return MurbRemoteClient.BTN_A;
            case KeyEvent.KEYCODE_BUTTON_A: return MurbRemoteClient.BTN_B;
            case KeyEvent.KEYCODE_BUTTON_Y: return MurbRemoteClient.BTN_X;
            case KeyEvent.KEYCODE_BUTTON_X: return MurbRemoteClient.BTN_Y;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return MurbRemoteClient.BTN_SELECT;
            case KeyEvent.KEYCODE_BUTTON_START: return MurbRemoteClient.BTN_START;
            case KeyEvent.KEYCODE_DPAD_UP: return MurbRemoteClient.BTN_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return MurbRemoteClient.BTN_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return MurbRemoteClient.BTN_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return MurbRemoteClient.BTN_RIGHT;
            case KeyEvent.KEYCODE_BUTTON_L1: return MurbRemoteClient.BTN_L;
            case KeyEvent.KEYCODE_BUTTON_R1: return MurbRemoteClient.BTN_R;
            case KeyEvent.KEYCODE_BUTTON_L2: return MurbRemoteClient.BTN_L2;
            case KeyEvent.KEYCODE_BUTTON_R2: return MurbRemoteClient.BTN_R2;
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return MurbRemoteClient.BTN_L3;
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return MurbRemoteClient.BTN_R3;
            default: return 0;
        }
    }

    @Override public void onConnected() { updateStatusPill(); }

    @Override public void onDisconnected() {
        virtualButtons = 0;
        virtualTouching = false;
        if (canvasView != null) canvasView.resetTouchesAndEmit();
        updateStatusPill();
        if (!activityPaused && !isFinishing() && !isDestroyed()) {
            uiHandler.removeCallbacks(reconnectRunnable);
            uiHandler.postDelayed(reconnectRunnable, 2000);
        }
    }

    @Override public void onVideoFrame(byte[] rgb565Pixels, int width, int height, int sequence) {
        canvasView.updateFrame(rgb565Pixels, width, height);
        frameCounter++;
        long now = System.currentTimeMillis();
        if (now - lastFpsTick >= 1000) {
            fps = frameCounter;
            frameCounter = 0;
            lastFpsTick = now;
            updateStatusPill();
        }
    }

    @Override public void onPingRtt(int rttMs) {
        lastRtt = rttMs;
        updateStatusPill();
    }

    @Override public void onSystemIdentified(String identified) {
        system = identified;
        canvasView.setSystem(system);
        updateDualScreenControls();
        updateStatusPill();
    }

    @Override public void onSessionMetadata(String pc, String title, int player) {
        if (pc != null && !pc.trim().isEmpty()) pcName = pc.trim();
        if (title != null && !title.trim().isEmpty()) gameTitle = title.trim();
        if (player >= 1 && player <= 4) playerNumber = player;
        updateStatusPill();
    }

    @Override public void onError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void showP2Dialog() {
        MurbRemoteClient.PairingTarget target = MurbRemoteClient.parseUri(p2Uri);
        String msg = target != null
            ? "No segundo celular, use o ícone QR Code no topo ou abra Controles → MYbrumCONTROL e leia o QR Code acima (ou conecte manualmente):\n\nIP: " + target.host + "\nPorta: " + target.port + "\nToken: " + target.token + "\n\nLink: " + p2Uri
            : p2Uri;

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(Color.rgb(9, 10, 12));
        container.setPadding(dp(16), dp(16), dp(16), dp(16));

        int qrSize = dp(240);
        FrameLayout whiteSquare = new FrameLayout(this);
        GradientDrawable whiteBg = new GradientDrawable();
        whiteBg.setColor(Color.WHITE);
        whiteBg.setCornerRadius(dp(10));
        whiteSquare.setBackground(whiteBg);
        whiteSquare.setPadding(dp(12), dp(12), dp(12), dp(12));

        ImageView qrImage = new ImageView(this);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setContentDescription("QR Code Jogador 2");
        qrImage.setAlpha(0f);
        whiteSquare.addView(qrImage, new FrameLayout.LayoutParams(qrSize, qrSize));

        TextView qrLoading = new TextView(this);
        qrLoading.setText("Gerando QR Code…");
        qrLoading.setTextColor(Color.rgb(40, 48, 56));
        qrLoading.setTextSize(12);
        qrLoading.setGravity(Gravity.CENTER);
        whiteSquare.addView(qrLoading, new FrameLayout.LayoutParams(qrSize, qrSize, Gravity.CENTER));

        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(-2, -2);
        qrLp.gravity = Gravity.CENTER_HORIZONTAL;
        qrLp.bottomMargin = dp(14);
        container.addView(whiteSquare, qrLp);

        TextView fallbackText = new TextView(this);
        fallbackText.setText(msg);
        fallbackText.setTextColor(Color.rgb(220, 226, 232));
        fallbackText.setTextSize(12);
        fallbackText.setTextIsSelectable(true);
        container.addView(fallbackText, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(9, 10, 12));
        scroll.addView(container);

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Convidar Jogador 2 (Wi-Fi)")
            .setView(scroll)
            .setPositiveButton("Fechar", null)
            .create();
        dialog.setOnDismissListener(d -> hideSystemUI());
        UiMotion.showStyled(dialog, this);

        final String uriSnapshot = p2Uri;
        bgExecutor.execute(() -> {
            Bitmap qrBitmap = null;
            try {
                qrBitmap = QrCodeBitmap.render(uriSnapshot, qrSize);
            } catch (Throwable ignored) {}
            final Bitmap finalQr = qrBitmap;
            uiHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
                if (finalQr != null) {
                    qrLoading.setVisibility(View.GONE);
                    qrImage.setImageBitmap(finalQr);
                    UiMotion.fadeInImage(qrImage, 1f, 160L, () -> UiMotion.areAnimationsEnabled(this));
                } else {
                    whiteSquare.setVisibility(View.GONE);
                }
            });
        });
    }

    private void showPokedexOverlayDialog() {
        float density = getResources().getDisplayMetrics().density;

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(Color.rgb(9, 10, 12));
        container.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackground(KantoPokedexUiHelper.kantoRedBody(dp(10), dp(2)));
        header.setPadding(dp(12), dp(10), dp(12), dp(10));
        header.addView(KantoPokedexUiHelper.kantoOpticalBlueLens(this, 26, density));

        LinearLayout leds = KantoPokedexUiHelper.kantoStatusLeds(this, 8, density);
        LinearLayout.LayoutParams ledsLp = new LinearLayout.LayoutParams(-2, -2);
        ledsLp.leftMargin = dp(10);
        header.addView(leds, ledsLp);

        TextView titleView = new TextView(this);
        titleView.setText("POKÉDEX UNIVERSAL");
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(14);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1f);
        titleLp.leftMargin = dp(12);
        header.addView(titleView, titleLp);

        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(-1, -2);
        headerLp.bottomMargin = dp(10);
        container.addView(header, headerLp);

        LinearLayout bodySlot = new LinearLayout(this);
        bodySlot.setOrientation(LinearLayout.VERTICAL);
        LinearLayout loadingPanel = new LinearLayout(this);
        loadingPanel.setOrientation(LinearLayout.VERTICAL);
        loadingPanel.setBackground(KantoPokedexUiHelper.kantoDarkLcdPanel(dp(10), dp(1)));
        loadingPanel.setPadding(dp(16), dp(16), dp(16), dp(16));
        TextView loadingHint = new TextView(this);
        loadingHint.setText("Carregando Pokédex Universal…");
        loadingHint.setTextColor(Color.rgb(160, 174, 192));
        loadingHint.setTextSize(12);
        loadingPanel.addView(loadingHint);
        bodySlot.addView(loadingPanel, new LinearLayout.LayoutParams(-1, -2));
        container.addView(bodySlot, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setView(container)
            .setPositiveButton("Fechar", null)
            .create();
        dialog.setOnDismissListener(d -> hideSystemUI());
        UiMotion.showStyled(dialog, this);

        bgExecutor.execute(() -> {
            PokedexUniversalStore store = new PokedexUniversalStore(this, "primary");
            boolean enabled = false;
            PokedexUniversalEngine.ProjectedView view = null;
            List<PokedexUniversalEngine.ProjectedEntry> entries = Collections.emptyList();
            try {
                enabled = store.isExtensionEnabled();
                if (enabled) {
                    store.loadFromDisk();
                    view = store.projectView("all");
                    entries = collectRecentDiscoveredEntries(view, 30);
                }
            } catch (Throwable ignored) {}
            final boolean isEnabled = enabled;
            final PokedexUniversalEngine.ProjectedView finalView = view;
            final List<PokedexUniversalEngine.ProjectedEntry> finalEntries = entries;

            uiHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
                bodySlot.removeAllViews();
                if (!isEnabled || finalView == null) {
                    LinearLayout disabledPanel = new LinearLayout(this);
                    disabledPanel.setOrientation(LinearLayout.VERTICAL);
                    disabledPanel.setBackground(KantoPokedexUiHelper.kantoDarkLcdPanel(dp(10), dp(1)));
                    disabledPanel.setPadding(dp(16), dp(16), dp(16), dp(16));

                    TextView disabledTitle = new TextView(this);
                    disabledTitle.setText(isEnabled ? "Falha ao carregar Pokédex" : "Extensão Pokédex desativada");
                    disabledTitle.setTextColor(Color.WHITE);
                    disabledTitle.setTextSize(13);
                    disabledTitle.setTypeface(Typeface.DEFAULT_BOLD);
                    disabledPanel.addView(disabledTitle);

                    TextView disabledHint = new TextView(this);
                    disabledHint.setText(isEnabled
                            ? "Não foi possível ler os dados locais da Pokédex neste momento."
                            : "Ative a Pokédex Universal nas extensões do BRUMCLASSICS+ para visualizar suas capturas durante o jogo.");
                    disabledHint.setTextColor(Color.rgb(160, 174, 192));
                    disabledHint.setTextSize(12);
                    disabledHint.setPadding(0, dp(6), 0, 0);
                    disabledPanel.addView(disabledHint);

                    bodySlot.addView(disabledPanel, new LinearLayout.LayoutParams(-1, -2));
                } else {
                    LinearLayout countersRow = new LinearLayout(this);
                    countersRow.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams normalLp = new LinearLayout.LayoutParams(0, -2, 1f);
                    normalLp.rightMargin = dp(5);
                    LinearLayout.LayoutParams shinyLp = new LinearLayout.LayoutParams(0, -2, 1f);
                    shinyLp.leftMargin = dp(5);

                    countersRow.addView(
                        KantoPokedexUiHelper.kantoCounterBox(
                            this, "NORMAIS", finalView.normalDiscovered + "/" + finalView.pokemonTab.size(), Color.rgb(157, 255, 59), density),
                        normalLp);
                    countersRow.addView(
                        KantoPokedexUiHelper.kantoCounterBox(
                            this, "✦ SHINIES", String.valueOf(finalView.shinyDiscovered), KantoPokedexUiHelper.SHINY_GOLD, density),
                        shinyLp);
                    LinearLayout.LayoutParams countersLp = new LinearLayout.LayoutParams(-1, -2);
                    countersLp.bottomMargin = dp(10);
                    bodySlot.addView(countersRow, countersLp);

                    LinearLayout lcdPanel = new LinearLayout(this);
                    lcdPanel.setOrientation(LinearLayout.VERTICAL);
                    lcdPanel.setBackground(KantoPokedexUiHelper.kantoDarkLcdPanel(dp(10), dp(1)));
                    lcdPanel.setPadding(dp(10), dp(10), dp(10), dp(10));

                    if (finalEntries.isEmpty()) {
                        TextView empty = new TextView(this);
                        empty.setText("Nenhum Pokémon descoberto ainda.");
                        empty.setTextColor(Color.rgb(160, 174, 192));
                        empty.setTextSize(12);
                        empty.setPadding(dp(6), dp(10), dp(6), dp(10));
                        lcdPanel.addView(empty);
                    } else {
                        ScrollView listScroll = new ScrollView(this);
                        LinearLayout rowsCol = new LinearLayout(this);
                        rowsCol.setOrientation(LinearLayout.VERTICAL);
                        for (int i = 0; i < finalEntries.size(); i++) {
                            rowsCol.addView(buildPokedexEntryRow(finalEntries.get(i), i > 0));
                        }
                        listScroll.addView(rowsCol);
                        int listHeight = Math.min(dp(220), Math.max(dp(140), getResources().getDisplayMetrics().heightPixels / 2));
                        lcdPanel.addView(listScroll, new LinearLayout.LayoutParams(-1, listHeight));
                    }
                    bodySlot.addView(lcdPanel, new LinearLayout.LayoutParams(-1, -2));
                }
            });
        });
    }

    private LinearLayout buildPokedexEntryRow(PokedexUniversalEngine.ProjectedEntry entry, boolean addTopMargin) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));

        GradientDrawable rowBg = new GradientDrawable();
        rowBg.setColor(Color.rgb(15, 26, 30));
        rowBg.setCornerRadius(dp(6));
        rowBg.setStroke(dp(1), entry.isShiny ? KantoPokedexUiHelper.SHINY_GOLD : Color.rgb(31, 49, 56));
        row.setBackground(rowBg);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        if (addTopMargin) rowLp.topMargin = dp(6);
        row.setLayoutParams(rowLp);

        int accent = entry.isShiny ? KantoPokedexUiHelper.SHINY_GOLD : Color.rgb(157, 255, 59);

        TextView numView = new TextView(this);
        numView.setText("#" + entry.formattedNumber);
        numView.setTextColor(accent);
        numView.setTextSize(12);
        numView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(dp(48), -2);
        row.addView(numView, numLp);

        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);

        TextView nameView = new TextView(this);
        nameView.setText(entry.name);
        nameView.setTextColor(Color.WHITE);
        nameView.setTextSize(13);
        nameView.setTypeface(Typeface.DEFAULT_BOLD);
        infoCol.addView(nameView);

        String game = entry.capture != null && entry.capture.firstCapturedGame != null ? entry.capture.firstCapturedGame : "";
        String location = entry.capture != null && entry.capture.captureLocation != null ? entry.capture.captureLocation : "";
        String meta = game.isEmpty() ? location : (location.isEmpty() ? game : game + " · " + location);
        if (!meta.isEmpty()) {
            TextView metaView = new TextView(this);
            metaView.setText(meta);
            metaView.setTextColor(Color.rgb(148, 163, 184));
            metaView.setTextSize(10);
            infoCol.addView(metaView);
        }

        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, -2, 1f);
        infoLp.leftMargin = dp(6);
        row.addView(infoCol, infoLp);

        if (entry.isShiny) {
            TextView shinyBadge = new TextView(this);
            shinyBadge.setText("✦");
            shinyBadge.setTextColor(KantoPokedexUiHelper.SHINY_GOLD);
            shinyBadge.setTextSize(14);
            shinyBadge.setTypeface(Typeface.DEFAULT_BOLD);
            shinyBadge.setPadding(dp(8), 0, dp(2), 0);
            row.addView(shinyBadge);
        }

        return row;
    }

    private static List<PokedexUniversalEngine.ProjectedEntry> collectRecentDiscoveredEntries(
            PokedexUniversalEngine.ProjectedView view, int limit) {
        List<PokedexUniversalEngine.ProjectedEntry> discovered = new ArrayList<>();
        if (view != null) {
            for (PokedexUniversalEngine.ProjectedEntry entry : view.pokemonTab) {
                if (entry != null && entry.discovered) {
                    discovered.add(entry);
                }
            }
            for (PokedexUniversalEngine.ProjectedEntry entry : view.shiniesTab) {
                if (entry != null && entry.discovered) {
                    discovered.add(entry);
                }
            }
        }
        Collections.sort(discovered, (a, b) -> {
            String tsA = (a.capture != null && a.capture.capturedAt != null) ? a.capture.capturedAt.trim() : "";
            String tsB = (b.capture != null && b.capture.capturedAt != null) ? b.capture.capturedAt.trim() : "";
            boolean hasA = !tsA.isEmpty();
            boolean hasB = !tsB.isEmpty();
            if (hasA != hasB) {
                return hasA ? -1 : 1;
            }
            if (hasA) {
                Instant instA = parseInstantOrNull(tsA);
                Instant instB = parseInstantOrNull(tsB);
                if (instA != null && instB != null) {
                    int cmp = instB.compareTo(instA);
                    if (cmp != 0) return cmp;
                } else {
                    int cmp = tsB.compareTo(tsA);
                    if (cmp != 0) return cmp;
                }
            }
            int dexCmp = Integer.compare(a.nationalDexNumber, b.nationalDexNumber);
            if (dexCmp != 0) return dexCmp;
            return Boolean.compare(a.isShiny, b.isShiny);
        });
        if (discovered.size() > limit) {
            return new ArrayList<>(discovered.subList(0, limit));
        }
        return discovered;
    }

    private static Instant parseInstantOrNull(String value) {
        try {
            return Instant.parse(value);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void updateStatusPill() {
        boolean online = client != null && client.isConnected();
        String dot = online ? "●" : "○";
        String label = !gameTitle.isEmpty() ? gameTitle : (!pcName.isEmpty() ? pcName : "MURB " + system.toUpperCase(Locale.ROOT) + " · PC");
        String prefix = dot + " P" + playerNumber + " · " + label;
        if (online && MurbRemoteClient.supportsDualScreen(system)) {
            statusPill.setText(String.format(Locale.US, "%s · %d FPS · %d ms", prefix, fps, lastRtt));
        } else if (online) {
            statusPill.setText(String.format(Locale.US, "%s · %d ms", prefix, lastRtt));
        } else {
            statusPill.setText(prefix + " · conectando…");
        }
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (configurationLayout == null) return;
        View root = findViewById(android.R.id.content);
        ConfigurationLayout.cancelTouches(root);
        configurationLayout.reflow(root);
        if (canvasView != null) canvasView.refreshConfiguration();
        if (achievementOverlay != null) achievementOverlay.onHostConfigurationChanged();
        if (root != null) root.requestApplyInsets();
        hideSystemUI();
    }

    @Override protected void onResume() {
        super.onResume();
        activityPaused = false;
        activeOnForeground = true;
        IntentFilter filter = new IntentFilter(ACTION_ACHIEVEMENT_UNLOCKED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(achievementReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(achievementReceiver, filter);
        }
        if (client != null && !client.isConnected()) {
            uiHandler.removeCallbacks(reconnectRunnable);
            uiHandler.postDelayed(reconnectRunnable, 300);
        }
    }

    @Override protected void onPause() {
        activityPaused = true;
        activeOnForeground = false;
        uiHandler.removeCallbacks(reconnectRunnable);
        try { unregisterReceiver(achievementReceiver); } catch (Exception ignored) {}
        physicalButtons = 0;
        physicalStickX = 0;
        physicalStickY = 0;
        physicalRStickX = 0;
        physicalRStickY = 0;
        virtualButtons = 0;
        virtualTouching = false;
        if (canvasView != null) canvasView.resetTouchesAndEmit();
        dispatchCombinedInput();
        super.onPause();
    }

    @Override protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        bgExecutor.shutdownNow();
        if (achievementOverlay != null) {
            achievementOverlay.destroy();
            achievementOverlay = null;
        }
        if (client != null) {
            client.disconnect();
            client = null;
        }
        super.onDestroy();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @SuppressWarnings("deprecation")
    private void hideSystemUI() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            );
        }
    }

    private static final class RemoteCanvasView extends View {
        interface Listener {
            void onInput(int buttons, boolean touching, int touchX, int touchY, int stickX, int stickY);
        }

        private static final class Zone {
            final int bit;
            final String label;
            final RectF rect;
            final boolean circle;
            Zone(int bit, String label, RectF rect, boolean circle) {
                this.bit = bit; this.label = label; this.rect = rect; this.circle = circle;
            }
        }

        private Listener listener;
        private String system = "ds";
        private boolean showControls = true;
        private boolean fillScreen = false;
        private boolean useStick = true;
        private Bitmap frameBitmap;
        private final RectF screenRect = new RectF();
        private final RectF dpadRect = new RectF();
        private final RectF stickRect = new RectF();
        private final RectF modeSwitchRect = new RectF();
        private final List<Zone> zones = new ArrayList<>();
        private final Map<Integer, Integer> buttonPointers = new HashMap<>();
        private int dpadPointer = -1;
        private int dpadMask;
        private int stickPointer = -1;
        private float stickX, stickY;
        private int screenPointer = -1;
        private float normTouchX, normTouchY, rawTouchX, rawTouchY;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bitmapPaint = new Paint();

        RemoteCanvasView(Context context) {
            super(context);
            strokePaint.setStyle(Paint.Style.STROKE);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.CENTER);
            bitmapPaint.setFilterBitmap(true);
        }

        void setListener(Listener listener) { this.listener = listener; }
        boolean isShowControls() { return showControls; }
        boolean isFillScreen() { return fillScreen; }
        void setShowControls(boolean show) { showControls = show; rebuildZones(); invalidate(); emit(); }
        void resetTouchesAndEmit() {
            buttonPointers.clear();
            dpadPointer = -1; dpadMask = 0;
            stickPointer = -1; stickX = 0; stickY = 0;
            screenPointer = -1;
            invalidate();
            emit();
        }
        void setFillScreen(boolean fill) { fillScreen = fill; resetTouchesAndEmit(); rebuildZones(); invalidate(); }
        void setSystem(String sys) { system = sys; resetTouchesAndEmit(); rebuildZones(); invalidate(); }

        void updateFrame(byte[] rgb565Pixels, int width, int height) {
            if (frameBitmap == null || frameBitmap.getWidth() != width || frameBitmap.getHeight() != height) {
                frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565);
            }
            frameBitmap.copyPixelsFromBuffer(ByteBuffer.wrap(rgb565Pixels));
            postInvalidateOnAnimation();
        }

        void refreshConfiguration() {
            resetTouchesAndEmit();
            rebuildZones();
            requestLayout();
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            resetTouchesAndEmit();
            rebuildZones();
        }

        private void rebuildZones() {
            zones.clear();
            dpadRect.setEmpty();
            stickRect.setEmpty();
            modeSwitchRect.setEmpty();
            screenRect.setEmpty();

            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float d = getResources().getDisplayMetrics().density;
            float topPad = 52f * d;

            if (MurbRemoteClient.supportsDualScreen(system)) {
                float horizPad = fillScreen ? 8f * d : 20f * d;
                float availW = Math.max(40f * d, w - horizPad);
                float availH = Math.max(40f * d, h - (fillScreen ? 8f * d : topPad + 10f * d));
                float aspect = "wiiu".equals(system) ? (16f / 9f) : (4f / 3f);
                float sw = Math.min(availW, availH * aspect);
                float sh = sw / aspect;
                float topY = fillScreen ? (h - sh) / 2f : topPad + (availH - sh) / 2f;
                screenRect.set((w - sw) / 2f, topY, (w + sw) / 2f, topY + sh);
            }

            if (!showControls) return;

            boolean analog = MurbRemoteClient.hasAnalogStick(system);
            float cx = 96f * d, cy = h - 98f * d;
            if (analog && useStick) stickRect.set(cx - 64f * d, cy - 64f * d, cx + 64f * d, cy + 64f * d);
            else dpadRect.set(cx - 68f * d, cy - 68f * d, cx + 68f * d, cy + 68f * d);
            if (analog) modeSwitchRect.set(cx - 34f * d, cy - 106f * d, cx + 34f * d, cy - 78f * d);

            boolean xbox = "gamepad".equals(system);
            zones.add(new Zone(MurbRemoteClient.BTN_L, xbox ? "LB" : "L", new RectF(16f * d, 56f * d, 84f * d, 96f * d), false));
            zones.add(new Zone(MurbRemoteClient.BTN_R, xbox ? "RB" : "R", new RectF(w - 84f * d, 56f * d, w - 16f * d, 96f * d), false));
            if (analog) {
                zones.add(new Zone(MurbRemoteClient.BTN_L2, xbox ? "LT" : "L2", new RectF(92f * d, 56f * d, 152f * d, 96f * d), false));
                zones.add(new Zone(MurbRemoteClient.BTN_R2, xbox ? "RT" : "R2", new RectF(w - 152f * d, 56f * d, w - 92f * d, 96f * d), false));
            }
            if (!screenRect.isEmpty()) {
                zones.add(new Zone(MurbRemoteClient.BTN_SELECT, xbox ? "BACK" : "SELECT", new RectF(16f * d, 104f * d, 92f * d, 140f * d), false));
                zones.add(new Zone(MurbRemoteClient.BTN_START, "START", new RectF(w - 92f * d, 104f * d, w - 16f * d, 140f * d), false));
            } else {
                zones.add(new Zone(MurbRemoteClient.BTN_SELECT, xbox ? "BACK" : "SELECT", new RectF(w / 2f - 84f * d, h - 46f * d, w / 2f - 6f * d, h - 12f * d), false));
                zones.add(new Zone(MurbRemoteClient.BTN_START, "START", new RectF(w / 2f + 6f * d, h - 46f * d, w / 2f + 84f * d, h - 12f * d), false));
            }

            float rx = w - 104f * d, ry = h - 98f * d;
            float r = 27f * d, dist = 50f * d;
            boolean ps = "ps1".equals(system) || "ps2".equals(system) || "psp".equals(system);
            zones.add(new Zone(MurbRemoteClient.BTN_X, ps ? "△" : (xbox ? "Y" : "X"), new RectF(rx - r, ry - dist - r, rx + r, ry - dist + r), true));
            zones.add(new Zone(MurbRemoteClient.BTN_B, ps ? "×" : (xbox ? "A" : "B"), new RectF(rx - r, ry + dist - r, rx + r, ry + dist + r), true));
            zones.add(new Zone(MurbRemoteClient.BTN_Y, ps ? "□" : (xbox ? "X" : "Y"), new RectF(rx - dist - r, ry - r, rx - dist + r, ry + r), true));
            zones.add(new Zone(MurbRemoteClient.BTN_A, ps ? "○" : (xbox ? "B" : "A"), new RectF(rx + dist - r, ry - r, rx + dist + r, ry + r), true));
        }

        @Override protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            if (!screenRect.isEmpty()) {
                fillPaint.setColor(Color.rgb(16, 19, 24));
                canvas.drawRect(screenRect, fillPaint);
                if (frameBitmap != null) {
                    canvas.drawBitmap(frameBitmap, null, screenRect, bitmapPaint);
                } else {
                    textPaint.setTextSize(12f * d);
                    textPaint.setColor(Color.rgb(140, 148, 160));
                    canvas.drawText("AGUARDANDO 2ª TELA DO PC", screenRect.centerX(), screenRect.centerY(), textPaint);
                }
                strokePaint.setColor(Color.argb(55, 255, 255, 255));
                strokePaint.setStrokeWidth(1.5f * d);
                canvas.drawRect(screenRect, strokePaint);
                if (screenPointer >= 0) {
                    strokePaint.setColor(Color.rgb(157, 255, 59));
                    strokePaint.setStrokeWidth(2.5f * d);
                    canvas.drawCircle(rawTouchX, rawTouchY, 16f * d, strokePaint);
                }
            }

            if (!showControls) return;

            if (!dpadRect.isEmpty()) {
                fillPaint.setColor(Color.argb(205, 20, 23, 29));
                canvas.drawOval(dpadRect, fillPaint);
                strokePaint.setColor(Color.argb(75, 255, 255, 255));
                strokePaint.setStrokeWidth(1.5f * d);
                canvas.drawOval(dpadRect, strokePaint);
                textPaint.setTextSize(17f * d);
                drawArrow(canvas, MurbRemoteClient.BTN_UP, "▲", dpadRect.centerX(), dpadRect.top + 26f * d);
                drawArrow(canvas, MurbRemoteClient.BTN_DOWN, "▼", dpadRect.centerX(), dpadRect.bottom - 18f * d);
                drawArrow(canvas, MurbRemoteClient.BTN_LEFT, "◀", dpadRect.left + 22f * d, dpadRect.centerY() + 6f * d);
                drawArrow(canvas, MurbRemoteClient.BTN_RIGHT, "▶", dpadRect.right - 22f * d, dpadRect.centerY() + 6f * d);
            }

            if (!stickRect.isEmpty()) {
                fillPaint.setColor(Color.argb(205, 20, 23, 29));
                canvas.drawOval(stickRect, fillPaint);
                strokePaint.setColor(Color.argb(75, 255, 255, 255));
                strokePaint.setStrokeWidth(1.5f * d);
                canvas.drawOval(stickRect, strokePaint);
                float radius = stickRect.width() / 2f - 22f * d;
                fillPaint.setColor(Color.argb(235, 157, 255, 59));
                canvas.drawCircle(stickRect.centerX() + stickX * radius, stickRect.centerY() + stickY * radius, 21f * d, fillPaint);
            }

            if (!modeSwitchRect.isEmpty()) {
                drawButton(canvas, modeSwitchRect, useStick ? "D-PAD" : "STICK", false, false, 9f * d, d);
            }

            int held = 0;
            for (Integer bit : buttonPointers.values()) held |= bit;
            for (Zone z : zones) {
                drawButton(canvas, z.rect, z.label, (held & z.bit) != 0, z.circle, 12f * d, d);
            }
        }

        private void drawArrow(Canvas canvas, int bit, String symbol, float x, float y) {
            textPaint.setColor((dpadMask & bit) != 0 ? Color.rgb(157, 255, 59) : Color.WHITE);
            canvas.drawText(symbol, x, y, textPaint);
        }

        private void drawButton(Canvas canvas, RectF rect, String label, boolean on, boolean circle, float radius, float d) {
            fillPaint.setColor(on ? Color.rgb(157, 255, 59) : Color.argb(205, 22, 26, 33));
            strokePaint.setColor(on ? Color.WHITE : Color.argb(55, 255, 255, 255));
            strokePaint.setStrokeWidth(1f * d);
            if (circle) {
                canvas.drawOval(rect, fillPaint);
                canvas.drawOval(rect, strokePaint);
            } else {
                canvas.drawRoundRect(rect, radius, radius, fillPaint);
                canvas.drawRoundRect(rect, radius, radius, strokePaint);
            }
            textPaint.setTextSize((label.length() > 2 ? 10f : 15f) * d);
            textPaint.setColor(on ? Color.BLACK : Color.WHITE);
            canvas.drawText(label, rect.centerX(), rect.centerY() + (textPaint.getTextSize() * 0.34f), textPaint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            int idx = event.getActionIndex();
            int pid = event.getPointerId(idx);

            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                float x = event.getX(idx), y = event.getY(idx);
                if (showControls && !modeSwitchRect.isEmpty() && modeSwitchRect.contains(x, y)) {
                    useStick = !useStick;
                    dpadPointer = -1; dpadMask = 0;
                    stickPointer = -1; stickX = 0; stickY = 0;
                    rebuildZones(); invalidate(); emit();
                    return true;
                }
                if (showControls) {
                    for (Zone z : zones) {
                        if (hit(z.rect, x, y)) {
                            buttonPointers.put(pid, z.bit);
                            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                            invalidate(); emit();
                            return true;
                        }
                    }
                    if (!dpadRect.isEmpty() && hit(dpadRect, x, y)) {
                        dpadPointer = pid;
                        updateDPad(x, y);
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        invalidate(); emit();
                        return true;
                    }
                    if (!stickRect.isEmpty() && hit(stickRect, x, y)) {
                        stickPointer = pid;
                        updateStick(x, y);
                        invalidate(); emit();
                        return true;
                    }
                }
                if (!screenRect.isEmpty() && screenRect.contains(x, y)) {
                    screenPointer = pid;
                    updateScreen(x, y);
                    invalidate(); emit();
                }
            } else if (action == MotionEvent.ACTION_MOVE) {
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int id = event.getPointerId(i);
                    float x = event.getX(i), y = event.getY(i);
                    if (id == dpadPointer) updateDPad(x, y);
                    else if (id == stickPointer) updateStick(x, y);
                    else if (id == screenPointer) updateScreen(x, y);
                    else if (buttonPointers.containsKey(id)) {
                        boolean found = false;
                        for (Zone z : zones) {
                            if (hit(z.rect, x, y)) { buttonPointers.put(id, z.bit); found = true; break; }
                        }
                        if (!found) buttonPointers.remove(id);
                    }
                }
                invalidate(); emit();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL) {
                if (action == MotionEvent.ACTION_CANCEL) {
                    buttonPointers.clear();
                    dpadPointer = -1; dpadMask = 0;
                    stickPointer = -1; stickX = 0; stickY = 0;
                    screenPointer = -1;
                } else {
                    buttonPointers.remove(pid);
                    if (pid == dpadPointer) { dpadPointer = -1; dpadMask = 0; }
                    if (pid == stickPointer) { stickPointer = -1; stickX = 0; stickY = 0; }
                    if (pid == screenPointer) screenPointer = -1;
                }
                invalidate(); emit();
            }
            return true;
        }

        private boolean hit(RectF r, float x, float y) {
            float pad = 8f * getResources().getDisplayMetrics().density;
            return x >= r.left - pad && x <= r.right + pad && y >= r.top - pad && y <= r.bottom + pad;
        }

        private void updateDPad(float x, float y) {
            float dx = x - dpadRect.centerX(), dy = y - dpadRect.centerY();
            float t = (dpadRect.width() / 2f) * 0.22f;
            int mask = 0;
            if (dx < -t) mask |= MurbRemoteClient.BTN_LEFT;
            if (dx > t) mask |= MurbRemoteClient.BTN_RIGHT;
            if (dy < -t) mask |= MurbRemoteClient.BTN_UP;
            if (dy > t) mask |= MurbRemoteClient.BTN_DOWN;
            dpadMask = mask;
        }

        private void updateStick(float x, float y) {
            float radius = Math.max(1f, stickRect.width() / 2f - 20f * getResources().getDisplayMetrics().density);
            float dx = (x - stickRect.centerX()) / radius, dy = (y - stickRect.centerY()) / radius;
            float mag = (float) Math.hypot(dx, dy);
            stickX = mag > 1f ? dx / mag : dx;
            stickY = mag > 1f ? dy / mag : dy;
        }

        private void updateScreen(float x, float y) {
            float cx = Math.max(screenRect.left, Math.min(screenRect.right, x));
            float cy = Math.max(screenRect.top, Math.min(screenRect.bottom, y));
            normTouchX = Math.max(0f, Math.min(1f, (cx - screenRect.left) / Math.max(1f, screenRect.width())));
            normTouchY = Math.max(0f, Math.min(1f, (cy - screenRect.top) / Math.max(1f, screenRect.height())));
            rawTouchX = cx; rawTouchY = cy;
        }

        private void emit() {
            if (listener == null) return;
            int mask = dpadMask;
            for (Integer bit : buttonPointers.values()) mask |= bit;
            boolean threeDS = "3ds".equals(MurbRemoteClient.normalizeSystem(system));
            int tx = screenPointer < 0 ? 0 : Math.round(normTouchX * (threeDS ? 319f : 255f));
            int ty = screenPointer < 0 ? 0 : Math.round(normTouchY * (threeDS ? 239f : 191f));
            listener.onInput(mask, screenPointer >= 0, tx, ty,
                Math.round(stickX * 32767f), Math.round(stickY * 32767f));
        }
    }
}
