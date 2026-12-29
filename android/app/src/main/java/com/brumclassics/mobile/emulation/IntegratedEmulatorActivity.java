package com.brumclassics.mobile.emulation;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
import com.brumclassics.mobile.ui.ConfigurationLayout;
import com.brumclassics.mobile.ui.UiMotion;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.StateSet;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class IntegratedEmulatorActivity extends Activity {
    private ConfigurationLayout configurationLayout;
    private boolean saveSyncSessionRegistered;
    public static final String RESULT_GAME_ID = "gameId";
    public static final String RESULT_ELAPSED_SECONDS = "elapsedSeconds";
    public static final String RESULT_RA_GAME_ID = "raGameId";
    private static final int ACCENT = Color.rgb(157, 255, 59);
    private static final int[] CONTROLLER_KEYS = {
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_SELECT,
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_A,
        KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
        KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR
    };

    private IntegratedEmulatorLaunch launch;
    private BrumCoreView emulatorView;
    private BrumAchievementOverlay achievementOverlay;
    private TextView statusBanner;
    private ParcelFileDescriptor romDescriptor;
    private boolean closing;
    private final List<View> padOverlayViews = new ArrayList<>();
    private VirtualDPadView dpadView;
    private VirtualAnalogView analogView;
    private VirtualAnalogView rightAnalogView;
    private ImageButton brumMenuButton;
    private Button padModeButton;
    private boolean manualControlsHidden;
    private boolean autoHideWithController;
    private boolean currentIntegerScaling;
    private String currentVideoFilterMode = "none";
    private boolean virtualHapticsEnabled = true;
    private boolean useAnalogStick;
    private boolean isPspSimultaneous;
    private int virtualPadPort;
    private volatile int activeRaGameId;
    private volatile String activeRaState = "";
    private volatile String activeRaTitle = "";
    private volatile String activeRaHash = "";
    private volatile int activeRaUnlocked;
    private volatile int activeRaTotal;
    private final List<Integer> physicalDeviceIds = new ArrayList<>();
    private final InputManager.InputDeviceListener inputListener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int deviceId) { syncControllerOverlay(true); }
        @Override public void onInputDeviceChanged(int deviceId) { syncControllerOverlay(false); }
        @Override public void onInputDeviceRemoved(int deviceId) { syncControllerOverlay(true); }
    };

    public static Intent intent(Context context, IntegratedEmulatorLaunch launch) {
        return intent(context, launch, 0);
    }

    public static Intent intent(Context context, IntegratedEmulatorLaunch launch, int virtualPadPort) {
        Intent intent = new Intent(context, IntegratedEmulatorActivity.class);
        intent.putExtra("gameId", launch.gameId); intent.putExtra("title", launch.title);
        intent.putExtra("canonicalGameId", launch.canonicalGameId); intent.putExtra("systemId", launch.systemId);
        intent.putExtra("contentSha256", launch.contentSha256); intent.putExtra("coreId", launch.coreId);
        intent.putExtra("coreDisplayName", launch.coreDisplayName); intent.putExtra("coreVersion", launch.coreVersion);
        intent.putExtra("coreLibraryName", launch.coreLibraryName);
        intent.putExtra("raGameId", launch.retroAchievementsGameId);
        intent.putExtra("virtualPadPort", Math.max(0, Math.min(3, virtualPadPort)));
        intent.putExtra("romFile", launch.romFile == null ? "" : launch.romFile.getAbsolutePath()); intent.putExtra("romUri", launch.romUri); intent.putExtra("saveFile", launch.saveFile.getAbsolutePath());
        intent.putExtra("manifestFile", launch.manifestFile.getAbsolutePath()); intent.putExtra("systemDirectory", launch.systemDirectory.getAbsolutePath());
        return intent;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        configurationLayout = new ConfigurationLayout(this);
        saveSyncSessionRegistered = NativePspSaveTransfer.emulatorStarted();
        if (!saveSyncSessionRegistered) {
            Toast.makeText(this, "Aguarde a transferência de saves PSP terminar.", Toast.LENGTH_LONG).show();
            finish(); return;
        }
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        UiMotion.configureActivityTransitions(this);
        hideSystemUI();
        launch = readLaunch(getIntent());
        activeRaGameId = launch.retroAchievementsGameId;
        try {
            String corePath = getApplicationInfo().nativeLibraryDir + "/" + launch.coreLibraryName;
            if (!new File(corePath).isFile()) throw new IllegalStateException("O núcleo " + launch.coreDisplayName + " não está presente nesta instalação.");
            String romPath;
            if (launch.romFile != null) {
                romPath = launch.romFile.getAbsolutePath();
            } else {
                romDescriptor = getContentResolver().openFileDescriptor(android.net.Uri.parse(launch.romUri), "r");
                if (romDescriptor == null) throw new IllegalStateException("O Android não liberou o arquivo do jogo.");
                romPath = "/proc/self/fd/" + romDescriptor.getFd();
            }
            boolean pspTexturePackActive = getIntent() != null && getIntent().getBooleanExtra("pspTexturePackActive", false);
            if (!pspTexturePackActive && "psp".equalsIgnoreCase(launch.systemId) && launch.romFile != null) {
                try {
                    pspTexturePackActive = PspTexturePackManager.forAppFilesDir(getFilesDir()).status(launch.romFile).active;
                } catch (Throwable ignored) {}
            }
            GraphicsResolutionPack.ResolvedConfig graphicsConfig =
                GraphicsResolutionPack.resolveForDevice(this, launch.systemId, pspTexturePackActive);
            currentIntegerScaling = graphicsConfig.integerScalingEnabled;
            currentVideoFilterMode = graphicsConfig.videoFilterMode == null ? "none" : graphicsConfig.videoFilterMode;
            BrumCoreBridge bridge = new BrumCoreBridge(corePath, romPath, launch, graphicsConfig.coreVariables);
            emulatorView = new BrumCoreView(this, bridge, this::showRuntimeFailure);
            emulatorView.setSystemContext(launch.systemId, launch.coreLibraryName);
            emulatorView.setGraphicsPresentation(currentIntegerScaling, currentVideoFilterMode);
            virtualPadPort = Math.max(0, Math.min(3, getIntent().getIntExtra("virtualPadPort", 0)));
            emulatorView.setVirtualPadPort(virtualPadPort);
            com.brumclassics.mobile.extensions.PokedexUniversalStore localPokedexStore =
                new com.brumclassics.mobile.extensions.PokedexUniversalStore(this, "primary");
            emulatorView.setPokedexCaptureListener(rawJson -> {
                if (!localPokedexStore.isExtensionEnabled()) return;
                try {
                    org.json.JSONObject ev = com.brumclassics.mobile.extensions.PokedexCapturePayload.parse(rawJson);
                    int dex = ev.optInt("nationalDexNumber", 0);
                    if (dex < 1 || dex > 809) return;
                    boolean isShiny = ev.optBoolean("isShiny", "shiny".equalsIgnoreCase(ev.optString("category", "")));
                    String loc = ev.optString("captureLocation", "Localização desconhecida");
                    com.brumclassics.mobile.extensions.PokedexUniversalEngine.RecordOutcome outcome =
                        localPokedexStore.recordCapture(
                            dex,
                            isShiny,
                            launch != null && launch.title != null && !launch.title.isEmpty() ? launch.title : ev.optString("gameTitle", "Jogo Pokémon"),
                            launch != null && launch.canonicalGameId != null ? launch.canonicalGameId : "",
                            launch != null && launch.systemId != null ? launch.systemId : "gba",
                            null,
                            loc
                        );
                    if (!closing && outcome != null && outcome.recorded && outcome.notification != null && achievementOverlay != null) {
                        BrumAchievementOverlay.Payload popup =
                            BrumAchievementOverlay.Payload.fromPokedexNotification(outcome.notification);
                        if (popup != null) achievementOverlay.enqueue(popup);
                    }
                } catch (Exception ignored) {}
            });
            SharedPreferences prefs = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE);
            virtualHapticsEnabled = prefs.getBoolean("virtual_haptics", true);
            autoHideWithController = prefs.getBoolean("auto_hide_pad_with_controller", false);
            boolean stretchDisplay = !graphicsConfig.preserveAspectRatio
                || GraphicsResolutionRules.SCALE_STRETCH.equals(graphicsConfig.scaleMode)
                || prefs.getBoolean("default_fill_display", false);
            if (stretchDisplay && !emulatorView.fillsDisplay()) emulatorView.toggleFillDisplay();
            setContentView(buildInterface());
            syncControllerOverlay(false);
            configureRetroAchievementsRuntime(bridge);
        } catch (Throwable error) {
            showFailure(error.getMessage() == null ? "O BRUM Core não conseguiu abrir este jogo." : error.getMessage());
        }
    }

    private boolean isMissing3dsKeys() {
        if (launch == null || !"3ds".equalsIgnoreCase(launch.systemId)) return false;
        String lowerName = (launch.romFile != null ? launch.romFile.getName() : "").toLowerCase(Locale.ROOT);
        if (lowerName.endsWith(".3dsx")) return false;
        File sysRoot = launch.systemDirectory;
        File azaharSysdata = new File(new File(sysRoot, "Azahar"), "sysdata");
        return !new File(azaharSysdata, "aes_keys.txt").isFile() && !new File(sysRoot, "aes_keys.txt").isFile();
    }

    private void updateStatusBanner(String rawText) {
        if (statusBanner == null) return;
        String text = rawText == null ? "" : rawText;
        statusBanner.setText(text);
        statusBanner.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void configureRetroAchievementsRuntime(BrumCoreBridge bridge) {
        if (bridge == null || launch == null) return;
        final boolean missing3dsKeys = isMissing3dsKeys();
        int consoleId = RetroAchievementsConsole.idForSystem(launch.systemId);
        if (consoleId <= 0) {
            updateStatusBanner(BrumAchievementModel.formatStatusBanner(launch.coreDisplayName, launch.systemId, launch.retroAchievementsGameId, "unsupported", missing3dsKeys));
            return;
        }
        com.brumclassics.mobile.classics.SecureSecretStore secrets = new com.brumclassics.mobile.classics.SecureSecretStore(this);
        String raUser = secrets.get("ra_username");
        String raToken = secrets.get("ra_runtime_token");
        if (raUser == null || raUser.trim().isEmpty() || raToken == null || raToken.trim().isEmpty()) {
            return;
        }
        bridge.configureRetroAchievements(consoleId, raUser.trim(), raToken.trim(), new BrumCoreBridge.RetroAchievementsListener() {
            @Override public void onAchievementConfirmed(String eventId, int gameId, int achievementId, String title, String description, int points, String badgeUrl) {
                if (gameId > 0) activeRaGameId = gameId;
                runOnUiThread(() -> {
                    if (closing || achievementOverlay == null) return;
                    achievementOverlay.enqueue(new BrumAchievementOverlay.Payload(
                        eventId, String.valueOf(achievementId), title, description, points, badgeUrl
                    ));
                });
            }

            @Override public void onStatusChanged(String state, String message) {
                onStatusChanged(state, message, activeRaGameId, activeRaTitle, activeRaHash, activeRaUnlocked, activeRaTotal);
            }

            @Override public void onStatusChanged(String state, String message, int gameId, String gameTitle, String hash, int unlockedCount, int totalAchievements) {
                if (gameId > 0) activeRaGameId = gameId;
                activeRaState = state == null ? "" : state;
                if (gameTitle != null && !gameTitle.isEmpty()) activeRaTitle = gameTitle;
                if (hash != null && !hash.isEmpty()) activeRaHash = hash;
                activeRaUnlocked = unlockedCount;
                activeRaTotal = totalAchievements;
                runOnUiThread(() -> {
                    if (closing || statusBanner == null) return;
                    updateStatusBanner(BrumAchievementModel.formatStatusBanner(
                        launch.coreDisplayName, launch.systemId, activeRaGameId, state, missing3dsKeys, unlockedCount, totalAchievements
                    ));
                });
            }
        });
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (configurationLayout == null) return;
        View root = findViewById(android.R.id.content);
        ConfigurationLayout.cancelTouches(root);
        if (dpadView != null) dpadView.cancelGesture();
        if (analogView != null) analogView.cancelGesture();
        if (rightAnalogView != null) rightAnalogView.cancelGesture();
        configurationLayout.reflow(root);
        if (emulatorView != null) emulatorView.onDisplayConfigurationChanged();
        if (achievementOverlay != null) achievementOverlay.onHostConfigurationChanged();
        if (root != null) root.requestApplyInsets();
        hideSystemUI();
    }

    @Override protected void onResume() {
        super.onResume(); hideSystemUI();
        if (!saveSyncSessionRegistered) return;
        getSystemService(InputManager.class).registerInputDeviceListener(inputListener, new Handler(Looper.getMainLooper()));
        syncControllerOverlay(false);
        if (emulatorView != null) emulatorView.resumeEmulation();
    }

    @Override protected void onPause() {
        getSystemService(InputManager.class).unregisterInputDeviceListener(inputListener);
        if (emulatorView != null) {
            emulatorView.pauseEmulation();
            try { SaveManifestStore.update(this, launch); } catch (Exception ignored) {}
        }
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (achievementOverlay != null) achievementOverlay.destroy();
        if (emulatorView != null) emulatorView.destroy();
        if (romDescriptor != null) { try { romDescriptor.close(); } catch (Exception ignored) {} romDescriptor = null; }
        if (saveSyncSessionRegistered) { NativePspSaveTransfer.emulatorStopped(); saveSyncSessionRegistered = false; }
        super.onDestroy();
    }

    @Override public void onBackPressed() { if (launch == null) finish(); else closeEmulator(); }

    private int resolvePhysicalPort(int deviceId) {
        if (deviceId <= 0) return 0;
        int idx = physicalDeviceIds.indexOf(deviceId);
        if (idx < 0) {
            physicalDeviceIds.add(deviceId);
            idx = physicalDeviceIds.size() - 1;
        }
        return Math.max(0, Math.min(3, idx));
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (emulatorView != null) {
            int port = resolvePhysicalPort(event.getDeviceId());
            for (int id = 0; id < CONTROLLER_KEYS.length; id++) if (event.getKeyCode() == CONTROLLER_KEYS[id]) {
                emulatorView.setPortButton(port, id, event.getAction() == KeyEvent.ACTION_DOWN);
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (emulatorView != null && (event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && event.getAction() == MotionEvent.ACTION_MOVE) {
            int port = resolvePhysicalPort(event.getDeviceId());
            float x = axis(event, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_X);
            float y = axis(event, MotionEvent.AXIS_HAT_Y, MotionEvent.AXIS_Y);
            emulatorView.setPortButton(port, 6, x < -0.45f); emulatorView.setPortButton(port, 7, x > 0.45f);
            emulatorView.setPortButton(port, 4, y < -0.45f); emulatorView.setPortButton(port, 5, y > 0.45f);
            emulatorView.setPortAnalog(port, 0, 0, clampAxis(event.getAxisValue(MotionEvent.AXIS_X)));
            emulatorView.setPortAnalog(port, 0, 1, clampAxis(event.getAxisValue(MotionEvent.AXIS_Y)));
            emulatorView.setPortAnalog(port, 1, 0, clampAxis(event.getAxisValue(MotionEvent.AXIS_Z)));
            emulatorView.setPortAnalog(port, 1, 1, clampAxis(event.getAxisValue(MotionEvent.AXIS_RZ)));
            emulatorView.setPortButton(port, 12, event.getAxisValue(MotionEvent.AXIS_LTRIGGER) > 0.25f);
            emulatorView.setPortButton(port, 13, event.getAxisValue(MotionEvent.AXIS_RTRIGGER) > 0.25f);
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    private static float clampAxis(float value) {
        return Math.abs(value) < 0.08f ? 0f : Math.max(-1f, Math.min(1f, value));
    }

    private FrameLayout buildInterface() {
        padOverlayViews.clear();
        FrameLayout root = new FrameLayout(this); root.setBackgroundColor(Color.BLACK);
        root.setClipChildren(false);
        root.addView(emulatorView, new FrameLayout.LayoutParams(-1, -1));

        brumMenuButton = new ImageButton(this);
        brumMenuButton.setImageResource(com.brumclassics.mobile.R.drawable.ic_launcher);
        brumMenuButton.setScaleType(ImageView.ScaleType.FIT_CENTER);
        brumMenuButton.setPadding(dp(7), dp(7), dp(7), dp(7));
        brumMenuButton.setAlpha(0.50f);
        StateListDrawable menuBg = new StateListDrawable();
        GradientDrawable menuPressed = new GradientDrawable();
        menuPressed.setShape(GradientDrawable.OVAL);
        menuPressed.setColor(Color.argb(215, 28, 36, 24));
        menuPressed.setStroke(dp(2), ACCENT);
        menuBg.addState(new int[]{android.R.attr.state_pressed}, menuPressed);
        menuBg.addState(new int[]{android.R.attr.state_focused}, menuPressed);
        GradientDrawable menuDefault = new GradientDrawable();
        menuDefault.setShape(GradientDrawable.OVAL);
        menuDefault.setColor(Color.argb(170, 14, 16, 20));
        menuDefault.setStroke(dp(1), Color.argb(72, 255, 255, 255));
        menuBg.addState(StateSet.WILD_CARD, menuDefault);
        brumMenuButton.setBackground(menuBg);
        brumMenuButton.setContentDescription("Menu rápido BRUMCLASSICS+");
        brumMenuButton.setOnClickListener(v -> showBrumQuickMenu());
        FrameLayout.LayoutParams menuParams = frame(46, 46, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        menuParams.topMargin = dp(8);
        root.addView(brumMenuButton, menuParams);

        String rawSys = launch.systemId == null ? "" : launch.systemId.toLowerCase(Locale.ROOT);
        String sys = normalizeControlSystemId(rawSys);
        int[] profile = BrumCoreBridge.virtualControlProfile(sys);
        boolean hasProfile = profile.length >= 7 && profile[0] != 0;
        int faceOrdinal = hasProfile ? profile[1] : 2;
        boolean hasLeftStick = hasProfile && profile[2] != 0;
        boolean hasRightStick = hasProfile && profile[3] != 0;
        boolean hasSelect = !hasProfile || profile[4] != 0;
        boolean hasShoulders = !hasProfile || profile[5] != 0;
        boolean hasTriggers = hasProfile && profile[6] != 0;

        isPspSimultaneous = "psp".equals(sys);
        useAnalogStick = hasLeftStick;
        analogView = null;
        rightAnalogView = null;
        padModeButton = null;

        dpadView = new VirtualDPadView(this);
        if (isPspSimultaneous) {
            FrameLayout.LayoutParams dpadParams = frame(136, 136, Gravity.BOTTOM | Gravity.START);
            dpadParams.setMargins(dp(20), 0, 0, dp(172));
            root.addView(dpadView, dpadParams);
            padOverlayViews.add(dpadView);

            analogView = new VirtualAnalogView(this, 0);
            FrameLayout.LayoutParams stickParams = frame(136, 136, Gravity.BOTTOM | Gravity.START);
            stickParams.setMargins(dp(20), 0, 0, dp(20));
            root.addView(analogView, stickParams);
            padOverlayViews.add(analogView);
        } else {
            FrameLayout.LayoutParams dpadParams = frame(152, 152, Gravity.BOTTOM | Gravity.START);
            dpadParams.setMargins(dp(20), 0, 0, dp(20));
            root.addView(dpadView, dpadParams);
            padOverlayViews.add(dpadView);

            if (hasLeftStick) {
                analogView = new VirtualAnalogView(this, 0);
                FrameLayout.LayoutParams stickParams = frame(152, 152, Gravity.BOTTOM | Gravity.START);
                stickParams.setMargins(dp(20), 0, 0, dp(20));
                root.addView(analogView, stickParams);
                padOverlayViews.add(analogView);

                padModeButton = control("D-PAD");
                padModeButton.setOnClickListener(v -> toggleAnalogPadMode());
                FrameLayout.LayoutParams modeParams = frame(72, 34, Gravity.BOTTOM | Gravity.START);
                modeParams.setMargins(dp(20), 0, 0, dp(180));
                root.addView(padModeButton, modeParams);
                padOverlayViews.add(padModeButton);
                updateAnalogPadVisibility(false);
            }
        }

        if (hasRightStick) {
            rightAnalogView = new VirtualAnalogView(this, 1);
            FrameLayout.LayoutParams rStickParams = frame(116, 116, Gravity.BOTTOM | Gravity.END);
            rStickParams.setMargins(0, 0, dp(196), dp(22));
            root.addView(rightAnalogView, rStickParams);
            padOverlayViews.add(rightAnalogView);
        }

        buildActionButtonsForSystem(root, sys, faceOrdinal, hasSelect, hasShoulders, hasTriggers);

        String bannerText = BrumAchievementModel.formatStatusBanner(
            launch.coreDisplayName, launch.systemId, activeRaGameId, "", isMissing3dsKeys()
        );
        statusBanner = label(bannerText, 9, ACCENT, true);
        statusBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams statusParams = frame(280, 28, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL); statusParams.bottomMargin = dp(65); root.addView(statusBanner, statusParams);
        achievementOverlay = new BrumAchievementOverlay(this, root);
        applyVirtualControlsStyle();
        return root;
    }

    private static String normalizeControlSystemId(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if ("snes".equals(s) || "smc".equals(s) || "super nintendo".equals(s)) return "sfc";
        if ("genesis".equals(s) || "megadrive".equals(s) || "mega drive".equals(s)) return "md";
        if ("ps1".equals(s) || "psone".equals(s) || "playstation".equals(s)) return "psx";
        if ("a2600".equals(s) || "atari".equals(s)) return "atari2600";
        if ("gc".equals(s) || "ngc".equals(s)) return "gamecube";
        if ("cso".equals(s)) return "psp";
        if ("n3ds".equals(s)) return "3ds";
        if ("ds".equals(s)) return "nds";
        if ("fbneo".equals(s) || "mame".equals(s)) return "arcade";
        return s;
    }

    private void buildActionButtonsForSystem(
            FrameLayout root,
            String sys,
            int faceOrdinal,
            boolean hasSelect,
            boolean hasShoulders,
            boolean hasTriggers) {
        if (faceOrdinal == 0) {
            // one (Atari 2600)
            addPadButton(root, "FIRE", 0, Gravity.BOTTOM | Gravity.END, 72, 64);
        } else if (faceOrdinal == 1) {
            // two (GB, GBC, GBA, NES, PCE, SMS, GG)
            boolean sms = "sms".equals(sys) || "gg".equals(sys);
            boolean pce = "pce".equals(sys);
            addPadButton(root, pce ? "II" : sms ? "1" : "B", 0, Gravity.BOTTOM | Gravity.END, 118, 56);
            addPadButton(root, pce ? "I" : sms ? "2" : "A", 8, Gravity.BOTTOM | Gravity.END, 34, 88);
        } else if (faceOrdinal == 6) {
            // neoGeo
            addPadButton(root, "A", 0, Gravity.BOTTOM | Gravity.END, 198, 42);
            addPadButton(root, "B", 8, Gravity.BOTTOM | Gravity.END, 138, 42);
            addPadButton(root, "C", 1, Gravity.BOTTOM | Gravity.END, 78, 42);
            addPadButton(root, "D", 9, Gravity.BOTTOM | Gravity.END, 18, 42);
        } else if (faceOrdinal == 7) {
            // wonderSwan
            addPadButton(root, "Y▲", 13, Gravity.BOTTOM | Gravity.END, 96, 152);
            addPadButton(root, "Y◀", 10, Gravity.BOTTOM | Gravity.END, 152, 98);
            addPadButton(root, "Y▶", 11, Gravity.BOTTOM | Gravity.END, 40, 98);
            addPadButton(root, "Y▼", 12, Gravity.BOTTOM | Gravity.END, 96, 44);
            addPadButton(root, "B", 0, Gravity.BOTTOM | Gravity.END, 152, 24);
            addPadButton(root, "A", 8, Gravity.BOTTOM | Gravity.END, 40, 24);
        } else if (faceOrdinal == 4) {
            // segaSix (MD, Sega CD, 32X, Saturn: X=Y(1), Y=X(9), Z=L(10), A=B(0), B=A(8), C=R(11))
            addPadButton(root, "X", 1, Gravity.BOTTOM | Gravity.END, 154, 110);
            addPadButton(root, "Y", 9, Gravity.BOTTOM | Gravity.END, 94, 122);
            addPadButton(root, "Z", 10, Gravity.BOTTOM | Gravity.END, 34, 134);
            addPadButton(root, "A", 0, Gravity.BOTTOM | Gravity.END, 154, 42);
            addPadButton(root, "B", 8, Gravity.BOTTOM | Gravity.END, 94, 54);
            addPadButton(root, "C", 11, Gravity.BOTTOM | Gravity.END, 34, 66);
        } else if (faceOrdinal == 8) {
            // arcadeSix (MAME 2016)
            addPadButton(root, "1", 1, Gravity.BOTTOM | Gravity.END, 154, 114);
            addPadButton(root, "2", 9, Gravity.BOTTOM | Gravity.END, 94, 114);
            addPadButton(root, "3", 10, Gravity.BOTTOM | Gravity.END, 34, 114);
            addPadButton(root, "4", 0, Gravity.BOTTOM | Gravity.END, 154, 46);
            addPadButton(root, "5", 8, Gravity.BOTTOM | Gravity.END, 94, 46);
            addPadButton(root, "6", 11, Gravity.BOTTOM | Gravity.END, 34, 46);
        } else if (faceOrdinal == 5) {
            // n64 (C-buttons map via N64Input.hpp on bits 16..19)
            addPadButton(root, "A", 0, Gravity.BOTTOM | Gravity.END, 148, 34);
            addPadButton(root, "B", 8, Gravity.BOTTOM | Gravity.END, 198, 92);
            addPadButton(root, "C▲", 16, Gravity.BOTTOM | Gravity.END, 74, 148);
            addPadButton(root, "C◀", 18, Gravity.BOTTOM | Gravity.END, 118, 104);
            addPadButton(root, "C▶", 19, Gravity.BOTTOM | Gravity.END, 30, 104);
            addPadButton(root, "C▼", 17, Gravity.BOTTOM | Gravity.END, 74, 60);
        } else {
            // four / sony
            boolean ps = faceOrdinal == 3;
            boolean gc = "gamecube".equals(sys);
            addPadButton(root, ps ? "×" : gc ? "A" : "B", 0, Gravity.BOTTOM | Gravity.END, 126, 36);
            addPadButton(root, ps ? "○" : gc ? "B" : "A", 8, Gravity.BOTTOM | Gravity.END, 34, 86);
            addPadButton(root, ps ? "□" : "Y", 1, Gravity.BOTTOM | Gravity.END, 144, 104);
            addPadButton(root, ps ? "△" : "X", 9, Gravity.BOTTOM | Gravity.END, 80, 146);
        }

        if ("saturn".equals(sys)) {
            addShoulderButton(root, "L", 12, Gravity.TOP | Gravity.START, 16);
            addShoulderButton(root, "R", 13, Gravity.TOP | Gravity.END, 16);
        } else if ("dreamcast".equals(sys) || "gamecube".equals(sys)) {
            boolean dc = "dreamcast".equals(sys);
            addShoulderButton(root, dc ? "LT" : "L", 12, Gravity.TOP | Gravity.START, 16);
            addShoulderButton(root, dc ? "RT" : "R", 13, Gravity.TOP | Gravity.END, 16);
            if (!dc) {
                addShoulderButton(root, "Z", 11, Gravity.TOP | Gravity.END, 92);
            }
        } else {
            if (hasShoulders) {
                boolean ps = "ps2".equals(sys);
                addShoulderButton(root, ps ? "L1" : "L", 10, Gravity.TOP | Gravity.START, 16);
                addShoulderButton(root, ps ? "R1" : "R", 11, Gravity.TOP | Gravity.END, 16);
            }
            if (hasTriggers || "n64".equals(sys)) {
                boolean n3ds = "3ds".equals(sys);
                boolean n64 = "n64".equals(sys);
                addShoulderButton(root, n64 ? "Z" : n3ds ? "ZL" : "L2", 12, Gravity.TOP | Gravity.START, 92);
                if (!n64) {
                    addShoulderButton(root, n3ds ? "ZR" : "R2", 13, Gravity.TOP | Gravity.END, 92);
                }
            }
        }

        if (hasSelect) {
            String selectLabel = (faceOrdinal == 7) ? "GIRAR" : (faceOrdinal == 4) ? "MODE" : (faceOrdinal == 8) ? "COIN" : "SELECT";
            Button select = gameButton(selectLabel, 2);
            FrameLayout.LayoutParams selectParams = frame(82, 40, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            selectParams.setMargins(0, 0, dp(47), dp(18));
            root.addView(select, selectParams);
            padOverlayViews.add(select);
        }
        Button start = gameButton("START", 3);
        FrameLayout.LayoutParams startParams = frame(82, 40, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        startParams.setMargins(hasSelect ? dp(47) : 0, 0, 0, dp(18));
        root.addView(start, startParams);
        padOverlayViews.add(start);
    }

    private void toggleAnalogPadMode() {
        useAnalogStick = !useAnalogStick;
        if (emulatorView != null) {
            emulatorView.setAnalog(0, 0, 0f);
            emulatorView.setAnalog(0, 1, 0f);
            for (int bit = 4; bit <= 7; bit++) emulatorView.setButton(bit, false);
        }
        if (padModeButton != null) padModeButton.setText(useAnalogStick ? "D-PAD" : "STICK");
        syncControllerOverlay(false);
    }

    private boolean hasPhysicalController() {
        InputManager manager = getSystemService(InputManager.class);
        if (manager == null) return false;
        physicalDeviceIds.clear();
        for (int id : manager.getInputDeviceIds()) {
            InputDevice device = manager.getInputDevice(id);
            if (device == null || device.isVirtual()) continue;
            if (Build.VERSION.SDK_INT >= 27 && !device.isEnabled()) continue;
            if (device.supportsSource(InputDevice.SOURCE_GAMEPAD) || device.supportsSource(InputDevice.SOURCE_JOYSTICK)) {
                physicalDeviceIds.add(id);
            }
        }
        return !physicalDeviceIds.isEmpty();
    }

    private void updateAnalogPadVisibility(boolean hidden) {
        if (isPspSimultaneous) {
            if (dpadView != null) dpadView.setVisibility(hidden ? View.GONE : View.VISIBLE);
            if (analogView != null) analogView.setVisibility(hidden ? View.GONE : View.VISIBLE);
            return;
        }
        if (analogView == null) {
            if (dpadView != null) dpadView.setVisibility(hidden ? View.GONE : View.VISIBLE);
            return;
        }
        analogView.setVisibility(!hidden && useAnalogStick ? View.VISIBLE : View.GONE);
        if (dpadView != null) dpadView.setVisibility(!hidden && !useAnalogStick ? View.VISIBLE : View.GONE);
        if (padModeButton != null) padModeButton.setVisibility(hidden ? View.GONE : View.VISIBLE);
    }

    private void syncControllerOverlay(boolean notify) {
        boolean hasPhysical = hasPhysicalController();
        boolean hidden = manualControlsHidden || (autoHideWithController && hasPhysical);
        for (View view : padOverlayViews) {
            view.setVisibility(hidden ? View.GONE : View.VISIBLE);
        }
        updateAnalogPadVisibility(hidden);
        applyVirtualControlsStyle();
        if (hidden && emulatorView != null) {
            for (int id = 0; id < 20; id++) emulatorView.setButton(id, false);
            emulatorView.setAnalog(0, 0, 0f);
            emulatorView.setAnalog(0, 1, 0f);
            emulatorView.setAnalog(1, 0, 0f);
            emulatorView.setAnalog(1, 1, 0f);
        }
        if (notify) {
            Toast.makeText(this, hasPhysical ? "Controle físico conectado." : "Controle desconectado · modo tátil ativo.", Toast.LENGTH_SHORT).show();
        }
    }

    private void applyVirtualControlsStyle() {
        SharedPreferences prefs = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE);
        float alpha = Math.max(0.25f, Math.min(1.0f, prefs.getFloat("virtual_pad_opacity", 0.78f)));
        float scale = Math.max(0.80f, Math.min(1.25f, prefs.getFloat("virtual_pad_scale", 1.0f)));
        for (View view : padOverlayViews) {
            view.setAlpha(alpha);
            view.setScaleX(scale);
            view.setScaleY(scale);
        }
    }

    private void showBrumQuickMenu() {
        if (closing || emulatorView == null) return;
        emulatorView.pauseEmulation();
        final boolean[] keepPaused = {false};
        final List<String> titles = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        titles.add(manualControlsHidden ? "Mostrar controles na tela" : "Ocultar controles na tela");
        actions.add(() -> {
            manualControlsHidden = !manualControlsHidden;
            syncControllerOverlay(false);
        });

        if (analogView != null && !isPspSimultaneous) {
            titles.add(useAnalogStick ? "Controle esquerdo: Alternar para D-Pad" : "Controle esquerdo: Alternar para Analógico");
            actions.add(this::toggleAnalogPadMode);
        }

        titles.add("Ajuste de controles (opacidade e tamanho)");
        actions.add(() -> {
            keepPaused[0] = true;
            showControlsAdjustmentDialog();
        });

        titles.add("Estados rápidos (Slots)");
        actions.add(() -> {
            keepPaused[0] = true;
            showStateMenu();
        });

        titles.add("Dimensão e layout das telas");
        actions.add(() -> {
            keepPaused[0] = true;
            showScreenLayoutDialog();
        });

        titles.add("Gráficos e filtros (ao vivo)");
        actions.add(() -> {
            keepPaused[0] = true;
            showVideoFilterDialog();
        });

        titles.add(emulatorView.isFastForward() ? "Avanço rápido (5×): Desativar" : "Avanço rápido (5×): Ativar");
        actions.add(() -> {
            boolean next = !emulatorView.isFastForward();
            emulatorView.setFastForward(next);
            Toast.makeText(this, next ? "Avanço rápido 5× ativado." : "Avanço rápido desativado.", Toast.LENGTH_SHORT).show();
        });

        titles.add("Diagnóstico da sessão");
        actions.add(() -> {
            keepPaused[0] = true;
            showSessionDiagnosticsDialog();
        });

        titles.add("Sair do jogo");
        actions.add(() -> {
            keepPaused[0] = true;
            closeEmulator();
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(launch != null && launch.title != null && !launch.title.isEmpty() ? launch.title : "BRUMCLASSICS+")
            .setItems(titles.toArray(new String[0]), (d, which) -> {
                if (which >= 0 && which < actions.size()) {
                    actions.get(which).run();
                }
            })
            .setNegativeButton("Voltar ao jogo", null)
            .create();
        dialog.setOnDismissListener(d -> {
            hideSystemUI();
            if (!keepPaused[0] && !closing && emulatorView != null) {
                emulatorView.resumeEmulation();
            }
        });
        UiMotion.showStyled(dialog, this);
    }

    private void showControlsAdjustmentDialog() {
        SharedPreferences prefs = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE);
        final String[] options = {
            "Opacidade 25% (bem discreta)",
            "Opacidade 45% (equilibrada)",
            "Opacidade 70%",
            "Opacidade 90%",
            "Tamanho compacto (85%)",
            "Tamanho padrão (100%)",
            "Tamanho ampliado (115%)"
        };
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("AJUSTE DE CONTROLES")
            .setItems(options, (d, which) -> {
                SharedPreferences.Editor editor = prefs.edit();
                if (which == 0) editor.putFloat("virtual_pad_opacity", 0.25f);
                else if (which == 1) editor.putFloat("virtual_pad_opacity", 0.45f);
                else if (which == 2) editor.putFloat("virtual_pad_opacity", 0.70f);
                else if (which == 3) editor.putFloat("virtual_pad_opacity", 0.90f);
                else if (which == 4) editor.putFloat("virtual_pad_scale", 0.85f);
                else if (which == 5) editor.putFloat("virtual_pad_scale", 1.00f);
                else if (which == 6) editor.putFloat("virtual_pad_scale", 1.15f);
                editor.apply();
                applyVirtualControlsStyle();
                Toast.makeText(this, "Ajuste aplicado: " + options[which], Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Voltar", null)
            .create();
        dialog.setOnDismissListener(d -> {
            hideSystemUI();
            if (!closing && emulatorView != null) emulatorView.resumeEmulation();
        });
        UiMotion.showStyled(dialog, this);
    }

    private void showVideoFilterDialog() {
        final String[] labels = {
            "Original (Pixel nítido)",
            "Sharp Bilinear (Nitidez equilibrada)",
            "Bilinear sutil (Suave)",
            "CAS Sharpen (Realce fino)",
            "Edge Upscale 2×",
            "Scanlines CRT",
            "Grade LCD portátil"
        };
        final String[] modes = {
            "none", "sharp_bilinear", "bilinear_subtle", "cas_sharpen", "edge_upscale_2x", "crt_scanlines", "lcd_grid"
        };
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(currentVideoFilterMode)) {
                labels[i] = "✓ " + labels[i];
            }
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("GRÁFICOS E FILTROS (AO VIVO)")
            .setItems(labels, (d, which) -> {
                if (which >= 0 && which < modes.length && emulatorView != null) {
                    currentVideoFilterMode = modes[which];
                    emulatorView.setGraphicsPresentation(currentIntegerScaling, currentVideoFilterMode);
                    Toast.makeText(this, "Filtro: " + labels[which].replace("✓ ", ""), Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("Voltar", null)
            .create();
        dialog.setOnDismissListener(d -> {
            hideSystemUI();
            if (!closing && emulatorView != null) emulatorView.resumeEmulation();
        });
        UiMotion.showStyled(dialog, this);
    }

    private void showScreenLayoutDialog() {
        if (emulatorView == null) return;
        String sys = normalizeControlSystemId(launch != null ? launch.systemId : "");
        boolean dualScreen = "nds".equals(sys) || "3ds".equals(sys);
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        labels.add(emulatorView.fillsDisplay()
            ? "Modo de tela: Mostrar imagem inteira"
            : "Modo de tela: Preencher tela");
        actions.add(() -> emulatorView.toggleFillDisplay());

        if (dualScreen) {
            final String[] layoutNames = {
                "Layout duplo: Vertical",
                "Layout duplo: Vertical invertido",
                "Layout duplo: Horizontal",
                "Layout duplo: Horizontal invertido",
                "Layout duplo: Tela principal em foco",
                "Layout duplo: Tela secundária em foco",
                "Layout duplo: Somente tela principal",
                "Layout duplo: Somente tela secundária"
            };
            int curLayout = emulatorView.getScreenLayoutOrdinal();
            for (int i = 0; i < layoutNames.length; i++) {
                final int ord = i;
                labels.add((i == curLayout ? "✓ " : "") + layoutNames[i]);
                actions.add(() -> emulatorView.setScreenConfig(ord, emulatorView.getScreenQuarterTurns(), emulatorView.getScreenScale()));
            }
        }

        int curTurns = emulatorView.getScreenQuarterTurns();
        labels.add("Girar tela 90° (atual: " + (curTurns * 90) + "°)");
        actions.add(() -> emulatorView.setScreenConfig(emulatorView.getScreenLayoutOrdinal(), (curTurns + 1) % 4, emulatorView.getScreenScale()));

        float curScale = emulatorView.getScreenScale();
        labels.add((curScale >= 0.99f ? "✓ " : "") + "Escala das telas: 100%");
        actions.add(() -> emulatorView.setScreenConfig(emulatorView.getScreenLayoutOrdinal(), emulatorView.getScreenQuarterTurns(), 1.0f));
        labels.add((curScale >= 0.89f && curScale < 0.99f ? "✓ " : "") + "Escala das telas: 90%");
        actions.add(() -> emulatorView.setScreenConfig(emulatorView.getScreenLayoutOrdinal(), emulatorView.getScreenQuarterTurns(), 0.90f));
        labels.add((curScale < 0.89f ? "✓ " : "") + "Escala das telas: 75%");
        actions.add(() -> emulatorView.setScreenConfig(emulatorView.getScreenLayoutOrdinal(), emulatorView.getScreenQuarterTurns(), 0.75f));

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("DIMENSÃO E LAYOUT DAS TELAS")
            .setItems(labels.toArray(new String[0]), (d, which) -> {
                if (which >= 0 && which < actions.size()) actions.get(which).run();
            })
            .setNegativeButton("Voltar", null)
            .create();
        dialog.setOnDismissListener(d -> {
            hideSystemUI();
            if (!closing && emulatorView != null) emulatorView.resumeEmulation();
        });
        UiMotion.showStyled(dialog, this);
    }

    private void showSessionDiagnosticsDialog() {
        String diag = emulatorView == null ? "{}" : emulatorView.diagnosticsJson();
        if (diag == null || diag.isEmpty()) diag = "{}";
        StringBuilder raInfo = new StringBuilder();
        raInfo.append("\nRA Estado: ").append(activeRaState.isEmpty() ? "aguardando" : activeRaState);
        if (activeRaGameId > 0) raInfo.append("\nRA Game ID: ").append(activeRaGameId);
        if (!activeRaTitle.isEmpty()) raInfo.append("\nRA Título: ").append(activeRaTitle);
        if (!activeRaHash.isEmpty()) raInfo.append("\nRA Hash: ").append(activeRaHash);
        if (activeRaTotal > 0) raInfo.append("\nRA Conquistas: ").append(activeRaUnlocked).append("/").append(activeRaTotal);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("DIAGNÓSTICO DA SESSÃO")
            .setMessage("Núcleo: " + (launch != null ? launch.coreDisplayName : "") +
                "\nSistema: " + (launch != null ? launch.systemId : "") +
                raInfo +
                "\n\n" + diag)
            .setPositiveButton("Fechar", null)
            .create();
        dialog.setOnDismissListener(d -> {
            hideSystemUI();
            if (!closing && emulatorView != null) emulatorView.resumeEmulation();
        });
        UiMotion.showStyled(dialog, this);
    }

    private void showStateMenu() {
        String[] choices = new String[6];
        for (int slot = 1; slot <= 3; slot++) {
            File state = launch.quickStateFile(slot);
            choices[(slot - 1) * 2] = "Salvar no slot " + slot;
            choices[(slot - 1) * 2 + 1] = "Carregar slot " + slot + (QuickStateStore.isCompatible(launch, slot, state) ? "" : " (vazio ou incompatível)");
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("ESTADOS RÁPIDOS")
            .setMessage("O save normal continua separado. Escolha um dos três slots locais.")
            .setItems(choices, (d, which) -> {
                int slot = which / 2 + 1;
                if ((which & 1) == 0) saveQuickState(slot); else loadQuickState(slot);
            })
            .setNegativeButton("Cancelar", null)
            .create();
        dialog.setOnDismissListener(d -> {
            hideSystemUI();
            if (!closing && emulatorView != null) emulatorView.resumeEmulation();
        });
        UiMotion.showStyled(dialog, this);
    }

    private void saveQuickState(int slot) {
        File state = launch.quickStateFile(slot);
        if (!emulatorView.saveState(state.getAbsolutePath())) {
            Toast.makeText(this, "Não foi possível salvar o slot.", Toast.LENGTH_SHORT).show();
            return;
        }
        try { QuickStateStore.update(launch, slot, state); }
        catch (Exception error) {
            state.delete(); new File(state.getAbsolutePath() + ".json").delete();
            Toast.makeText(this, "Não foi possível concluir o slot.", Toast.LENGTH_SHORT).show(); return;
        }
        Toast.makeText(this, "Slot " + slot + " salvo.", Toast.LENGTH_SHORT).show();
    }

    private void loadQuickState(int slot) {
        File state = launch.quickStateFile(slot);
        if (!QuickStateStore.isCompatible(launch, slot, state)) { Toast.makeText(this, "O slot está vazio ou é incompatível.", Toast.LENGTH_SHORT).show(); return; }
        if (!emulatorView.loadState(state.getAbsolutePath())) { Toast.makeText(this, "Estado incompatível ou corrompido.", Toast.LENGTH_SHORT).show(); return; }
        Toast.makeText(this, "Slot " + slot + " carregado.", Toast.LENGTH_SHORT).show();
    }

    private void addPadButton(FrameLayout root, String text, int id, int gravity, int horizontal, int bottom) {
        Button button = gameButton(text, id);
        FrameLayout.LayoutParams params = frame(58, 58, gravity); params.setMargins(dp(horizontal), 0, dp(horizontal), dp(bottom)); root.addView(button, params);
        padOverlayViews.add(button);
    }

    private void addShoulderButton(FrameLayout root, String text, int id, int gravity, int horizontal) {
        Button button = gameButton(text, id);
        FrameLayout.LayoutParams params = frame(68, 42, gravity); params.setMargins(dp(horizontal), dp(66), dp(horizontal), 0); root.addView(button, params);
        padOverlayViews.add(button);
    }

    private Button gameButton(String text, int id) {
        Button button = control(text); button.setTextSize(text.length() > 2 ? 9 : 20); button.setAlpha(.76f);
        button.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                emulatorView.setButton(id, true);
                view.setPressed(true);
                if (virtualHapticsEnabled) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) { emulatorView.setButton(id, false); view.setPressed(false); return true; }
            return true;
        });
        return button;
    }

    private Button control(String value) {
        Button button = new Button(this); button.setText(value); button.setTextColor(Color.WHITE); button.setTextSize(10); button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setAllCaps(false); button.setStateListAnimator(null); button.setPadding(dp(8), 0, dp(8), 0); button.setBackground(controlBackground(false)); return button;
    }

    private Drawable controlBackground(boolean active) {
        if (active) {
            GradientDrawable drawable = new GradientDrawable();
            drawable.setCornerRadius(dp(22));
            drawable.setColor(ACCENT);
            drawable.setStroke(dp(1), ACCENT);
            return drawable;
        }
        StateListDrawable states = new StateListDrawable();
        GradientDrawable pressed = new GradientDrawable();
        pressed.setCornerRadius(dp(22));
        pressed.setColor(Color.argb(115, 157, 255, 59));
        pressed.setStroke(dp(2), ACCENT);
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{android.R.attr.state_focused}, pressed);

        GradientDrawable normal = new GradientDrawable();
        normal.setCornerRadius(dp(22));
        normal.setColor(Color.argb(188, 19, 21, 25));
        normal.setStroke(dp(1), Color.argb(80, 255, 255, 255));
        states.addState(StateSet.WILD_CARD, normal);
        return states;
    }

    @Override public void finish() {
        super.finish();
        UiMotion.applyFinishTransition(this);
    }

    private void closeEmulator() {
        if (closing) return; closing = true;
        if (emulatorView != null) {
            emulatorView.pauseEmulation();
            try { SaveManifestStore.update(this, launch); } catch (Exception ignored) {}
        }
        Intent result = new Intent(); result.putExtra(RESULT_GAME_ID, launch.gameId);
        result.putExtra(RESULT_ELAPSED_SECONDS, emulatorView == null ? 0L : emulatorView.playedSeconds());
        result.putExtra(RESULT_RA_GAME_ID, activeRaGameId);
        setResult(RESULT_OK, result); finish();
    }

    private void showFailure(String message) {
        LinearLayout page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setGravity(Gravity.CENTER); page.setPadding(dp(30), dp(30), dp(30), dp(30)); page.setBackgroundColor(Color.BLACK);
        page.addView(label("NÃO FOI POSSÍVEL INICIAR", 20, Color.WHITE, true)); TextView detail = label(message, 13, Color.LTGRAY, false); detail.setGravity(Gravity.CENTER); page.addView(detail, new LinearLayout.LayoutParams(-1, dp(90)));
        Button back = control("VOLTAR"); back.setTextColor(Color.BLACK); back.setBackground(controlBackground(true)); back.setOnClickListener(v -> closeEmulator()); page.addView(back, new LinearLayout.LayoutParams(dp(280), dp(54)));
        setContentView(page);
    }

    private void showRuntimeFailure(String message) {
        if (isFinishing() || isDestroyed()) return;
        String detail = message == null ? "" : message;
        if (emulatorView != null && !detail.contains("Diagnóstico:")) {
            String diag = emulatorView.diagnosticsJson();
            if (diag != null && diag.length() > 2 && !"{}".equals(diag)) {
                String snippet = diag.length() > 280 ? diag.substring(0, 280) + "..." : diag;
                detail = detail + "\n\nDiagnóstico: " + snippet;
            }
        }
        UiMotion.showStyled(new AlertDialog.Builder(this)
            .setTitle("O JOGO FOI INTERROMPIDO")
            .setMessage(detail + "\n\nO BRUM Core manteve esta tela aberta para mostrar a causa, em vez de fechar silenciosamente.")
            .setCancelable(false)
            .setPositiveButton("Voltar", (dialog, which) -> closeEmulator())
            .create(), this);
    }

    private IntegratedEmulatorLaunch readLaunch(Intent intent) {
        return new IntegratedEmulatorLaunch(intent.getStringExtra("gameId"), intent.getStringExtra("title"), intent.getStringExtra("canonicalGameId"),
            intent.getStringExtra("systemId"), intent.getStringExtra("contentSha256"), intent.getStringExtra("coreId"),
            intent.getStringExtra("coreDisplayName"), intent.getStringExtra("coreVersion"), intent.getStringExtra("coreLibraryName"), intent.getIntExtra("raGameId", 0),
            intent.getStringExtra("romFile").isEmpty() ? null : new File(intent.getStringExtra("romFile")), intent.getStringExtra("romUri"), new File(intent.getStringExtra("saveFile")),
            new File(intent.getStringExtra("manifestFile")), new File(intent.getStringExtra("systemDirectory")));
    }

    private float axis(MotionEvent event, int preferred, int fallback) {
        float value = event.getAxisValue(preferred); return Math.abs(value) > .05f ? value : event.getAxisValue(fallback);
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(color); if (bold) view.setTypeface(Typeface.DEFAULT_BOLD); return view;
    }

    private FrameLayout.LayoutParams frame(int width, int height, int gravity) { FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(width), dp(height)); params.gravity = gravity; return params; }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void hideSystemUI() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) { controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars()); controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    private final class VirtualDPadView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cross = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int mask;

        VirtualDPadView(Context context) {
            super(context);
            cross.setColor(Color.argb(30, 255, 255, 255));
            arrow.setTextAlign(Paint.Align.CENTER);
            arrow.setTypeface(Typeface.DEFAULT_BOLD);
        }

        @Override protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - dp(2);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(Color.argb(210, 20, 23, 29));
            canvas.drawCircle(cx, cy, r, fill);
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(dp(2));
            fill.setColor(Color.argb(80, 255, 255, 255));
            canvas.drawCircle(cx, cy, r, fill);
            float armLong = r * 0.72f, armHalf = dp(16);
            canvas.drawRoundRect(cx - armLong, cy - armHalf, cx + armLong, cy + armHalf, dp(6), dp(6), cross);
            canvas.drawRoundRect(cx - armHalf, cy - armLong, cx + armHalf, cy + armLong, dp(6), dp(6), cross);
            arrow.setTextSize(dp(18));
            drawDir(canvas, 1, "▲", cx, cy - r * 0.54f + dp(6));
            drawDir(canvas, 2, "▼", cx, cy + r * 0.54f + dp(6));
            drawDir(canvas, 4, "◀", cx - r * 0.54f, cy + dp(6));
            drawDir(canvas, 8, "▶", cx + r * 0.54f, cy + dp(6));
        }

        private void drawDir(Canvas canvas, int bit, String symbol, float x, float y) {
            arrow.setColor((mask & bit) != 0 ? ACCENT : Color.WHITE);
            canvas.drawText(symbol, x, y, arrow);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                applyMask(0);
                return true;
            }
            float dx = event.getX() - getWidth() / 2f;
            float dy = event.getY() - getHeight() / 2f;
            float threshold = (Math.min(getWidth(), getHeight()) / 2f) * 0.18f;
            int next = 0;
            if (dy < -threshold) next |= 1;
            if (dy > threshold) next |= 2;
            if (dx < -threshold) next |= 4;
            if (dx > threshold) next |= 8;
            if (action == MotionEvent.ACTION_DOWN && next != 0 && virtualHapticsEnabled) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            applyMask(next);
            return true;
        }

        void cancelGesture() { applyMask(0); }

        private void applyMask(int next) {
            if (mask == next) return;
            mask = next;
            if (emulatorView != null) {
                emulatorView.setButton(4, (mask & 1) != 0);
                emulatorView.setButton(5, (mask & 2) != 0);
                emulatorView.setButton(6, (mask & 4) != 0);
                emulatorView.setButton(7, (mask & 8) != 0);
            }
            invalidate();
        }
    }

    private final class VirtualAnalogView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int stickIndex;
        private float nx, ny;
        private float drawNx, drawNy;
        private ValueAnimator returnAnimator;

        VirtualAnalogView(Context context, int stickIndex) {
            super(context);
            this.stickIndex = stickIndex;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dp(2));
            ring.setColor(Color.argb(80, 255, 255, 255));
        }

        @Override protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - dp(2);
            fill.setColor(Color.argb(210, 20, 23, 29));
            canvas.drawCircle(cx, cy, r, fill);
            canvas.drawCircle(cx, cy, r, ring);
            float knobR = dp(22);
            float travel = Math.max(1f, r - knobR - dp(4));
            fill.setColor(Color.argb(235, 157, 255, 59));
            canvas.drawCircle(cx + drawNx * travel, cy + drawNy * travel, knobR, fill);
        }

        @Override protected void onDetachedFromWindow() {
            cancelReturnAnimation();
            super.onDetachedFromWindow();
        }

        private void cancelReturnAnimation() {
            if (returnAnimator != null) {
                returnAnimator.cancel();
                returnAnimator = null;
            }
        }

        void cancelGesture() {
            cancelReturnAnimation();
            MotionEvent cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
            try { onTouchEvent(cancel); } finally { cancel.recycle(); }
            cancelReturnAnimation();
            drawNx = 0f;
            drawNy = 0f;
            invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                nx = 0f; ny = 0f;
                if (emulatorView != null) { emulatorView.setAnalog(stickIndex, 0, 0f); emulatorView.setAnalog(stickIndex, 1, 0f); }
                cancelReturnAnimation();
                if ((drawNx != 0f || drawNy != 0f) && UiMotion.areAnimationsEnabled(getContext())) {
                    final float startX = drawNx;
                    final float startY = drawNy;
                    returnAnimator = ValueAnimator.ofFloat(1f, 0f);
                    returnAnimator.setDuration(80L);
                    returnAnimator.setInterpolator(new DecelerateInterpolator());
                    returnAnimator.addUpdateListener(anim -> {
                        float f = (float) anim.getAnimatedValue();
                        drawNx = startX * f;
                        drawNy = startY * f;
                        invalidate();
                    });
                    returnAnimator.start();
                } else {
                    drawNx = 0f;
                    drawNy = 0f;
                    invalidate();
                }
                return true;
            }
            cancelReturnAnimation();
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float travel = Math.max(1f, Math.min(cx, cy) - dp(26));
            float dx = (event.getX() - cx) / travel;
            float dy = (event.getY() - cy) / travel;
            float mag = (float) Math.hypot(dx, dy);
            nx = mag > 1f ? dx / mag : dx;
            ny = mag > 1f ? dy / mag : dy;
            drawNx = nx;
            drawNy = ny;
            if (emulatorView != null) {
                emulatorView.setAnalog(stickIndex, 0, nx);
                emulatorView.setAnalog(stickIndex, 1, ny);
            }
            invalidate();
            return true;
        }
    }
}
