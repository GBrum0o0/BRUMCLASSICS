package com.brumclassics.mobile;
import android.content.res.Configuration;
import com.brumclassics.mobile.ui.ConfigurationLayout;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.InputType;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.window.OnBackInvokedDispatcher;
import android.view.animation.DecelerateInterpolator;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.brumclassics.mobile.data.GameRepository;
import com.brumclassics.mobile.data.HomeLibrary;
import com.brumclassics.mobile.data.BCardLibrary;
import com.brumclassics.mobile.data.MomentRepository;
import com.brumclassics.mobile.model.Game;
import com.brumclassics.mobile.model.Moment;
import com.brumclassics.mobile.model.PerformanceLiveState;
import com.brumclassics.mobile.classics.ClassicDriveCloudRules;
import com.brumclassics.mobile.classics.ClassicDriveCloudService;
import com.brumclassics.mobile.classics.ClassicsRepository;
import com.brumclassics.mobile.classics.ClassicsRules;
import com.brumclassics.mobile.classics.CoreRegistry;
import com.brumclassics.mobile.classics.LocalClassic;
import com.brumclassics.mobile.classics.LocalArtworkClient;
import com.brumclassics.mobile.assistant.TuchoAssistant;
import com.brumclassics.mobile.assistant.TuchoState;
import com.brumclassics.mobile.classics.RetroAchievementsClient;
import com.brumclassics.mobile.emulation.BrumAchievementOverlay;
import com.brumclassics.mobile.emulation.BrumCoreBridge;
import com.brumclassics.mobile.emulation.GraphicsResolutionPack;
import com.brumclassics.mobile.emulation.GraphicsResolutionRules;
import com.brumclassics.mobile.emulation.IntegratedEmulatorActivity;
import com.brumclassics.mobile.emulation.NativeAutoSaveQueue;
import com.brumclassics.mobile.emulation.NativeSaveSync;
import com.brumclassics.mobile.emulation.PspDiscIdentityReader;
import com.brumclassics.mobile.emulation.PspTexturePackManager;
import com.brumclassics.mobile.emulation.RetroAchievementsConsole;
import com.brumclassics.mobile.murb.MurbRemoteClient;
import com.brumclassics.mobile.murb.MurbRemoteGamepadActivity;
import com.brumclassics.mobile.murb.MurbRemoteProtocol;
import com.brumclassics.mobile.murb.MurbTokenStore;
import com.brumclassics.mobile.emulation.IntegratedEmulatorLaunch;
import com.brumclassics.mobile.sync.BridgeClient;
import com.brumclassics.mobile.sync.PspSaveSyncClient;
import com.brumclassics.mobile.sync.SnapshotResilienceRules;
import com.brumclassics.mobile.emulation.NativePspSaveTransfer;
import com.brumclassics.mobile.emulation.PspAutoSaveSync;
import com.brumclassics.mobile.sync.MobileSyncState;
import com.brumclassics.mobile.ui.CompanionSwitchDialog;
import com.brumclassics.mobile.ui.CompanionTrackpadDialog;
import com.brumclassics.mobile.ui.QrScannerActivity;
import com.brumclassics.mobile.ui.UiMotion;
import com.brumclassics.mobile.update.MobileUpdateManager;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.net.HttpURLConnection;
import java.net.URL;

public final class MainActivity extends Activity {
    private ConfigurationLayout configurationLayout;
    private volatile boolean pspSaveBusy;
    private volatile boolean integratedLaunchPending;
    private volatile String activeIntegratedCanonicalId = "";
    private volatile boolean pspAutoForeground;
    private final java.util.concurrent.atomic.AtomicBoolean pspAutoRetryQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private static final Object PSP_AUTO_QUEUE_LOCK = new Object();
    private static final String PSP_AUTO_PENDING = "psp_auto_pending_games_v1";
    private final Runnable pspAutoRetry = this::retryPendingPspSaves;
    private int pspAutoRetryCursor;
    private final Runnable nativeAutoRetry = this::retryPendingNativeSaves;
    private final java.util.concurrent.atomic.AtomicBoolean nativeAutoRetryQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private static final int REQUEST_ROM_TREE = 7301;
    private static final int REQUEST_RUNTIME_TREE = 7302;
    private static final int REQUEST_INTEGRATED_EMULATOR = 7303;
    private static final int REQUEST_MYBRUM_QR_SCAN = 7304;
    private static final int REQUEST_QR_PAIR = 7306;
    private static final int REQUEST_QR_MURB = 7307;
    private static final int REQUEST_QR_GLOBAL = 7308;
    private static final int REQUEST_PSP_TEXTURE_TREE = 7309;
    private static final String PREFS_GAMING_FAVORITES_KEY = "gaming-mode-favorites-v1";
    private static final int BG = Color.rgb(9, 10, 12);
    private static final int SURFACE = Color.rgb(17, 19, 23);
    private static final int RAISED = Color.rgb(23, 26, 31);
    private static final int TEXT = Color.rgb(245, 246, 248);
    private static final int MUTED = Color.rgb(117, 123, 134);
    private static final int LINE = Color.argb(24, 255, 255, 255);
    private static final int ACCENT = Color.rgb(157, 255, 59);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService modelExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService driveDownloadExecutor = Executors.newFixedThreadPool(2);
    private final ExecutorService badgeExecutor = new java.util.concurrent.ThreadPoolExecutor(
        2, 2, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
        new java.util.concurrent.ArrayBlockingQueue<>(32),
        new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());
    private final android.util.LruCache<String, Bitmap> gamingBadgeCache = new android.util.LruCache<>(64);
    private final android.util.LruCache<String, Bitmap> momentThumbCache = new android.util.LruCache<>(16);
    private final List<Button> navButtons = new ArrayList<>();
    private FrameLayout content;
    private LinearLayout bottomNavigation;
    private FrameLayout bottomNavContainer;
    private View navIndicator;
    private GameRepository repository;
    private MomentRepository momentRepository;
    private ClassicsRepository classicsRepository;
    private ClassicDriveCloudService driveCloudService;
    private RetroAchievementsClient retroAchievements;
    private LocalArtworkClient localArtwork;
    private BrumAchievementOverlay achievementOverlay;
    private TuchoAssistant tuchoAssistant;
    private boolean tuchoWasConnected;
    private NativeAutoSaveQueue nativeAutoSaveQueue;
    private MurbTokenStore murbTokenStore;
    private com.brumclassics.mobile.extensions.PokedexUniversalStore pokedexStore;
    private String gamingSection = "recent";
    private boolean pokedexDeviceOpen = false;
    private boolean animatePokedexOpen = false;
    private boolean animatePokedexClose = false;
    private String pokedexActiveTab = "pokemon";
    private String pokedexScope = "all";
    private int pokedexSelectedDex = 1;
    private org.json.JSONObject activeRemoteGamepadSession = null;

    private String pokedexSearchQuery = "";
    private String pokedexSyncFeedback = "";
    private boolean pokedexSyncing = false;
    private String gamingSearchQuery = "";
    private String gamingConsoleFilter = "all";
    private String currentGamingDescriptorKey = "";
    private int selectedGamingDiscIndex = 0;
    private String gamingAutoIdStatus = "";
    private String pendingPspTextureDiscId = "";
    private String pendingPspTextureDiscVersion = "";
    private String pendingPspTextureGameId = "";
    private final java.util.Set<String> activeDriveDownloadIds = new java.util.HashSet<>();
    private final java.util.Map<String, Integer> driveDownloadPercentById = new java.util.HashMap<>();
    private String myBrumControlStatus = "";
    private String myBrumControlError = "";
    private boolean myBrumManualExpanded = false;
    private String syncedProfileName = "";
    private String myBrumReturnScreen = "gaming";
    private List<Game> games = new ArrayList<>();
    private String currentScreen = "home";
    private String detailsReturnScreen = "library";
    private String currentGameId = "";
    private String gamingGameId = "";
    private String bCardGameId = "";
    private boolean bCardSendingOrLaunched = false;
    private String bCardCategory = "modern";
    private String currentClassicId = "";
    private String classicsReturnScreen = "home";
    private String classicDetailsReturnScreen = "classics";
    private String momentsReturnScreen = "companion";
    private String bCardLibraryReturnScreen = "home";
    private String bCardReturnScreen = "bcard-list";
    private String gamingDetailsReturnScreen = "gaming";
    private String settingsReturnScreen = "home";
    private String classicSettingsReturnScreen = "settings";
    private String statsReturnScreen = "home";
    private boolean launchingClassic;
    private boolean reopenGamingAfterFolderPick;
    private List<LocalClassic> verifiedGamingClassics = null;
    private boolean verifyingGamingClassics = false;
    private String syncState = "offline";
    private String syncDetail = "Dados locais";
    private BridgeClient bridgeClient;
    private MobileUpdateManager updateManager;
    private final Runnable startupUpdateCheck = () -> {
        if (!isFinishing() && !isDestroyed()) updateManager.check(false);
    };
    private final Runnable syncClassicsIfDueRunnable = this::syncAllClassicsIfDue;
    private Runnable activeLibrarySearchRunnable;
    private Runnable activeGamingSearchRunnable;
    private Runnable activePokedexSearchRunnable;
    private boolean isTouchDown;
    private long lastTouchAtMs;
    private boolean pendingDeferredRefresh;
    private final Runnable deferredRefreshRunnable = () -> {
        if (isFinishing() || isDestroyed() || !pendingDeferredRefresh) return;
        if (isUserTypingOrScrolling()) {
            scheduleDeferredRefresh();
            return;
        }
        pendingDeferredRefresh = false;
        refreshCurrentScreen();
    };
    private MobileUpdateManager.UpdateInfo mobileUpdate;
    private String mobileUpdateState = "idle";
    private String mobileUpdateDetail = "Verifique se existe uma versão móvel mais recente.";
    private int mobileUpdatePercent = 0;
    private String query = "";
    private MobileUiRules.LibraryScope libraryScope = MobileUiRules.LibraryScope.ALL;
    private String platformFilter = "TODAS";
    private String genreFilter = "TODOS";
    private String statusFilter = "TODOS";
    private String progressFilter = "TODOS";
    private boolean favoriteOnly = false;
    private boolean achievementsClosestFirst = true;
    private org.json.JSONObject lifeHub = new org.json.JSONObject();
    private org.json.JSONObject sessionStatus = new org.json.JSONObject();
    private org.json.JSONObject companion = new org.json.JSONObject();
    private int companionNoteTab = 0;
    private int companionWorkspaceTab = 0;
    private boolean companionTelemetryExpanded = false;
    private CompanionSwitchDialog companionSwitchDialog;
    private CompanionTrackpadDialog companionTrackpadDialog;
    private org.json.JSONObject performance = new org.json.JSONObject();
    private org.json.JSONObject notificationSnapshot = new org.json.JSONObject();
    private final Map<String, TextView> performanceValues = new HashMap<>();
    private final PerformanceLiveState performanceLive = new PerformanceLiveState();
    private LinearLayout performancePanel;
    private final Runnable performanceExpiry = new Runnable() {
        @Override public void run() {
            if (!"companion".equals(currentScreen) || isFinishing() || isDestroyed()) return;
            refreshPerformanceValues();
            handler.postDelayed(this, 1000);
        }
    };
    private org.json.JSONObject experience = new org.json.JSONObject();
    private long lastRootBackAt = 0L;
    private boolean gamingOrientationLocked;
    private ImageButton gamingControllerButton;
    private TextView gamingControllerList;
    private final InputManager.InputDeviceListener gamingInputListener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) { updateGamingControllers(); }
        @Override public void onInputDeviceChanged(int id) { updateGamingControllers(); }
        @Override public void onInputDeviceRemoved(int id) { updateGamingControllers(); }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configurationLayout = new ConfigurationLayout(this);
        tuchoAssistant = new TuchoAssistant(this, this::animationsEnabled);
        Window window = getWindow();
        window.setStatusBarColor(BG);
        window.setNavigationBarColor(BG);
        window.getDecorView().setSystemUiVisibility(0);
        repository = new GameRepository(this);
        momentRepository = new MomentRepository(this);
        classicsRepository = new ClassicsRepository(this);
        driveCloudService = new ClassicDriveCloudService(this, classicsRepository);
        retroAchievements = new RetroAchievementsClient();
        localArtwork = new LocalArtworkClient(this);
        nativeAutoSaveQueue = new NativeAutoSaveQueue(new File(getFilesDir(), "native-autosave-queue.json"));
        murbTokenStore = new MurbTokenStore(this);
        pokedexStore = new com.brumclassics.mobile.extensions.PokedexUniversalStore(this, "primary");
        bridgeClient = new BridgeClient(this, new BridgeClient.Listener() {
            @Override public void onStatus(String state, String detail) {
                if (isFinishing() || isDestroyed()) return;
                syncState = state; syncDetail = detail;
                if ("syncing".equals(state)) tuchoAssistant.react(TuchoState.Event.SYNC_STARTED);
                if ("connected".equals(state)) tuchoWasConnected = true;
                if ("offline".equals(state) && tuchoWasConnected) {
                    tuchoWasConnected = false;
                    tuchoAssistant.react(TuchoState.Event.DISCONNECTED);
                }
                updateConnectionDots();
                if ("offline".equals(state) || "connecting".equals(state)
                        || SnapshotResilienceRules.PROFILE_LOCKED_STATUS.equals(state)) {
                    performanceLive.disconnect();
                    activeRemoteGamepadSession = null;
                    if ("gaming".equals(currentScreen)) requestBackgroundRefresh();
                } else if ("connected".equals(state)) {
                    handler.removeCallbacks(pspAutoRetry); handler.postDelayed(pspAutoRetry, 700);
                    handler.removeCallbacks(nativeAutoRetry); handler.postDelayed(nativeAutoRetry, 700);
                    drainNativeSaveQueueAsync(false);
                    if (pokedexStore != null) modelExecutor.execute(() -> pokedexStore.flushPendingCaptures());
                    bridgeClient.fetchActiveRemoteGamepad(new BridgeClient.BCardCallback() {
                        @Override public void onResult(org.json.JSONObject result) {
                            if (isFinishing() || isDestroyed()) return;
                            activeRemoteGamepadSession = (result != null && result.optBoolean("active", false)) ? result : null;
                            if ("gaming".equals(currentScreen)) requestBackgroundRefresh();
                        }
                        @Override public void onError(String safeMessage) {}
                    });
                }
                if ("companion".equals(currentScreen)) refreshPerformanceValues();
                if ("profile".equals(currentScreen)) requestBackgroundRefresh();
                if ("settings".equals(currentScreen)) requestBackgroundRefresh();
            }
            @Override public void onSnapshot(String rawJson) {
                if (isFinishing() || isDestroyed()) return;
                modelExecutor.execute(() -> {
                    try {
                        org.json.JSONObject snapshot = new org.json.JSONObject(rawJson);
                        org.json.JSONObject nextLifeHub = snapshot.optJSONObject("lifeHub") == null ? new org.json.JSONObject() : snapshot.optJSONObject("lifeHub");
                        org.json.JSONObject nextSessionStatus = snapshot.optJSONObject("sessionStatus") == null ? new org.json.JSONObject() : snapshot.optJSONObject("sessionStatus");
                        org.json.JSONObject nextCompanion = snapshot.optJSONObject("companion") == null ? new org.json.JSONObject() : snapshot.optJSONObject("companion");
                        org.json.JSONObject nextPerformance = snapshot.optJSONObject("performance") == null ? new org.json.JSONObject() : snapshot.optJSONObject("performance");
                        org.json.JSONObject nextNotifications = snapshot.optJSONObject("notifications") == null ? new org.json.JSONObject() : snapshot.optJSONObject("notifications");
                        org.json.JSONObject nextExperience = snapshot.optJSONObject("experience") == null ? new org.json.JSONObject() : snapshot.optJSONObject("experience");
                        org.json.JSONObject profileObj = snapshot.optJSONObject("profile");
                        String resolvedProfileName = snapshot.optString("activeProfileName", "").trim();
                        if (resolvedProfileName.isEmpty() && profileObj != null) {
                            resolvedProfileName = profileObj.optString("name", "").trim();
                        }
                        final String nextProfileName = resolvedProfileName;
                        repository.replaceFromSnapshot(rawJson);
                        List<Game> nextGames = repository.all();
                        handler.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            lifeHub = nextLifeHub;
                            sessionStatus = nextSessionStatus;
                            companion = nextCompanion;
                            performance = nextPerformance;
                            notificationSnapshot = nextNotifications;
                            performanceLive.accept(performance.optBoolean("active"), performance.optString("gameId", ""), SystemClock.elapsedRealtime());
                            experience = nextExperience;
                            if (!nextProfileName.isEmpty()) syncedProfileName = nextProfileName;
                            games = nextGames;
                            tuchoAssistant.react(TuchoState.Event.SYNCED);
                            requestBackgroundRefresh();
                            bridgeClient.prefetchArtwork(games);
                            updateManager.check(false);
                            syncPokedexWithLauncher(false);
                        });
                    } catch (Exception error) {
                        handler.post(() -> onError("A biblioteca recebida não pôde ser processada; o cache anterior foi preservado."));
                    }
                });
            }
            @Override public void onEvent(String type, org.json.JSONObject payload) {
                if (isFinishing() || isDestroyed()) return;
                if ("achievement_unlocked".equals(type)) {
                    BrumAchievementOverlay.Payload popup = BrumAchievementOverlay.Payload.fromBridgeEvent(payload);
                    if (popup != null) tuchoAssistant.react(TuchoState.Event.ACHIEVEMENT);
                    if (com.brumclassics.mobile.murb.MurbRemoteGamepadActivity.activeOnForeground) {
                        Intent relay = new Intent(com.brumclassics.mobile.murb.MurbRemoteGamepadActivity.ACTION_ACHIEVEMENT_UNLOCKED);
                        relay.setPackage(getPackageName());
                        relay.putExtra("payload", payload == null ? "" : payload.toString());
                        sendBroadcast(relay);
                    } else if (popup != null && achievementOverlay != null) {
                        achievementOverlay.enqueue(popup);
                    }
                } else if ("pokedex_discovery".equals(type)) {
                    boolean newPokedexDiscovery = false;
                    if (payload != null && pokedexStore != null && pokedexStore.isExtensionEnabled()) {
                        try {
                            org.json.JSONObject disc = payload.optJSONObject("discovery");
                            if (disc == null) disc = payload;
                            int dex = disc.optInt("nationalDexNumber", 0);
                            if (dex >= 1 && dex <= 809 && "primary".equals(disc.optString("ownerProfileId", "primary"))) {
                                boolean isShiny = disc.optBoolean("isShiny", "shiny".equalsIgnoreCase(disc.optString("category", "")));
                                newPokedexDiscovery = pokedexStore.recordCapture(
                                    dex,
                                    isShiny,
                                    disc.optString("gameTitle", "Pokémon FireRed Version"),
                                    disc.optString("gameId", ""),
                                    disc.optString("systemId", "gba"),
                                    disc.optString("capturedAt", null),
                                    disc.optString("captureLocation", "Localização desconhecida")
                                ).recorded;
                            }
                        } catch (Exception ignored) {}
                    }
                    if (!newPokedexDiscovery) return;
                    tuchoAssistant.react(TuchoState.Event.DISCOVERY);
                    BrumAchievementOverlay.Payload popup = BrumAchievementOverlay.Payload.fromPokedexBridgeEvent(payload);
                    if (com.brumclassics.mobile.murb.MurbRemoteGamepadActivity.activeOnForeground) {
                        Intent relay = new Intent(com.brumclassics.mobile.murb.MurbRemoteGamepadActivity.ACTION_ACHIEVEMENT_UNLOCKED);
                        relay.setPackage(getPackageName());
                        relay.putExtra("payload", payload == null ? "" : payload.toString());
                        sendBroadcast(relay);
                    } else if (popup != null && achievementOverlay != null) {
                        achievementOverlay.enqueue(popup);
                    }
                    if ("gaming".equals(currentScreen) && "extensions".equals(gamingSection)) {
                        requestBackgroundRefresh();
                    }
                } else if ("pokedex_synced".equals(type)) {
                    syncPokedexWithLauncher(false);
                } else if ("save_synced".equals(type)) {
                    handleLanSaveSyncedEvent(payload);
                } else if ("remote_gamepad_session".equals(type)) {
                    activeRemoteGamepadSession = (payload != null && payload.optBoolean("active", false)) ? payload : null;
                    if ("gaming".equals(currentScreen)) requestBackgroundRefresh();
                } else if ("remote_input_state".equals(type)) {
                    boolean enabled = payload != null && payload.optBoolean("enabled", false);
                    if (companionTrackpadDialog != null) companionTrackpadDialog.onRemoteInputStateChanged(enabled);
                    if ("companion".equals(currentScreen) && companionWorkspaceTab != 1) requestBackgroundRefresh();
                } else if ("install_changed".equals(type)) {
                    org.json.JSONObject update = payload == null ? null : payload.optJSONObject("update");
                    if (update != null) {
                        switch (update.optString("state")) {
                            case "downloading": tuchoAssistant.react(TuchoState.Event.DOWNLOADING); break;
                            case "installed": tuchoAssistant.react(TuchoState.Event.INSTALLED); break;
                            case "failed":
                            case "installation_error": tuchoAssistant.react(TuchoState.Event.PROBLEM); break;
                            default: break;
                        }
                    }
                    syncDetail = update == null ? "Download atualizado" : "Download · " + Math.round(update.optDouble("percent", 0)) + "% · " + update.optString("state", "em andamento");
                    if ("companion".equals(currentScreen) && companionWorkspaceTab != 1) requestBackgroundRefresh();
                } else if ("session_completed".equals(type)) {
                    org.json.JSONObject session = payload == null ? null : payload.optJSONObject("session");
                    if (session != null) tuchoAssistant.react(TuchoState.Event.SESSION_FINISHED);
                    syncDetail = session == null ? "Sessão concluída" : "Sessão concluída · " + session.optString("gameTitle", "jogo");
                    if ("companion".equals(currentScreen) && companionWorkspaceTab != 1) requestBackgroundRefresh();
                } else if ("companion_changed".equals(type)) {
                    syncDetail = "Identificando jogo ativo...";
                    if ("companion".equals(currentScreen) && companionWorkspaceTab != 1) requestBackgroundRefresh();
                } else if ("performance_changed".equals(type)) {
                    org.json.JSONObject next = payload.optJSONObject("performance");
                    if (next != null) performance = next;
                    performanceLive.accept(performance.optBoolean("active"), performance.optString("gameId", ""), SystemClock.elapsedRealtime());
                    if ("companion".equals(currentScreen)) refreshPerformanceValues();
                } else if ("performance_alert".equals(type)) {
                    org.json.JSONObject alert = payload.optJSONObject("alert");
                    if (alert != null && "GPU_TEMPERATURE_HIGH".equals(alert.optString("code")))
                        Toast.makeText(MainActivity.this, "GPU em " + Math.round(alert.optDouble("temperatureC")) + " °C", Toast.LENGTH_LONG).show();
                }
            }
            @Override public void onError(String safeMessage) {
                if (isFinishing() || isDestroyed()) return;
                tuchoAssistant.react(TuchoState.Event.PROBLEM);
                Toast.makeText(MainActivity.this, safeMessage, Toast.LENGTH_LONG).show();
            }
        });
        updateManager = new MobileUpdateManager(this, new MobileUpdateManager.Listener() {
            @Override public void onStatus(String state, String detail, int percent) {
                handler.post(() -> {
                    mobileUpdateState = state; mobileUpdateDetail = detail; mobileUpdatePercent = percent;
                    if ("profile".equals(currentScreen)) requestBackgroundRefresh();
                });
            }
            @Override public void onAvailable(MobileUpdateManager.UpdateInfo update) {
                handler.post(() -> {
                    mobileUpdate = update; mobileUpdateState = "available";
                    mobileUpdateDetail = "Versão " + update.version + " disponível pelo " + ("github".equals(update.source) ? "GitHub" : "launcher local") + ".";
                    String announced = getSharedPreferences("brum_mobile_updates", MODE_PRIVATE).getString("announced_version", "");
                    if (!update.version.equals(announced)) {
                        tuchoAssistant.react(TuchoState.Event.UPDATED);
                        getSharedPreferences("brum_mobile_updates", MODE_PRIVATE).edit().putString("announced_version", update.version).apply();
                        Toast.makeText(MainActivity.this, "BRUMCLASSICS+ " + update.version + " disponível em Perfil.", Toast.LENGTH_LONG).show();
                    }
                    if ("profile".equals(currentScreen)) requestBackgroundRefresh();
                });
            }
            @Override public void onCurrent() {
                handler.post(() -> {
                    mobileUpdate = null; mobileUpdateState = "current"; mobileUpdateDetail = "Você já possui a versão móvel mais recente."; mobileUpdatePercent = 0;
                    if ("profile".equals(currentScreen)) requestBackgroundRefresh();
                });
            }
            @Override public void onError(String safeMessage) {
                handler.post(() -> {
                    mobileUpdateState = "error"; mobileUpdateDetail = safeMessage; mobileUpdatePercent = 0;
                    if ("profile".equals(currentScreen)) requestBackgroundRefresh();
                    Toast.makeText(MainActivity.this, safeMessage, Toast.LENGTH_LONG).show();
                });
            }
        });
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                this::handleBackNavigation
            );
        }
        setContentView(buildShell());
        achievementOverlay = new BrumAchievementOverlay(this, findViewById(android.R.id.content));
        showLoading();
        modelExecutor.execute(() -> {
            try {
                String cached = bridgeClient.cachedSnapshot();
                if (!cached.isEmpty()) repository.replaceFromSnapshot(cached);
                List<Game> loadedGames = repository.all();
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    games = loadedGames;
                    List<Game> startupArtwork = startupArtworkGames();
                    bridgeClient.warmArtwork(startupArtwork, 4, () -> {
                        if (isFinishing() || isDestroyed()) return;
                        showHome();
                        if (bridgeClient.isConfigured()) { bridgeClient.fetchSnapshot(); bridgeClient.startRealtime(); }
                        handlePairingIntent(getIntent());
                        handler.postDelayed(startupUpdateCheck, 1200);
                    });
                });
            } catch (Exception error) {
                handler.post(() -> showError("Não foi possível abrir a biblioteca local."));
            }
        });
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handlePairingIntent(intent);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_INTEGRATED_EMULATOR) {
            integratedLaunchPending = false;
            activeIntegratedCanonicalId = "";
            if (resultCode == RESULT_OK && data != null) {
                String gameId = data.getStringExtra(IntegratedEmulatorActivity.RESULT_GAME_ID);
                long elapsed = data.getLongExtra(IntegratedEmulatorActivity.RESULT_ELAPSED_SECONDS, 0L);
                int detectedRaId = data.getIntExtra(IntegratedEmulatorActivity.RESULT_RA_GAME_ID, 0);
                modelExecutor.execute(() -> {
                    try {
                        if (detectedRaId > 0 && gameId != null && !gameId.trim().isEmpty()) {
                            try { classicsRepository.recordAutoIdentifiedRaGameId(gameId, detectedRaId); }
                            catch (Exception ignored) {}
                        }
                        ClassicsRepository.SessionResult result = classicsRepository.finishIntegratedSession(gameId, elapsed);
                        LocalClassic game = result != null ? classicsRepository.find(result.gameId) : classicsRepository.find(gameId);
                        if (result != null) handler.post(() -> {
                            tuchoAssistant.react(TuchoState.Event.SESSION_FINISHED);
                            Toast.makeText(this, "Sessão concluída · " + Math.max(0, result.addedSeconds / 60) + " min", Toast.LENGTH_LONG).show();
                            if (game != null) syncClassic(game, false);
                            refreshCurrentScreen();
                        });
                        android.content.SharedPreferences prefs = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE);
                        if (game != null && "psp".equalsIgnoreCase(game.systemId)) {
                            if (prefs.getBoolean("auto_save_sync", true)) {
                                markPendingPspSave(game.id, true);
                                syncAutomaticPspSave(game, true);
                            }
                        }
                        if (game != null && !"psp".equalsIgnoreCase(game.systemId) && prefs.getBoolean("auto_save_sync", true)) {
                            handlePostEmulatorNativeSaveSync(game);
                        }
                    } catch (Exception error) { handler.post(() -> Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show()); }
                });
            }
            handler.removeCallbacks(pspAutoRetry); handler.postDelayed(pspAutoRetry, 1000);
            handler.removeCallbacks(nativeAutoRetry); handler.postDelayed(nativeAutoRetry, 1000);
            return;
        }
        if (requestCode == REQUEST_MYBRUM_QR_SCAN) {
            if (resultCode == QrScannerActivity.RESULT_MANUAL_ENTRY) {
                myBrumManualExpanded = true;
                if ("gaming".equals(currentScreen)) {
                    gamingSection = "mybrumcontrol";
                    showGamingMode();
                } else {
                    showMyBrumControl(myBrumReturnScreen);
                }
                return;
            }
            if (resultCode == RESULT_OK && data != null) {
                String scanned = extractQrResult(data);
                if (!scanned.isEmpty()) {
                    MurbRemoteProtocol.PairingPayload parsed = MurbRemoteProtocol.parseUserInput(scanned);
                    if (parsed != null) {
                        connectMyBrumControl(parsed);
                    } else {
                        myBrumControlError = "O QR Code lido não contém um pareamento MYbrumCONTROL válido.";
                        if ("gaming".equals(currentScreen)) {
                            gamingSection = "mybrumcontrol";
                            showGamingMode();
                        } else {
                            showMyBrumControl(myBrumReturnScreen);
                        }
                    }
                }
            }
            return;
        }
        if (requestCode == REQUEST_QR_PAIR) {
            if (resultCode == QrScannerActivity.RESULT_MANUAL_ENTRY) {
                showPairDialog("", 46991, "", "");
                return;
            }
            if (resultCode == RESULT_OK && data != null) {
                String scanned = extractQrResult(data);
                if (!handleScannedPairUri(scanned)) {
                    Toast.makeText(this, "O QR Code lido não contém um pareamento BRUMCLASSICS+ válido.", Toast.LENGTH_LONG).show();
                    showPairDialog("", 46991, "", "");
                }
            }
            return;
        }
        if (requestCode == REQUEST_QR_MURB) {
            if (resultCode == QrScannerActivity.RESULT_MANUAL_ENTRY) {
                showMurbRemoteDialog();
                return;
            }
            if (resultCode == RESULT_OK && data != null) {
                String scanned = extractQrResult(data);
                MurbRemoteProtocol.PairingPayload parsed = MurbRemoteProtocol.parseUserInput(scanned);
                if (parsed != null) {
                    murbTokenStore.save(MurbTokenStore.NAMESPACE_REMOTE, parsed.host, parsed.port, parsed.token, parsed.system, parsed.pcName);
                    startActivity(MurbRemoteGamepadActivity.intent(this, parsed.host, parsed.port, parsed.token, parsed.system, parsed.pcName, 1, ""));
                    UiMotion.applyStartTransition(this);
                } else {
                    Toast.makeText(this, "O QR Code lido não contém um link murb:// ou código MBC-... válido.", Toast.LENGTH_LONG).show();
                    showMurbRemoteDialog();
                }
            }
            return;
        }
        if (requestCode == REQUEST_QR_GLOBAL) {
            if (resultCode == QrScannerActivity.RESULT_MANUAL_ENTRY) {
                if (!bridgeClient.isConfigured()) {
                    showPairDialog("", 46991, "", "");
                } else {
                    myBrumManualExpanded = true;
                    showMyBrumControl(currentScreen);
                }
                return;
            }
            if (resultCode == RESULT_OK && data != null) {
                String scanned = extractQrResult(data);
                if (handleScannedPairUri(scanned)) {
                    return;
                }
                MurbRemoteProtocol.PairingPayload parsed = MurbRemoteProtocol.parseUserInput(scanned);
                if (parsed != null) {
                    gamingSection = "mybrumcontrol";
                    connectMyBrumControl(parsed);
                } else if (!scanned.isEmpty()) {
                    Toast.makeText(this, "QR Code não reconhecido. Leia um QR de pareamento BRUMCLASSICS+ ou MURB.", Toast.LENGTH_LONG).show();
                }
            }
            return;
        }
        if (requestCode == REQUEST_PSP_TEXTURE_TREE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri treeUri = data.getData();
                String discId = pendingPspTextureDiscId;
                String discVer = pendingPspTextureDiscVersion;
                String gameId = pendingPspTextureGameId;
                Toast.makeText(this, "Importando texturas HD PSP…", Toast.LENGTH_SHORT).show();
                modelExecutor.execute(() -> importPspTexturePackFromTree(treeUri, discId, discVer, gameId));
            }
            return;
        }
        if ((requestCode != REQUEST_ROM_TREE && requestCode != REQUEST_RUNTIME_TREE) || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri tree = data.getData();
        modelExecutor.execute(() -> {
            try {
                if (requestCode == REQUEST_ROM_TREE) {
                    classicsRepository.configureRomTree(tree);
                    verifiedGamingClassics = classicsRepository.accessibleForGaming();
                }
                else classicsRepository.configureRuntimeTree(tree);
                handler.post(() -> {
                    Toast.makeText(this, requestCode == REQUEST_ROM_TREE ? "Pasta de ROMs autorizada." : "Pasta de logs autorizada.", Toast.LENGTH_LONG).show();
                    if (requestCode == REQUEST_ROM_TREE) {
                        if (reopenGamingAfterFolderPick) {
                            reopenGamingAfterFolderPick = false;
                            openGamingMode();
                        } else if ("settings".equals(currentScreen)) {
                            showSettings();
                        } else {
                            showClassics();
                        }
                    } else {
                        showClassicSettings();
                    }
                });
            } catch (Exception error) { handler.post(() -> Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show()); }
        });
    }

    @Override protected void onDestroy() {
        pspAutoForeground = false;
        handler.removeCallbacks(pspAutoRetry);
        handler.removeCallbacks(nativeAutoRetry);
        handler.removeCallbacks(syncClassicsIfDueRunnable);
        handler.removeCallbacks(deferredRefreshRunnable);
        if (activeLibrarySearchRunnable != null) handler.removeCallbacks(activeLibrarySearchRunnable);
        if (activeGamingSearchRunnable != null) handler.removeCallbacks(activeGamingSearchRunnable);
        if (activePokedexSearchRunnable != null) handler.removeCallbacks(activePokedexSearchRunnable);
        if (achievementOverlay != null) achievementOverlay.destroy();
        handler.removeCallbacks(performanceExpiry);
        if (companionSwitchDialog != null) companionSwitchDialog.close();
        if (companionTrackpadDialog != null) companionTrackpadDialog.close();
        if (tuchoAssistant != null) tuchoAssistant.shutdown();
        bridgeClient.close();
        handler.removeCallbacks(startupUpdateCheck);
        updateManager.close();
        retroAchievements.close();
        localArtwork.close();
        modelExecutor.shutdownNow();
        driveDownloadExecutor.shutdownNow();
        badgeExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev != null) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) isTouchDown = true;
            else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) isTouchDown = false;
            lastTouchAtMs = SystemClock.uptimeMillis();
        }
        return super.dispatchTouchEvent(ev);
    }

    private boolean isUserTypingOrScrolling() {
        if (isTouchDown || (SystemClock.uptimeMillis() - lastTouchAtMs) < 450L) return true;
        View focused = getCurrentFocus();
        return focused instanceof EditText && focused.hasFocus();
    }

    private void scheduleDeferredRefresh() {
        pendingDeferredRefresh = true;
        handler.removeCallbacks(deferredRefreshRunnable);
        handler.postDelayed(deferredRefreshRunnable, 500L);
    }

    private void requestBackgroundRefresh() {
        if (isUserTypingOrScrolling()) {
            scheduleDeferredRefresh();
            return;
        }
        if ("companion".equals(currentScreen) && companionWorkspaceTab == 1) {
            refreshPerformanceValues();
            return;
        }
        refreshCurrentScreen();
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (configurationLayout == null) return;
        View root = findViewById(android.R.id.content);
        ConfigurationLayout.cancelTouches(root);
        configurationLayout.reflow(root);
        if (achievementOverlay != null) achievementOverlay.onHostConfigurationChanged();
        if (root != null) root.requestApplyInsets();
    }

    @Override protected void onResume() {
        super.onResume();
        boolean refreshMyBrumOnResume = false;
        if (myBrumControlStatus.startsWith("Conectando ")) {
            myBrumControlStatus = "";
            myBrumControlError = "";
            refreshMyBrumOnResume = true;
        }
        if ("mybrumcontrol".equals(currentScreen) && refreshMyBrumOnResume) {
            showMyBrumControl(myBrumReturnScreen);
        } else if ("gaming".equals(currentScreen) && "mybrumcontrol".equals(gamingSection) && refreshMyBrumOnResume) {
            showGamingMode();
        }
        if (companionSwitchDialog != null) companionSwitchDialog.resume();
        tuchoAssistant.setForeground(true);
        pspAutoForeground = true;
        handler.removeCallbacks(pspAutoRetry); handler.postDelayed(pspAutoRetry, 1000);
        handler.removeCallbacks(nativeAutoRetry); handler.postDelayed(nativeAutoRetry, 1000);
        drainNativeSaveQueueAsync(false);
        if (pokedexStore != null) modelExecutor.execute(() -> pokedexStore.flushPendingCaptures());
        getSystemService(InputManager.class).registerInputDeviceListener(gamingInputListener, handler);
        updateGamingControllers();
        handler.removeCallbacks(performanceExpiry);
        if ("companion".equals(currentScreen)) {
            handler.post(performanceExpiry);
        }
        if ("gaming".equals(currentScreen) && classicsRepository != null && classicsRepository.romFolderConfigured()) {
            verifiedGamingClassics = null;
            verifyGamingLocalAvailability();
        }
        if (updateManager != null) updateManager.resumeInstallIfReady();
        handler.removeCallbacks(syncClassicsIfDueRunnable);
        handler.postDelayed(syncClassicsIfDueRunnable, 700);
        if (classicsRepository != null) modelExecutor.execute(() -> {
            try {
                ClassicsRepository.SessionResult result = classicsRepository.finishReturnedSession();
                if (result != null) handler.post(() -> {
                    tuchoAssistant.react(TuchoState.Event.SESSION_FINISHED);
                    launchingClassic = false;
                    LocalClassic game = classicsRepository.find(result.gameId);
                    if (game != null) {
                        Toast.makeText(this, "Sessão concluída · " + Math.max(0, result.addedSeconds / 60) + " min · " + result.source, Toast.LENGTH_LONG).show();
                        getSharedPreferences("brum_classics_android", MODE_PRIVATE).edit().putLong("last_auto_sync", System.currentTimeMillis()).apply();
                        syncClassic(game, false);
                    }
                    refreshCurrentScreen();
                });
            } catch (Exception error) { handler.post(() -> Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show()); }
        });
    }

    @Override protected void onPause() {
        isTouchDown = false;
        if (companionSwitchDialog != null) companionSwitchDialog.pause();
        if (companionTrackpadDialog != null) companionTrackpadDialog.pause();
        tuchoAssistant.setForeground(false);
        pspAutoForeground = false;
        handler.removeCallbacks(pspAutoRetry);
        handler.removeCallbacks(nativeAutoRetry);
        handler.removeCallbacks(syncClassicsIfDueRunnable);
        handler.removeCallbacks(startupUpdateCheck);
        handler.removeCallbacks(deferredRefreshRunnable);
        if (activeLibrarySearchRunnable != null) handler.removeCallbacks(activeLibrarySearchRunnable);
        if (activeGamingSearchRunnable != null) handler.removeCallbacks(activeGamingSearchRunnable);
        if (activePokedexSearchRunnable != null) handler.removeCallbacks(activePokedexSearchRunnable);
        getSystemService(InputManager.class).unregisterInputDeviceListener(gamingInputListener);
        handler.removeCallbacks(performanceExpiry);
        if (launchingClassic && classicsRepository != null) classicsRepository.markSessionBackgrounded();
        super.onPause();
    }

    private void refreshCurrentScreen() {
        if ("gaming-intro".equals(currentScreen)) return;
        if ("library".equals(currentScreen)) showLibrary();
        else if ("gaming".equals(currentScreen)) showGamingMode();
        else if ("gaming-details".equals(currentScreen)) {
            Game game = gameById(gamingGameId);
            if (game != null) showGamingGame(game); else showGamingMode();
        }
        else if ("gaming-unified-details".equals(currentScreen)) {
            GamingCatalogData data = buildGamingCatalogData(true);
            GamingModeCatalog.Descriptor desc = data.byKey.get(currentGamingDescriptorKey);
            if (desc != null) {
                showGamingUnifiedGame(desc, data);
            } else {
                LocalClassic fallback = classicsRepository.find(currentClassicId);
                if (fallback != null) showGamingClassicGame(fallback); else showGamingMode();
            }
        }
        else if ("gaming-drive-details".equals(currentScreen)) {
            GamingCatalogData data = buildGamingCatalogData(true);
            GamingModeCatalog.Descriptor desc = data.byKey.get(currentGamingDescriptorKey);
            if (desc != null) showGamingUnifiedGame(desc, data); else showGamingMode();
        }
        else if ("gaming-classic-details".equals(currentScreen)) {
            LocalClassic game = classicsRepository.find(currentClassicId);
            if (game != null) showGamingClassicGame(game); else showGamingMode();
        }
        else if ("achievements".equals(currentScreen)) showAchievements();
        else if ("stats".equals(currentScreen)) showStats();
        else if ("companion".equals(currentScreen)) showCompanion();
        else if ("moments".equals(currentScreen)) showMoments();
        else if ("bcard-list".equals(currentScreen)) showBCardLibrary();
        else if ("classics".equals(currentScreen)) showClassics();
        else if ("classic-details".equals(currentScreen)) {
            LocalClassic classic = classicsRepository.find(currentClassicId);
            if (classic != null) showClassicDetails(classic); else showClassics();
        }
        else if ("classic-settings".equals(currentScreen)) showClassicSettings();
        else if ("settings".equals(currentScreen)) showSettings();
        else if ("mybrumcontrol".equals(currentScreen)) return;
        else if ("notifications".equals(currentScreen)) showNotifications();
        else if ("bcard".equals(currentScreen)) {
            if (bCardSendingOrLaunched) return;
            for (Game game : games) if (game.id.equals(bCardGameId)) { showBCard(game); return; }
            showBCardLibrary();
        }
        else if ("profile".equals(currentScreen)) showProfile();
        else if ("details".equals(currentScreen)) {
            for (Game game : games) if (game.id.equals(currentGameId)) { showDetails(game); return; }
            showLibrary();
        } else showHome();
    }

    private View buildShell() {
        LinearLayout shell = column();
        shell.setBackgroundColor(BG);
        shell.setFitsSystemWindows(false);

        content = new FrameLayout(this);
        content.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        shell.addView(content);

        bottomNavContainer = new FrameLayout(this);
        bottomNavigation = row();
        bottomNavigation.setGravity(Gravity.CENTER);
        bottomNavigation.setPadding(dp(8), dp(7), dp(8), dp(7));
        bottomNavigation.setBackground(background(SURFACE, 0, LINE, 1));
        bottomNavigation.addView(navButton("INÍCIO", "home"));
        bottomNavigation.addView(navButton("BIBLIOTECA", "library"));
        bottomNavigation.addView(gamingNavButton());
        bottomNavigation.addView(navButton("CONQUISTAS", "achievements"));
        bottomNavigation.addView(navButton("COMPANION", "companion"));
        bottomNavContainer.addView(bottomNavigation, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));

        navIndicator = new View(this);
        navIndicator.setBackground(background(ACCENT, 2, Color.TRANSPARENT, 0));
        navIndicator.setAlpha(0f);
        FrameLayout.LayoutParams indicatorLp = new FrameLayout.LayoutParams(dp(28), dp(3), Gravity.TOP | Gravity.START);
        bottomNavContainer.addView(navIndicator, indicatorLp);

        shell.addView(bottomNavContainer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            int top;
            int bottom;
            int left;
            int right;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top = bars.top;
                bottom = bars.bottom;
                left = bars.left;
                right = bars.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            view.setPadding(left, top, right, 0);
            bottomNavigation.setPadding(dp(8), dp(7), dp(8), dp(7) + bottom);
            ViewGroup.LayoutParams navParams = bottomNavigation.getLayoutParams();
            int wantedHeight = dp(72) + bottom;
            if (navParams.height != wantedHeight) {
                navParams.height = wantedHeight;
                bottomNavigation.setLayoutParams(navParams);
            }
            ViewGroup.LayoutParams wrapParams = bottomNavContainer.getLayoutParams();
            if (wrapParams.height != wantedHeight) {
                wrapParams.height = wantedHeight;
                bottomNavContainer.setLayoutParams(wrapParams);
            }
            return insets;
        });
        return shell;
    }

    private Button navButton(String label, String screen) {
        Button button = button(label);
        button.setTextSize(8);
        button.setLetterSpacing(.11f);
        button.setTextColor(MUTED);
        button.setBackground(interactiveBackground(Color.TRANSPARENT, 6, Color.TRANSPARENT, 0, Color.argb(48, 157, 255, 59)));
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setOnClickListener(v -> navigate(screen));
        navButtons.add(button);
        button.setTag(screen);
        button.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return button;
    }

    private View gamingNavButton() {
        FrameLayout slot = new FrameLayout(this);
        slot.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        Button button = button("▶\nJOGAR");
        button.setTextSize(8);
        button.setLetterSpacing(.1f);
        button.setTextColor(BG);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setBackground(interactiveBackground(ACCENT, 32, Color.TRANSPARENT, 0, Color.argb(65, 9, 10, 12)));
        button.setContentDescription("Abrir Gaming Mode");
        button.setOnClickListener(v -> openGamingMode());
        button.setTag("gaming");
        FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(dp(58), dp(58), Gravity.CENTER);
        slot.addView(button, buttonParams);
        navButtons.add(button);
        return slot;
    }

    private void navigate(String screen) {
        if ("home".equals(screen)) showHome();
        else if ("library".equals(screen)) showLibrary();
        else if ("gaming".equals(screen)) openGamingMode();
        else if ("gaming-details".equals(screen) || "gaming-classic-details".equals(screen)
                || "gaming-unified-details".equals(screen) || "gaming-drive-details".equals(screen)) {
            gamingOrientationLocked = true;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            currentScreen = screen;
            refreshCurrentScreen();
        }
        else if ("achievements".equals(screen)) showAchievements();
        else if ("stats".equals(screen)) showStats();
        else if ("companion".equals(screen)) showCompanion();
        else if ("moments".equals(screen)) showMoments();
        else if ("classics".equals(screen)) showClassics();
        else if ("settings".equals(screen)) showSettings();
        else if ("classic-settings".equals(screen)) showClassicSettings();
        else if ("notifications".equals(screen)) showNotifications();
        else if ("bcard-list".equals(screen)) showBCardLibrary();
        else if ("bcard".equals(screen)) {
            for (Game game : games) if (game.id.equals(bCardGameId)) { showBCard(game); return; }
            showBCardLibrary();
        }
        else if ("details".equals(screen)) {
            for (Game game : games) if (game.id.equals(currentGameId)) { showDetails(game); return; }
            showLibrary();
        }
        else if ("mybrumcontrol".equals(screen)) showMyBrumControl(myBrumReturnScreen);
        else showProfile();
    }

    private org.json.JSONObject json(String key, Object value) {
        org.json.JSONObject object = new org.json.JSONObject();
        try { object.put(key, value); } catch (Exception ignored) { }
        return object;
    }

    private void openCompanionLibrary() {
        if (companionSwitchDialog == null) companionSwitchDialog = new CompanionSwitchDialog(this, bridgeClient);
        companionSwitchDialog.show(games, "connected".equals(syncState));
    }

    private void openCompanionTrackpad() {
        if (companionTrackpadDialog == null) companionTrackpadDialog = new CompanionTrackpadDialog(this, bridgeClient);
        companionTrackpadDialog.show();
    }

    private void showCompanion() {
        performanceValues.clear();
        performancePanel = null;
        ScrollView scroll = scroll(); LinearLayout page = page(); scroll.addView(page);
        android.graphics.drawable.GradientDrawable halo = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(30, 157, 255, 59), BG});
        scroll.setBackground(halo);
        page.addView(brandHeader("BRUMCOMPANION"));
        if (!companion.optBoolean("active", false)) addTuchoEntry(page);
        page.addView(text("Sua segunda tela.", 28, TEXT, true), margins(-1, 22, -1, 5));
        page.addView(text("Estúdio de sessão, caderno tático e capturas ao vivo.", 11, MUTED, false));
        if (!bridgeClient.isConfigured()) {
            LinearLayout offline = column();
            offline.setPadding(dp(16), dp(16), dp(16), dp(16));
            offline.setBackground(background(SURFACE, 14, LINE, 1));
            offline.addView(eyebrow("AGUARDANDO PAREAMENTO"));
            offline.addView(text("Conecte este celular em PERFIL para identificar o jogo ativo.", 13, TEXT, true), margins(-1, 6, -1, 0));
            offline.addView(text("As anotações já armazenadas continuam disponíveis na Biblioteca.", 10, MUTED, false), margins(-1, 6, -1, 0));
            page.addView(offline, margins(-1, 20, -1, 0));
            setScreen("companion", scroll); return;
        }

        boolean isOnline = "connected".equals(syncState);
        int pendingCount = bridgeClient.pendingCompanionNotes();
        String activeGameId = companion.optString("gameId", "");
        Game activeGame = null;
        for (Game candidate : games) if (candidate.id.equals(activeGameId)) { activeGame = candidate; break; }
        boolean hasActiveSession = companion.optBoolean("active", false) && activeGame != null;

        // Palco integrado da sessao: pílula de ponte + hero/ocioso + Fita de Pulso Ao Vivo (FPS · CPU · GPU · TEMP) + toggle HUD
        LinearLayout stageCard = column();
        stageCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        stageCard.setBackground(background(SURFACE, 16, (isOnline && hasActiveSession) ? Color.argb(95, 157, 255, 59) : LINE, 1));

        LinearLayout statusRow = row();
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.addView(text("●", 10, isOnline ? ACCENT : MUTED, true));
        TextView liveStatus = text(isOnline ? "PC CONECTADO · REDE LOCAL" : syncDetail.toUpperCase(Locale.ROOT), 9, isOnline ? TEXT : MUTED, true);
        liveStatus.setLetterSpacing(.08f);
        statusRow.addView(liveStatus, new LinearLayout.LayoutParams(0, -2, 1f));
        ((LinearLayout.LayoutParams) liveStatus.getLayoutParams()).setMargins(dp(7), 0, 0, 0);
        if (pendingCount > 0) {
            TextView pendBadge = text(pendingCount + " PEND.", 8, BG, true);
            pendBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
            pendBadge.setBackground(background(ACCENT, 10, Color.TRANSPARENT, 0));
            statusRow.addView(pendBadge);
        } else if (isOnline) {
            TextView tlsBadge = text("LAN TLS", 8, ACCENT, true);
            tlsBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
            tlsBadge.setBackground(background(Color.argb(30, 157, 255, 59), 10, Color.TRANSPARENT, 0));
            statusRow.addView(tlsBadge);
        }
        stageCard.addView(statusRow, margins(-1, 0, -1, 14));

        if (hasActiveSession) {
            LinearLayout hero = row();
            hero.setGravity(Gravity.CENTER_VERTICAL);
            hero.addView(cover(activeGame, 76, 106), new LinearLayout.LayoutParams(dp(76), dp(106)));
            LinearLayout heroCopy = column();
            TextView liveBadge = text(isOnline ? "● AO VIVO NO PC" : "ÚLTIMA SESSÃO · CACHE", 8, isOnline ? ACCENT : MUTED, true);
            liveBadge.setLetterSpacing(.10f);
            liveBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
            liveBadge.setBackground(background(isOnline ? Color.argb(30, 157, 255, 59) : RAISED, 10, Color.TRANSPARENT, 0));
            heroCopy.addView(liveBadge, new LinearLayout.LayoutParams(-2, -2));
            heroCopy.addView(text(activeGame.title, 18, TEXT, true), margins(-1, 7, -1, 0));
            String meta = activeGame.platform.toUpperCase(Locale.ROOT) + (activeGame.genre.isEmpty() ? "" : " · " + activeGame.genre.toUpperCase(Locale.ROOT));
            heroCopy.addView(text(meta, 9, MUTED, false), margins(-1, 4, -1, 0));
            if (activeGame.achievementsAvailable && activeGame.achievements != null && !activeGame.achievements.isEmpty()) {
                int unlocked = 0;
                for (Game.Achievement ach : activeGame.achievements) if (ach.unlocked) unlocked++;
                int total = activeGame.achievements.size();
                int pct = Math.max(0, Math.min(100, activeGame.progress));
                heroCopy.addView(progress(pct), margins(-1, 9, -1, 3));
                heroCopy.addView(text(unlocked + "/" + total + " conquistas (" + pct + "%)", 8, ACCENT, true));
            }
            hero.addView(heroCopy, weightedMargins(14, 0, 0, 0));
            stageCard.addView(hero, margins(-1, 0, -1, 14));
        } else {
            LinearLayout idleCopy = column();
            idleCopy.addView(eyebrow(isOnline ? "AGUARDANDO SESSÃO NO PC" : "SEM SESSÃO ATIVA"));
            idleCopy.addView(text("Pronto para acompanhar sua partida", 16, TEXT, true), margins(-1, 5, -1, 0));
            idleCopy.addView(text("Inicie um jogo no PC ou escolha pelo Trocar Jogo.", 10, MUTED, false), margins(-1, 4, -1, 0));
            Button pickBtn = button("ESCOLHER JOGO NO PC");
            pickBtn.setTextSize(8);
            pickBtn.setTextColor(BG);
            pickBtn.setBackground(interactiveBackground(ACCENT, 14, Color.TRANSPARENT, 0, Color.argb(65, 9, 10, 12)));
            pickBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
            pickBtn.setOnClickListener(v -> openCompanionLibrary());
            idleCopy.addView(pickBtn, margins(-2, 10, -1, 0, 32));
            stageCard.addView(idleCopy, margins(-1, 0, -1, 14));
        }

        // Fita de Pulso Ao Vivo (FPS · CPU · GPU · TEMP) + botão HUD
        LinearLayout pulseRow = row();
        pulseRow.setGravity(Gravity.CENTER_VERTICAL);
        pulseRow.addView(pulseCell("pulseFps", "FPS", true), weightedMargins(0, 0, 5, 0));
        pulseRow.addView(pulseCell("pulseCpu", "CPU", false), weightedMargins(0, 0, 5, 0));
        pulseRow.addView(pulseCell("pulseGpu", "GPU", false), weightedMargins(0, 0, 5, 0));
        pulseRow.addView(pulseCell("pulseTemp", "TEMP", false), weightedMargins(0, 0, 6, 0));
        Button hudBtn = button(companionTelemetryExpanded ? "HUD ▲" : "HUD ▼");
        hudBtn.setTextSize(8);
        hudBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        hudBtn.setTextColor(companionTelemetryExpanded ? BG : ACCENT);
        hudBtn.setBackground(interactiveBackground(companionTelemetryExpanded ? ACCENT : RAISED, 14, companionTelemetryExpanded ? Color.TRANSPARENT : Color.argb(90, 157, 255, 59), 1, Color.argb(48, 157, 255, 59)));
        pulseRow.addView(hudBtn, new LinearLayout.LayoutParams(-2, dp(38)));
        stageCard.addView(pulseRow);
        page.addView(stageCard, margins(-1, 16, -1, 16));

        // Telemetria completa expandivel sob demanda pelo botao HUD (acima das 3 abas)
        performancePanel = column();
        page.addView(performancePanel, margins(-1, 0, -1, 14));
        addPerformancePanel(performancePanel);
        performancePanel.setVisibility(companionTelemetryExpanded ? View.VISIBLE : View.GONE);
        hudBtn.setOnClickListener(v -> {
            if (page.isAttachedToWindow() && animationsEnabled()) {
                TransitionManager.beginDelayedTransition(page, new AutoTransition().setDuration(180L));
            }
            companionTelemetryExpanded = !companionTelemetryExpanded;
            hudBtn.setText(companionTelemetryExpanded ? "HUD ▲" : "HUD ▼");
            hudBtn.setTextColor(companionTelemetryExpanded ? BG : ACCENT);
            hudBtn.setBackground(interactiveBackground(companionTelemetryExpanded ? ACCENT : RAISED, 14, companionTelemetryExpanded ? Color.TRANSPARENT : Color.argb(90, 157, 255, 59), 1, Color.argb(48, 157, 255, 59)));
            if (performancePanel != null) performancePanel.setVisibility(companionTelemetryExpanded ? View.VISIBLE : View.GONE);
        });

        // Contagem previa para barra de modos editorial (CONTROLE / CADERNO / MOMENTS)
        final List<Moment> allMoments = momentRepository.all();
        final List<Game> recentNoteGames = new ArrayList<>();
        for (Game g : games) {
            if (recentNoteGames.size() >= 4) break;
            if (bridgeClient.hasCompanionNotes(g)) recentNoteGames.add(g);
        }

        // Barra de modos editorial com sublinhado lime 2dp (estilo titlebar Desktop)
        LinearLayout modeBar = column();
        LinearLayout modeButtonsRow = row();
        String[] modeNames = {"CONTROLE", "CADERNO", "MOMENTS"};
        if (companionWorkspaceTab < 0 || companionWorkspaceTab > 2) companionWorkspaceTab = 0;
        final Button[] modeBtns = new Button[3];
        final View[] modeBars = new View[3];
        for (int i = 0; i < 3; i++) {
            LinearLayout tabCol = column();
            String label = modeNames[i];
            if (i == 2 && !allMoments.isEmpty()) label += " (" + allMoments.size() + ")";
            if (i == 1 && !hasActiveSession && !recentNoteGames.isEmpty()) label += " (" + recentNoteGames.size() + ")";
            Button mb = button(label);
            mb.setTextSize(9);
            mb.setBackground(interactiveBackground(Color.TRANSPARENT, 6, Color.TRANSPARENT, 0, Color.argb(48, 157, 255, 59)));
            attachFocusHighlight(mb);
            mb.setPadding(dp(4), dp(8), dp(4), dp(8));
            View bar = new View(this);
            bar.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(2)));
            tabCol.addView(mb, new LinearLayout.LayoutParams(-1, -2));
            tabCol.addView(bar);
            modeBtns[i] = mb;
            modeBars[i] = bar;
            modeButtonsRow.addView(tabCol, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        modeBar.addView(modeButtonsRow);
        View hairline = new View(this);
        hairline.setBackgroundColor(LINE);
        modeBar.addView(hairline, new LinearLayout.LayoutParams(-1, dp(1)));
        page.addView(modeBar, margins(-1, 0, -1, 16));

        // Os 3 workspaces permanecem montados em memoria (alternando visibilidade) para nao descartar rascunhos
        LinearLayout controlPane = column();
        LinearLayout notesPane = column();
        LinearLayout momentsPane = column();
        page.addView(controlPane);
        page.addView(notesPane);
        page.addView(momentsPane);

        final boolean[] workspaceInitialized = {false};
        Runnable applyWorkspaceTab = () -> {
            if (workspaceInitialized[0] && page.isAttachedToWindow() && animationsEnabled()) {
                TransitionManager.beginDelayedTransition(page, new AutoTransition().setDuration(160L));
            }
            workspaceInitialized[0] = true;
            for (int i = 0; i < 3; i++) {
                boolean active = (i == companionWorkspaceTab);
                modeBtns[i].setTextColor(active ? TEXT : MUTED);
                modeBars[i].setBackgroundColor(active ? ACCENT : Color.TRANSPARENT);
            }
            controlPane.setVisibility(companionWorkspaceTab == 0 ? View.VISIBLE : View.GONE);
            notesPane.setVisibility(companionWorkspaceTab == 1 ? View.VISIBLE : View.GONE);
            momentsPane.setVisibility(companionWorkspaceTab == 2 ? View.VISIBLE : View.GONE);
        };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            modeBtns[i].setOnClickListener(v -> { companionWorkspaceTab = idx; applyWorkspaceTab.run(); });
        }

        // === ABA 0: CONTROLE ===
        controlPane.addView(sectionHeading("AÇÕES DE SOFÁ", "", null), margins(-1, 0, -1, 8));
        Button capture = primaryButton("TIRAR PRINT");
        capture.setEnabled(hasActiveSession && isOnline);
        capture.setAlpha(hasActiveSession && isOnline ? 1f : .45f);
        if (hasActiveSession) {
            final Game captureTarget = activeGame;
            capture.setOnClickListener(v -> captureMoment(captureTarget, capture));
        } else {
            capture.setOnClickListener(v -> Toast.makeText(this, "Inicie um jogo no PC para capturar a tela.", Toast.LENGTH_SHORT).show());
        }
        controlPane.addView(capture, margins(-1, 0, -1, 8, 48));
        if (!hasActiveSession || !isOnline) {
            controlPane.addView(text(isOnline ? "Inicie um jogo pelo launcher para liberar a captura de tela." : "Conecte este celular ao launcher para capturar a tela do jogo.", 9, MUTED, false), margins(-1, 0, -1, 10));
        }

        LinearLayout quickActions = row();
        Button computerLibrary = button("TROCAR JOGO");
        computerLibrary.setTextSize(9);
        computerLibrary.setTextColor(TEXT);
        computerLibrary.setBackground(interactiveBackground(SURFACE, 10, LINE, 1, Color.argb(48, 157, 255, 59)));
        computerLibrary.setOnClickListener(v -> openCompanionLibrary());
        boolean hasTrackpad = bridgeClient.isRemoteTrackpadSupported();
        if (hasTrackpad) {
            quickActions.addView(computerLibrary, new LinearLayout.LayoutParams(0, dp(46), 1f));
            ((LinearLayout.LayoutParams) computerLibrary.getLayoutParams()).setMargins(0, 0, dp(5), 0);
            Button trackpadButton = button(bridgeClient.isRemoteInputEnabled() ? "TRACKPAD · ATIVO" : "TRACKPAD (OPT-IN)");
            trackpadButton.setTextSize(9);
            trackpadButton.setTextColor(bridgeClient.isRemoteInputEnabled() ? ACCENT : TEXT);
            trackpadButton.setBackground(interactiveBackground(SURFACE, 10, bridgeClient.isRemoteInputEnabled() ? Color.argb(95, 157, 255, 59) : LINE, 1, Color.argb(48, 157, 255, 59)));
            trackpadButton.setOnClickListener(v -> openCompanionTrackpad());
            quickActions.addView(trackpadButton, new LinearLayout.LayoutParams(0, dp(46), 1f));
            ((LinearLayout.LayoutParams) trackpadButton.getLayoutParams()).setMargins(dp(5), 0, 0, 0);
        } else {
            quickActions.addView(computerLibrary, new LinearLayout.LayoutParams(-1, dp(46)));
        }
        controlPane.addView(quickActions, margins(-1, 0, -1, 14));

        // Acesso rapido ao Caderno na aba Controle
        Game noteCardTarget = hasActiveSession ? activeGame : (recentNoteGames.isEmpty() ? null : recentNoteGames.get(0));
        if (noteCardTarget != null) {
            org.json.JSONObject targetNotes = bridgeClient.companionNotes(noteCardTarget);
            String previewLine = firstCompanionNotePreview(targetNotes);
            LinearLayout quickNote = row();
            quickNote.setGravity(Gravity.CENTER_VERTICAL);
            quickNote.setPadding(dp(12), dp(12), dp(12), dp(12));
            quickNote.setBackground(interactiveBackground(SURFACE, 14, LINE, 1, Color.argb(48, 157, 255, 59)));
            attachPressScale(quickNote);
            attachFocusHighlight(quickNote);
            LinearLayout qCopy = column();
            qCopy.addView(eyebrow(hasActiveSession ? "CADERNO DA SESSÃO" : "ÚLTIMA ANOTAÇÃO · " + noteCardTarget.title));
            qCopy.addView(text(previewLine.isEmpty() ? "Toque para registrar onde parou, objetivos ou dicas." : previewLine, 11, previewLine.isEmpty() ? MUTED : TEXT, false), margins(-1, 4, -1, 0));
            quickNote.addView(qCopy, weightedMargins(0, 0, 8, 0));
            quickNote.addView(text("›", 18, MUTED, true));
            quickNote.setOnClickListener(v -> {
                if (hasActiveSession) {
                    companionWorkspaceTab = 1;
                    applyWorkspaceTab.run();
                } else {
                    showDetails(noteCardTarget);
                }
            });
            controlPane.addView(quickNote, margins(-1, 0, -1, 14));
        }

        controlPane.addView(sectionHeading("BRUMMOMENTS", allMoments.isEmpty() ? "" : allMoments.size() + " CAPTURAS", null), margins(-1, 4, -1, 10));
        if (!allMoments.isEmpty()) {
            HorizontalScrollView momentScroll = new HorizontalScrollView(this);
            momentScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout strip = row();
            momentScroll.addView(strip);
            int limit = Math.min(6, allMoments.size());
            for (int i = 0; i < limit; i++) {
                strip.addView(buildMomentTile(allMoments.get(i)), margins(172, 0, 10, 0));
            }
            controlPane.addView(momentScroll, margins(-1, 0, -1, 10));
        }
        Button galleryCtrl = button(allMoments.isEmpty() ? "ABRIR BRUMMOMENTS (GALERIA OFFLINE)" : "VER GALERIA COMPLETA (" + allMoments.size() + ")");
        galleryCtrl.setTextSize(9);
        galleryCtrl.setTextColor(TEXT);
        galleryCtrl.setBackground(interactiveBackground(SURFACE, 12, LINE, 1, Color.argb(48, 157, 255, 59)));
        galleryCtrl.setOnClickListener(v -> openMomentsFrom("companion"));
        controlPane.addView(galleryCtrl, margins(-1, 0, -1, 0, 48));

        // === ABA 1: CADERNO ===
        if (!hasActiveSession) {
            notesPane.addView(sectionHeading("ANOTAÇÕES RECENTES", "", null), margins(-1, 0, -1, 10));
            if (recentNoteGames.isEmpty()) {
                notesPane.addView(text("Nenhuma anotação criada ainda. Suas anotações salvas aparecerão aqui offline.", 10, MUTED, false));
            } else {
                for (Game game : recentNoteGames) {
                    org.json.JSONObject gNotes = bridgeClient.companionNotes(game);
                    String preview = firstCompanionNotePreview(gNotes);
                    LinearLayout noteRow = row(); noteRow.setGravity(Gravity.CENTER_VERTICAL); noteRow.setPadding(dp(12), dp(12), dp(12), dp(12)); noteRow.setBackground(interactiveBackground(SURFACE, 14, LINE, 1, Color.argb(48, 157, 255, 59))); attachPressScale(noteRow); attachFocusHighlight(noteRow);
                    noteRow.addView(cover(game, 46, 64), new LinearLayout.LayoutParams(dp(46), dp(64)));
                    LinearLayout copy = column();
                    copy.addView(text(game.title, 12, TEXT, true));
                    if (!preview.isEmpty()) copy.addView(text(preview, 9, MUTED, false), margins(-1, 3, -1, 0));
                    copy.addView(text("OFFLINE · TOCAR PARA EDITAR", 7, ACCENT, true), margins(-1, 4, -1, 0));
                    noteRow.addView(copy, weightedMargins(12, 0, 6, 0));
                    noteRow.setOnClickListener(v -> showDetails(game));
                    notesPane.addView(noteRow, margins(-1, 0, -1, 8));
                }
            }
        } else {
            final Game game = activeGame;
            org.json.JSONObject notes = bridgeClient.companionNotes(game);
            boolean pending = notes.optBoolean("pending", false);
            boolean conflict = notes.optBoolean("conflict", false);
            LinearLayout notesHeader = row();
            notesHeader.setGravity(Gravity.CENTER_VERTICAL);
            notesHeader.addView(eyebrow("CADERNO DA SESSÃO"), new LinearLayout.LayoutParams(0, -2, 1f));
            String noteState = conflict ? "CONFLITO" : pending ? "PENDENTE" : "SINCRONIZADO";
            int badgeTone = conflict ? Color.rgb(255, 184, 77) : pending ? MUTED : ACCENT;
            TextView statePill = text(noteState, 7, badgeTone, true);
            statePill.setPadding(dp(8), dp(3), dp(8), dp(3));
            statePill.setBackground(background(RAISED, 10, Color.TRANSPARENT, 0));
            notesHeader.addView(statePill);
            notesPane.addView(notesHeader, margins(-1, 0, -1, 10));

            EditText whereStopped = companionEditor("ONDE PAREI", notes.optString("whereStopped", ""), "Ex.: antes do chefe, na entrada da cidade...");
            EditText objectives = companionEditor("OBJETIVOS", notes.optString("objectives", ""), "Missões, itens e próximos passos...");
            EditText tips = companionEditor("DICAS", notes.optString("tips", ""), "Estratégias e lembretes pessoais...");
            EditText commands = companionEditor("COMANDOS", notes.optString("commands", ""), "Atalhos, combinações e controles...");

            computerLibrary.setOnClickListener(v -> {
                if (!whereStopped.getText().toString().equals(notes.optString("whereStopped", ""))
                        || !objectives.getText().toString().equals(notes.optString("objectives", ""))
                        || !tips.getText().toString().equals(notes.optString("tips", ""))
                        || !commands.getText().toString().equals(notes.optString("commands", ""))) {
                    Toast.makeText(this, "Salve suas anotações antes de trocar de jogo.", Toast.LENGTH_LONG).show();
                    return;
                }
                openCompanionLibrary();
            });

            String[] tabLabels = {"ONDE PAREI", "OBJETIVOS", "DICAS", "COMANDOS"};
            EditText[] editors = {whereStopped, objectives, tips, commands};
            if (companionNoteTab < 0 || companionNoteTab >= editors.length) companionNoteTab = 0;
            if (editors[companionNoteTab].getText().toString().trim().isEmpty()) {
                for (int i = 0; i < editors.length; i++) {
                    if (!editors[i].getText().toString().trim().isEmpty()) { companionNoteTab = i; break; }
                }
            }

            HorizontalScrollView tabBarScroll = new HorizontalScrollView(this);
            tabBarScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout tabRow = row();
            tabBarScroll.addView(tabRow);
            Button[] tabButtons = new Button[4];
            View[] tabBars = new View[4];
            TextView activeLabel = text(tabLabels[companionNoteTab], 8, ACCENT, true);
            LinearLayout editorCard = column();
            editorCard.setPadding(dp(12), dp(12), dp(12), dp(12));
            editorCard.setBackground(background(SURFACE, 14, LINE, 1));
            final boolean[] noteTabsInitialized = {false};
            Runnable refreshTabs = () -> {
                if (noteTabsInitialized[0] && editorCard.isAttachedToWindow() && animationsEnabled()) {
                    TransitionManager.beginDelayedTransition(editorCard, new AutoTransition().setDuration(140L));
                }
                noteTabsInitialized[0] = true;
                for (int i = 0; i < tabButtons.length; i++) {
                    boolean selected = (i == companionNoteTab);
                    boolean filled = !editors[i].getText().toString().trim().isEmpty();
                    Button tb = tabButtons[i];
                    tb.setText(filled ? tabLabels[i] + " ●" : tabLabels[i]);
                    tb.setTextColor(selected ? TEXT : MUTED);
                    tabBars[i].setBackgroundColor(selected ? ACCENT : Color.TRANSPARENT);
                    editors[i].setVisibility(selected ? View.VISIBLE : View.GONE);
                }
                activeLabel.setText(tabLabels[companionNoteTab]);
            };
            for (int i = 0; i < tabLabels.length; i++) {
                final int idx = i;
                LinearLayout tCol = column();
                Button tb = button(tabLabels[i]);
                tb.setTextSize(8);
                tb.setBackground(interactiveBackground(Color.TRANSPARENT, 6, Color.TRANSPARENT, 0, Color.argb(48, 157, 255, 59)));
                attachFocusHighlight(tb);
                tb.setPadding(dp(10), dp(7), dp(10), dp(7));
                tb.setOnClickListener(v -> { companionNoteTab = idx; refreshTabs.run(); });
                View tBar = new View(this);
                tBar.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(2)));
                tCol.addView(tb);
                tCol.addView(tBar);
                tabButtons[i] = tb;
                tabBars[i] = tBar;
                tabRow.addView(tCol, margins(-2, 0, 10, 0));
            }
            notesPane.addView(tabBarScroll, margins(-1, 0, -1, 10));

            // Barra de carimbos rapidos de 1 toque ([ ] Tarefa, • Ponto, Hora)
            LinearLayout stampRow = row();
            String[][] stamps = {{"checklist", "[ ] Tarefa"}, {"checkpoint", "• Ponto"}, {"timestamp", "Hora"}};
            for (String[] sp : stamps) {
                Button sb = button(sp[1]);
                sb.setTextSize(8);
                sb.setTextColor(TEXT);
                sb.setPadding(dp(10), dp(6), dp(10), dp(6));
                sb.setBackground(interactiveBackground(SURFACE, 14, LINE, 1, Color.argb(48, 157, 255, 59)));
                sb.setOnClickListener(v -> {
                    EditText ed = editors[companionNoteTab];
                    String next = MobileUiRules.appendCompanionNoteStamp(ed.getText().toString(), sp[0]);
                    ed.setText(next);
                    ed.setSelection(next.length());
                    refreshTabs.run();
                });
                stampRow.addView(sb, margins(-2, 0, 8, 0, 32));
            }
            notesPane.addView(stampRow, margins(-1, 0, -1, 10));

            editorCard.addView(activeLabel, margins(-1, 0, -1, 8));
            for (EditText ed : editors) editorCard.addView(ed);
            refreshTabs.run();
            notesPane.addView(editorCard);

            TextView saveState = text("Cada seção aceita até 6.000 caracteres.", 8, MUTED, false);
            notesPane.addView(saveState, margins(-1, 10, -1, 8));
            Button save = primaryButton("SALVAR NO BRUMCOMPANION");
            save.setOnClickListener(v -> saveCompanionDraft(game, whereStopped, objectives, tips, commands, false, saveState));
            notesPane.addView(save, new LinearLayout.LayoutParams(-1, dp(50)));
            if (conflict) {
                Button resolve = button("RESOLVER CONFLITO"); resolve.setTextSize(8); resolve.setTextColor(Color.rgb(255, 184, 77)); resolve.setBackground(background(SURFACE, 10, Color.rgb(255, 184, 77), 1));
                resolve.setOnClickListener(v -> showCompanionConflict(game, whereStopped, objectives, tips, commands, saveState));
                notesPane.addView(resolve, margins(-1, 8, -1, 0, 48));
            }
        }

        // === ABA 2: MOMENTS ===
        Button captureMoments = primaryButton("TIRAR PRINT");
        captureMoments.setEnabled(hasActiveSession && isOnline);
        captureMoments.setAlpha(hasActiveSession && isOnline ? 1f : .45f);
        if (hasActiveSession) {
            final Game captureTarget = activeGame;
            captureMoments.setOnClickListener(v -> captureMoment(captureTarget, captureMoments));
        } else {
            captureMoments.setOnClickListener(v -> Toast.makeText(this, "Inicie um jogo no PC para capturar a tela.", Toast.LENGTH_SHORT).show());
        }
        momentsPane.addView(captureMoments, margins(-1, 0, -1, 12, 48));
        if (allMoments.isEmpty()) {
            momentsPane.addView(text("Sua galeria está vazia. Inicie um jogo no computador para capturar momentos.", 10, MUTED, false), margins(-1, 0, -1, 12));
        } else {
            int limit = Math.min(6, allMoments.size());
            for (int i = 0; i < limit; i += 2) {
                LinearLayout gridRow = row();
                gridRow.addView(buildMomentTile(allMoments.get(i)), weightedMargins(0, 0, 5, 0));
                if (i + 1 < limit) {
                    gridRow.addView(buildMomentTile(allMoments.get(i + 1)), weightedMargins(5, 0, 0, 0));
                } else {
                    gridRow.addView(new View(this), weightedMargins(5, 0, 0, 0));
                }
                momentsPane.addView(gridRow, margins(-1, 0, -1, 10));
            }
        }
        Button galleryTabBtn = button(allMoments.isEmpty() ? "ABRIR BRUMMOMENTS (GALERIA OFFLINE)" : "VER GALERIA COMPLETA (" + allMoments.size() + ")");
        galleryTabBtn.setTextSize(9);
        galleryTabBtn.setTextColor(TEXT);
        galleryTabBtn.setBackground(interactiveBackground(SURFACE, 12, LINE, 1, Color.argb(48, 157, 255, 59)));
        galleryTabBtn.setOnClickListener(v -> openMomentsFrom("companion"));
        momentsPane.addView(galleryTabBtn, margins(-1, 2, -1, 0, 48));

        applyWorkspaceTab.run();
        refreshPerformanceValues();
        page.addView(space(34)); setScreen("companion", scroll);
    }

    private View pulseCell(String key, String label, boolean highlight) {
        LinearLayout cell = column();
        cell.setPadding(dp(8), dp(6), dp(8), dp(6));
        cell.setBackground(background(RAISED, 9, LINE, 1));
        TextView lbl = text(label, 7, MUTED, true);
        lbl.setLetterSpacing(.10f);
        cell.addView(lbl);
        TextView val = text("—", 12, highlight ? ACCENT : TEXT, true);
        performanceValues.put(key, val);
        cell.addView(val, margins(-1, 1, -1, 0));
        return cell;
    }

    private LinearLayout buildMomentTile(Moment m) {
        LinearLayout tile = column();
        tile.setPadding(dp(8), dp(8), dp(8), dp(10));
        tile.setBackground(interactiveBackground(SURFACE, 12, LINE, 1, Color.argb(48, 157, 255, 59)));
        attachPressScale(tile);
        attachFocusHighlight(tile);
        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(RAISED);
        loadMomentPreviewAsync(thumb, m.imagePath);
        tile.addView(thumb, new LinearLayout.LayoutParams(-1, dp(88)));
        TextView mTitle = text(m.gameTitle, 11, TEXT, true); mTitle.setMaxLines(1);
        tile.addView(mTitle, margins(-1, 7, -1, 2));
        TextView mSub = text(m.location.isEmpty() ? m.category : m.location, 8, ACCENT, true); mSub.setMaxLines(1);
        tile.addView(mSub);
        tile.setOnClickListener(v -> showEditMomentDialog(m));
        return tile;
    }

    private String firstCompanionNotePreview(org.json.JSONObject notes) {
        if (notes == null) return "";
        String[] keys = {"whereStopped", "objectives", "tips", "commands"};
        String[] names = {"Onde parei", "Objetivos", "Dicas", "Comandos"};
        for (int i = 0; i < keys.length; i++) {
            String raw = notes.optString(keys[i], "").trim();
            if (!raw.isEmpty()) {
                String firstLine = raw.split("\\R")[0].trim();
                return names[i] + ": " + firstLine;
            }
        }
        return "";
    }

    private void addPerformancePanel(LinearLayout page) {
        boolean detailed = getSharedPreferences("brum_companion", MODE_PRIVATE).getBoolean("performance_detailed", false);
        page.addView(sectionHeading("DESEMPENHO", detailed ? "VISÃO SIMPLES" : "DETALHES", v -> {
            getSharedPreferences("brum_companion", MODE_PRIVATE).edit().putBoolean("performance_detailed", !detailed).apply(); showCompanion();
        }), margins(-1, 4, -1, 6));
        TextView perfStatus = text("Aguardando medições ao vivo do computador…", 9, MUTED, true);
        performanceValues.put("perfStatus", perfStatus);
        page.addView(perfStatus, margins(-1, 0, -1, 10));
        LinearLayout first = row();
        first.addView(performanceMetricCard("cpu", "CPU"), weightedMargins(0, 0, 5, 0));
        first.addView(performanceMetricCard("gpuTemp", "TEMP. GPU"), weightedMargins(5, 0, 0, 0));
        page.addView(first);
        LinearLayout second = row();
        second.addView(performanceMetricCard("gpu", "USO GPU"), weightedMargins(0, 8, 5, 0));
        second.addView(performanceMetricCard("fps", "FPS"), weightedMargins(5, 8, 0, 0));
        page.addView(second);
        if (detailed) {
            LinearLayout third = row();
            third.addView(performanceMetricCard("ram", "RAM"), weightedMargins(0, 8, 5, 0));
            third.addView(performanceMetricCard("vram", "VRAM"), weightedMargins(5, 8, 0, 0));
            page.addView(third);
            LinearLayout fourth = row();
            fourth.addView(performanceMetricCard("gameCpu", "CPU DO JOGO"), weightedMargins(0, 8, 5, 0));
            fourth.addView(performanceMetricCard("gameRam", "RAM DO JOGO"), weightedMargins(5, 8, 0, 0));
            page.addView(fourth);
            org.json.JSONObject cpu = performance.optJSONObject("cpu"); org.json.JSONObject gpu = performance.optJSONObject("gpu");
            String detail = "CPU TEMP. · " + (cpu != null && !cpu.isNull("temperatureC") ? metricNumber(cpu.optDouble("temperatureC"), " °C") : "sensor indisponível")
                + "\nGPU · " + (gpu == null ? "indisponível" : gpu.optString("name", "indisponível"));
            TextView sessionDetail = text(detail, 8, MUTED, false); performanceValues.put("sessionDetail", sessionDetail);
            page.addView(sessionDetail, margins(-1, 9, -1, 0));
        }
        refreshPerformanceValues();
    }

    private View performanceMetricCard(String key, String label) {
        LinearLayout card = column(); card.setPadding(dp(12), dp(12), dp(12), dp(12)); card.setBackground(background(SURFACE, 12, LINE, 1));
        TextView small = text(label, 7, MUTED, true); small.setLetterSpacing(.12f); card.addView(small, margins(-1, 0, -1, 5));
        TextView value = text("—", 19, TEXT, true); performanceValues.put(key, value); card.addView(value); return card;
    }

    private void refreshPerformanceValues() {
        if (performancePanel != null) {
            performancePanel.setVisibility(companionTelemetryExpanded ? View.VISIBLE : View.GONE);
        }
        if (performanceValues.isEmpty()) return;
        boolean live = performanceLive.isLive(companion.optString("gameId", ""), SystemClock.elapsedRealtime());
        TextView perfStatus = performanceValues.get("perfStatus");
        if (perfStatus != null) {
            if (live) {
                perfStatus.setText("● RECEBENDO MEDIÇÕES AO VIVO");
                perfStatus.setTextColor(ACCENT);
            } else if ("connected".equals(syncState)) {
                perfStatus.setText("Aguardando medições ao vivo do computador…");
                perfStatus.setTextColor(MUTED);
            } else {
                perfStatus.setText("Offline / sessão ociosa");
                perfStatus.setTextColor(MUTED);
            }
        }
        if (!live) {
            setPerformanceValue("pulseFps", "—");
            setPerformanceValue("pulseCpu", "—");
            setPerformanceValue("pulseGpu", "—");
            setPerformanceValue("pulseTemp", "—");
            setPerformanceValue("cpu", "—");
            setPerformanceValue("gpuTemp", "—");
            setPerformanceValue("gpu", "—");
            setPerformanceValue("fps", "—");
            setPerformanceValue("ram", "—");
            setPerformanceValue("vram", "—");
            setPerformanceValue("gameCpu", "—");
            setPerformanceValue("gameRam", "—");
            TextView sessionDetail = performanceValues.get("sessionDetail");
            if (sessionDetail != null) {
                sessionDetail.setText("connected".equals(syncState)
                        ? "Aguardando medições ao vivo do computador…"
                        : "Offline / sessão ociosa");
            }
            return;
        }
        org.json.JSONObject cpu = performance.optJSONObject("cpu"); org.json.JSONObject gpu = performance.optJSONObject("gpu");
        org.json.JSONObject memory = performance.optJSONObject("memory"); org.json.JSONObject process = performance.optJSONObject("process"); org.json.JSONObject fps = performance.optJSONObject("fps");
        String cpuStr = availableNumber(cpu, "usagePercent", "%");
        String gpuTempStr = availableNumber(gpu, "temperatureC", " °C");
        String gpuStr = availableNumber(gpu, "usagePercent", "%");
        String fpsStr = fps != null && fps.optBoolean("available", false) && !fps.isNull("value") ? metricNumber(fps.optDouble("value"), "") : "INDISP.";
        setPerformanceValue("pulseFps", "INDISP.".equals(fpsStr) ? "—" : fpsStr);
        setPerformanceValue("pulseCpu", "INDISP.".equals(cpuStr) ? "—" : cpuStr);
        setPerformanceValue("pulseGpu", "INDISP.".equals(gpuStr) ? "—" : gpuStr);
        setPerformanceValue("pulseTemp", availableNumber(gpu, "temperatureC", "°").replace("INDISP.", "—"));
        setPerformanceValue("cpu", cpuStr);
        setPerformanceValue("gpuTemp", gpuTempStr);
        setPerformanceValue("gpu", gpuStr);
        setPerformanceValue("fps", fpsStr);
        setPerformanceValue("ram", memory != null && memory.optBoolean("available", false) ? bytesPair(memory.optDouble("usedBytes"), memory.optDouble("totalBytes")) : "INDISP.");
        setPerformanceValue("vram", gpu != null && gpu.optBoolean("available", false) && !gpu.isNull("memoryUsedBytes") ? bytesPair(gpu.optDouble("memoryUsedBytes"), gpu.optDouble("memoryTotalBytes")) : "INDISP.");
        setPerformanceValue("gameCpu", availableNumber(process, "cpuPercent", "%"));
        setPerformanceValue("gameRam", process != null && process.optBoolean("available", false) && !process.isNull("ramBytes") ? bytesShort(process.optDouble("ramBytes")) : "INDISP.");
        TextView sessionDetail = performanceValues.get("sessionDetail");
        if (sessionDetail != null) {
            long seconds = Math.max(0L, performance.optLong("sessionSeconds", 0L));
            String duration = String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60);
            String cpuTemperature = cpu != null && !cpu.isNull("temperatureC") ? metricNumber(cpu.optDouble("temperatureC"), " °C") : "sensor indisponível";
            sessionDetail.setText("SESSÃO · " + duration + "\nCPU TEMP. · " + cpuTemperature + "\nGPU · " + (gpu == null ? "indisponível" : gpu.optString("name", "indisponível")));
        }
    }

    private String availableNumber(org.json.JSONObject object, String key, String suffix) {
        return object != null && object.optBoolean("available", false) && !object.isNull(key) ? metricNumber(object.optDouble(key), suffix) : "INDISP.";
    }
    private String metricNumber(double value, String suffix) { return String.format(Locale.ROOT, value >= 100 ? "%.0f%s" : "%.1f%s", value, suffix); }
    private String bytesShort(double value) { return value <= 0 ? "0 MB" : value >= 1073741824d ? String.format(Locale.ROOT, "%.1f GB", value / 1073741824d) : String.format(Locale.ROOT, "%.0f MB", value / 1048576d); }
    private String bytesPair(double used, double total) { return bytesShort(used) + " / " + bytesShort(total); }
    private void setPerformanceValue(String key, String value) { TextView view = performanceValues.get(key); if (view != null) view.setText(value); }

    private void captureMoment(Game game, Button button) {
        button.setEnabled(false); button.setText("CAPTURANDO...");
        bridgeClient.captureMoment(game, new BridgeClient.MomentCallback() {
            @Override public void onCaptured(byte[] png, org.json.JSONObject metadata) {
                button.setEnabled(true); button.setText("TIRAR PRINT"); showMomentMetadataDialog(png, metadata);
            }
            @Override public void onError(String error) {
                button.setEnabled(true); button.setText("TIRAR PRINT"); Toast.makeText(MainActivity.this, error, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showMomentMetadataDialog(byte[] png, org.json.JSONObject metadata) {
        LinearLayout form = column(); form.setPadding(dp(20), dp(5), dp(20), 0);
        EditText location = pairingField("LOCALIZAÇÃO · Ex.: Castelo, sala do chefe", "");
        EditText note = companionEditor("ANOTAÇÃO", "", "O que aconteceu ou por que voltar aqui?");
        EditText category = pairingField("CATEGORIA · Bonito, engraçado, segredo...", "MOMENTO");
        form.addView(location, margins(-1, 0, -1, 8, 48)); form.addView(note, margins(-1, 0, -1, 8)); form.addView(category, margins(-1, 0, -1, 0, 48));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("SALVAR BRUMMOMENT").setView(form)
            .setNegativeButton("DESCARTAR", null).setPositiveButton("SALVAR", null).create();
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    momentRepository.save(png, metadata, location.getText().toString(), note.getText().toString(), category.getText().toString());
                    dialog.dismiss(); Toast.makeText(this, "Momento salvo na galeria offline.", Toast.LENGTH_LONG).show(); openMomentsFrom("companion");
                } catch (Exception error) { note.setError("Não foi possível salvar este momento."); }
            });
        });
        dialog.show();
    }

    private void showNotifications() {
        ScrollView scroll = scroll(); LinearLayout page = page(); scroll.addView(page);
        page.addView(backHeader("CENTRAL BRUM", this::showHome));
        page.addView(text("Notificações", 29, TEXT, true), margins(-1, 24, -1, 7));
        page.addView(text("Conquistas, sessões, saves, instalações e avisos do launcher.", 10, MUTED, false));
        int unread = Math.max(0, notificationSnapshot.optInt("unread", 0));
        page.addView(sectionHeading(unread > 0 ? unread + (unread == 1 ? " NÃO LIDA" : " NÃO LIDAS") : "TUDO EM DIA", unread > 0 ? "MARCAR TODAS" : "", v -> {
            bridgeClient.markNotificationRead("", true, new BridgeClient.NotificationCallback() {
                @Override public void onSuccess(int remaining) {
                    try {
                        notificationSnapshot.put("unread", remaining);
                        org.json.JSONArray current = notificationSnapshot.optJSONArray("entries");
                        if (current != null) for (int i = 0; i < current.length(); i++) if (current.optJSONObject(i) != null) current.optJSONObject(i).put("readAt", "agora");
                    } catch (Exception ignored) {}
                    showNotifications();
                }
                @Override public void onError(String message) { Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show(); }
            });
        }), margins(-1, 28, -1, 12));
        org.json.JSONArray entries = notificationSnapshot.optJSONArray("entries");
        if (entries == null || entries.length() == 0) {
            LinearLayout empty = column(); empty.setPadding(dp(18), dp(20), dp(18), dp(20)); empty.setBackground(background(SURFACE, 4, LINE, 1));
            empty.addView(eyebrow("NENHUMA NOTIFICAÇÃO"));
            empty.addView(text(bridgeClient.isConfigured() ? "Quando algo importante acontecer no launcher, aparecerá aqui." : "Conecte-se ao launcher atualizado para sincronizar sua central.", 10, MUTED, false), margins(-1, 9, -1, 0));
            page.addView(empty);
        } else {
            Set<String> shownNotifications = new LinkedHashSet<>();
            int shownCount = 0;
            for (int index = 0; index < entries.length(); index++) {
                org.json.JSONObject item = entries.optJSONObject(index);
                if (item == null) continue;
                String signature = item.optString("category") + "|" + item.optString("title") + "|" + item.optString("message") + "|" + item.optString("gameId");
                if (!shownNotifications.add(signature) || shownCount++ >= 80) continue;
                String id = item.optString("id", "");
                String gameId = item.optString("gameId", "");
                boolean read = !item.optString("readAt", "").isEmpty();
                String severity = item.optString("severity", "info");
                int tone = "error".equals(severity) ? Color.rgb(255, 91, 91) : "warning".equals(severity) ? Color.rgb(255, 176, 66) : "success".equals(severity) ? ACCENT : Color.rgb(74, 203, 255);
                LinearLayout card = column(); card.setPadding(dp(15), dp(14), dp(15), dp(14)); card.setBackground(background(SURFACE, 4, read ? LINE : Color.argb(105, 157, 255, 59), 1));
                LinearLayout top = row(); top.setGravity(Gravity.CENTER_VERTICAL);
                TextView category = text(item.optString("category", "AVISO").toUpperCase(Locale.ROOT), 7, tone, true); category.setLetterSpacing(.14f);
                top.addView(category, new LinearLayout.LayoutParams(0, -2, 1));
                if (!read) top.addView(text("●", 11, ACCENT, true));
                card.addView(top);
                card.addView(text(item.optString("title", "BRUMCLASSICS"), 15, TEXT, true), margins(-1, 8, -1, 0));
                String message = item.optString("message", ""); if (!message.isEmpty()) card.addView(text(message, 10, MUTED, false), margins(-1, 6, -1, 0));
                String gameTitle = item.optString("gameTitle", "");
                String when = notificationTime(item.optString("createdAt", ""));
                if (!gameTitle.isEmpty() || !when.isEmpty()) card.addView(text(gameTitle + (!gameTitle.isEmpty() && !when.isEmpty() ? " · " : "") + when, 7, MUTED, true), margins(-1, 10, -1, 0));
                card.setAlpha(read ? .68f : 1f);
                card.setOnClickListener(v -> {
                    if (!read) bridgeClient.markNotificationRead(id, false, new BridgeClient.NotificationCallback() {
                        @Override public void onSuccess(int remaining) { }
                        @Override public void onError(String error) { Toast.makeText(MainActivity.this, error, Toast.LENGTH_LONG).show(); }
                    });
                    if (!gameId.isEmpty()) for (Game game : games) if (game.id.equals(gameId)) { detailsReturnScreen = "notifications"; showDetails(game); return; }
                });
                page.addView(card, margins(-1, 0, -1, 9));
            }
        }
        page.addView(space(30)); setScreen("notifications", scroll);
    }

    private String notificationTime(String value) {
        if (value == null || value.isEmpty()) return "";
        String clean = value.replace('T', ' ');
        return clean.length() >= 16 ? clean.substring(0, 16) : clean;
    }

    private void openMomentsFrom(String returnScreen) {
        momentsReturnScreen = (returnScreen == null || returnScreen.isEmpty()) ? "companion" : returnScreen;
        showMoments();
    }

    private void showMoments() {
        ScrollView scroll = scroll(); LinearLayout page = page(); scroll.addView(page);
        page.addView(brandHeader("BRUMMOMENTS"));
        page.addView(text("Seus momentos, sempre com você.", 25, TEXT, true), margins(-1, 28, -1, 7));
        page.addView(text("Capturas, localizações e lembranças salvas no celular para consulta offline.", 10, MUTED, false));
        List<Moment> moments = momentRepository.all();
        page.addView(sectionHeading(moments.size() + (moments.size() == 1 ? " MOMENTO" : " MOMENTOS"), "VOLTAR", v -> navigate(momentsReturnScreen)), margins(-1, 30, -1, 12));
        if (moments.isEmpty()) {
            page.addView(text("Abra um jogo, entre no BRUMCOMPANION e toque em CAPTURAR MOMENTO.", 12, MUTED, false), margins(-1, 16, -1, 0));
        }
        for (Moment moment : moments) {
            LinearLayout card = column(); card.setPadding(dp(12), dp(12), dp(12), dp(14)); card.setBackground(background(SURFACE, 12, LINE, 1));
            ImageView image = new ImageView(this); image.setScaleType(ImageView.ScaleType.CENTER_CROP); image.setBackgroundColor(RAISED); loadMomentPreviewAsync(image, moment.imagePath);
            card.addView(image, new LinearLayout.LayoutParams(-1, dp(205)));
            card.addView(eyebrow(moment.category.toUpperCase(Locale.ROOT) + (moment.favorite ? " · ★" : "")), margins(-1, 12, -1, 4));
            card.addView(text(moment.gameTitle, 15, TEXT, true));
            if (!moment.location.isEmpty()) card.addView(text("⌖ " + moment.location, 9, ACCENT, true), margins(-1, 6, -1, 0));
            if (!moment.note.isEmpty()) card.addView(text(moment.note, 10, MUTED, false), margins(-1, 7, -1, 0));
            LinearLayout actions = row();
            Button favorite = button(moment.favorite ? "★ FAVORITO" : "☆ FAVORITAR"); favorite.setTextSize(7); favorite.setTextColor(ACCENT); favorite.setBackground(interactiveBackground(Color.TRANSPARENT, 6, Color.TRANSPARENT, 0, Color.argb(48, 157, 255, 59)));
            favorite.setOnClickListener(v -> { try { momentRepository.update(moment.id, moment.location, moment.note, moment.category, !moment.favorite); showMoments(); } catch (Exception ignored) { } });
            actions.addView(favorite, new LinearLayout.LayoutParams(0, dp(40), 1));
            Button edit = button("EDITAR"); edit.setTextSize(7); edit.setTextColor(TEXT); edit.setBackground(interactiveBackground(Color.TRANSPARENT, 6, Color.TRANSPARENT, 0, Color.argb(48, 157, 255, 59)));
            edit.setOnClickListener(v -> showEditMomentDialog(moment));
            actions.addView(edit, new LinearLayout.LayoutParams(0, dp(40), 1));
            Button remove = button("EXCLUIR"); remove.setTextSize(7); remove.setTextColor(MUTED); remove.setBackground(interactiveBackground(Color.TRANSPARENT, 6, Color.TRANSPARENT, 0, Color.argb(48, 157, 255, 59)));
            remove.setOnClickListener(v -> showDarkDialog(new AlertDialog.Builder(this).setTitle("Excluir este momento?").setMessage("A imagem será removida somente da galeria do celular.")
                .setNegativeButton("CANCELAR", null).setPositiveButton("EXCLUIR", (d, w) -> { try { momentRepository.remove(moment.id); showMoments(); } catch (Exception ignored) { } }).create()));
            actions.addView(remove, new LinearLayout.LayoutParams(0, dp(40), 1)); card.addView(actions, margins(-1, 5, -1, 0));
            page.addView(card, margins(-1, 8, -1, 0));
        }
        page.addView(space(32)); setScreen("moments", scroll);
    }

    private void showEditMomentDialog(Moment moment) {
        if (moment == null) return;
        LinearLayout form = column();
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText location = pairingField("LOCALIZAÇÃO · Ex.: Castelo, sala do chefe", moment.location);
        EditText note = companionEditor("ANOTAÇÃO", moment.note, "O que aconteceu ou por que voltar aqui?");
        EditText category = pairingField("CATEGORIA · Bonito, engraçado, segredo...", moment.category);
        form.addView(location, margins(-1, 0, -1, 8, 48));
        form.addView(note, margins(-1, 0, -1, 8));
        form.addView(category, margins(-1, 0, -1, 0, 48));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("EDITAR BRUMMOMENT")
                .setView(form)
                .setNegativeButton("CANCELAR", null)
                .setPositiveButton("SALVAR", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    momentRepository.update(
                            moment.id,
                            location.getText().toString(),
                            note.getText().toString(),
                            category.getText().toString(),
                            moment.favorite
                    );
                    dialog.dismiss();
                    Toast.makeText(this, "Momento atualizado.", Toast.LENGTH_SHORT).show();
                    showMoments();
                } catch (Exception error) {
                    note.setError("Não foi possível atualizar este momento.");
                }
            });
        });
        dialog.show();
    }

    private void loadMomentPreviewAsync(ImageView target, String path) {
        if (target == null || path == null || path.isEmpty()) return;
        target.setTag(path);
        Bitmap cached = momentThumbCache.get(path);
        if (cached != null && !cached.isRecycled()) {
            target.animate().cancel();
            target.setAlpha(1f);
            target.setImageBitmap(cached);
            return;
        }
        target.setImageBitmap(null);
        badgeExecutor.execute(() -> {
            Bitmap bmp = null;
            try { bmp = decodeMomentPreview(path); } catch (Throwable ignored) {}
            if (bmp == null) return;
            momentThumbCache.put(path, bmp);
            final Bitmap finalBmp = bmp;
            handler.post(() -> {
                if (isFinishing() || isDestroyed() || !path.equals(target.getTag())) return;
                target.setImageBitmap(finalBmp);
                UiMotion.fadeInImage(target, 1f, 160L, this::animationsEnabled);
            });
        });
    }

    private android.graphics.Bitmap decodeMomentPreview(String path) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        int sample = 1;
        while (bounds.outWidth / sample > 1400 || bounds.outHeight / sample > 1400) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(path, options);
    }

    private EditText companionEditor(String label, String value, String hint) {
        EditText editor = new EditText(this);
        editor.setHint(hint); editor.setHintTextColor(MUTED); editor.setTextColor(TEXT); editor.setText(value); editor.setContentDescription(label);
        editor.setTextSize(11); editor.setGravity(Gravity.TOP); editor.setMinLines(3); editor.setMaxLines(8); editor.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6000)});
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editor.setPadding(dp(14), dp(12), dp(14), dp(12)); editor.setBackground(background(SURFACE, 4, LINE, 1));
        return editor;
    }

    private View companionField(String label, EditText editor) {
        LinearLayout field = column();
        field.addView(text(label, 8, ACCENT, true));
        field.addView(editor, margins(-1, 6, -1, 0));
        return field;
    }

    private org.json.JSONObject companionNotePayload(EditText whereStopped, EditText objectives, EditText tips, EditText commands) {
        org.json.JSONObject result = new org.json.JSONObject();
        try { result.put("whereStopped", whereStopped.getText().toString()); result.put("objectives", objectives.getText().toString()); result.put("tips", tips.getText().toString()); result.put("commands", commands.getText().toString()); } catch (Exception ignored) {}
        return result;
    }

    private void saveCompanionDraft(Game game, EditText whereStopped, EditText objectives, EditText tips, EditText commands, boolean force, TextView state) {
        state.setText("Salvando..."); state.setTextColor(MUTED);
        org.json.JSONObject payload = companionNotePayload(whereStopped, objectives, tips, commands);
        bridgeClient.saveCompanionNotes(game, payload, force, (result, message) -> {
            state.setText(message); state.setTextColor("saved".equals(result) ? ACCENT : "conflict".equals(result) ? Color.rgb(255, 184, 77) : MUTED);
            if ("conflict".equals(result)) showCompanionConflict(game, whereStopped, objectives, tips, commands, state);
            else if (("saved".equals(result) || "queued".equals(result)) && !hasCompanionNoteContent(payload)) showCompanion();
        });
    }

    private boolean hasCompanionNoteContent(org.json.JSONObject notes) {
        return notes != null && (!notes.optString("whereStopped", "").trim().isEmpty()
            || !notes.optString("objectives", "").trim().isEmpty()
            || !notes.optString("tips", "").trim().isEmpty()
            || !notes.optString("commands", "").trim().isEmpty());
    }

    private void showCompanionConflict(Game game, EditText whereStopped, EditText objectives, EditText tips, EditText commands, TextView state) {
        showDarkDialog(new AlertDialog.Builder(this).setTitle("Anotações alteradas nos dois dispositivos")
            .setMessage(bridgeClient.companionConflictSummary(game.id) + "\n\nEscolha qual versão deseja manter.")
            .setPositiveButton("MANTER CELULAR", (dialog, which) -> saveCompanionDraft(game, whereStopped, objectives, tips, commands, true, state))
            .setNegativeButton("USAR LAUNCHER", (dialog, which) -> { bridgeClient.discardCompanionDraft(game.id); state.setText("Recarregando anotações do launcher..."); })
            .setNeutralButton("CANCELAR", null).create());
    }

    private void showEditNotesDialog(Game game) {
        org.json.JSONObject notes = bridgeClient.companionNotes(game);
        LinearLayout form = column(); form.setPadding(dp(18), dp(4), dp(18), 0);
        EditText whereStopped = companionEditor("ONDE PAREI", notes.optString("whereStopped"), "Onde você parou?");
        EditText objectives = companionEditor("OBJETIVOS", notes.optString("objectives"), "Próximos objetivos");
        EditText tips = companionEditor("DICAS", notes.optString("tips"), "Dicas e lembretes");
        EditText commands = companionEditor("COMANDOS", notes.optString("commands"), "Atalhos e comandos");
        form.addView(companionField("ONDE PAREI", whereStopped)); form.addView(companionField("OBJETIVOS", objectives), margins(-1, 7, -1, 0));
        form.addView(companionField("DICAS", tips), margins(-1, 7, -1, 0)); form.addView(companionField("COMANDOS", commands), margins(-1, 7, -1, 0));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("ANOTAÇÕES · " + game.title).setView(form)
            .setNegativeButton("CANCELAR", null).setPositiveButton("SALVAR", null).create();
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                TextView state = text("Salvando...", 8, MUTED, false); form.addView(state);
                bridgeClient.saveCompanionNotes(game, companionNotePayload(whereStopped, objectives, tips, commands), false, (result, message) -> {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                    if ("conflict".equals(result)) showCompanionConflict(game, whereStopped, objectives, tips, commands, state);
                    else { dialog.dismiss(); showDetails(game); }
                });
            });
        });
        dialog.show();
    }

    private boolean animationsEnabled() {
        return MobileUiRules.shouldAnimate(
            getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).getBoolean("smooth_animations", true),
            Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled()
        );
    }

    private boolean isDetailScreen(String name) {
        return "details".equals(name)
                || "gaming-details".equals(name)
                || "gaming-unified-details".equals(name)
                || "gaming-drive-details".equals(name)
                || "gaming-classic-details".equals(name)
                || "classic-details".equals(name)
                || "bcard".equals(name);
    }

    private View findActiveContentChild() {
        if (content == null) return null;
        for (int i = content.getChildCount() - 1; i >= 0; i--) {
            View child = content.getChildAt(i);
            if (!"exiting".equals(child.getTag())) return child;
        }
        return null;
    }

    private void setScreen(String name, View view) {
        boolean sameScreen = name.equals(currentScreen);
        currentScreen = name;
        boolean gamingScreen = name.startsWith("gaming");
        if (!gamingScreen) gamingControllerButton = null;
        if (bottomNavContainer != null) bottomNavContainer.setVisibility(gamingScreen ? View.GONE : View.VISIBLE);
        else if (bottomNavigation != null) bottomNavigation.setVisibility(gamingScreen ? View.GONE : View.VISIBLE);
        if (!gamingScreen && gamingOrientationLocked) {
            gamingOrientationLocked = false;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }

        if ("companion".equals(name)) {
            handler.removeCallbacks(performanceExpiry);
            handler.postDelayed(performanceExpiry, 1000L);
        } else {
            handler.removeCallbacks(performanceExpiry);
        }

        View outgoing = findActiveContentChild();
        int savedScrollY = 0;
        if (sameScreen && outgoing instanceof ScrollView) {
            savedScrollY = outgoing.getScrollY();
        }

        if (sameScreen || !animationsEnabled() || "loading".equals(name) || outgoing == null) {
            content.removeAllViews();
            content.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            view.setAlpha(1f);
            view.setTranslationX(0f);
            view.setTranslationY(0f);
            if (sameScreen && savedScrollY > 0 && view instanceof ScrollView) {
                final int restoreY = savedScrollY;
                view.post(() -> ((ScrollView) view).scrollTo(0, restoreY));
            }
        } else {
            for (int i = content.getChildCount() - 1; i >= 0; i--) {
                View child = content.getChildAt(i);
                if ("exiting".equals(child.getTag())) {
                    child.animate().cancel();
                    content.removeViewAt(i);
                }
            }
            outgoing.setTag("exiting");
            outgoing.animate().cancel();
            outgoing.animate()
                    .alpha(0f)
                    .setDuration(140L)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> content.removeView(outgoing))
                    .start();

            content.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            view.setAlpha(0f);
            if (isDetailScreen(name)) {
                view.setTranslationX(dp(18));
                view.setTranslationY(0f);
                view.animate().alpha(1f).translationX(0f).setDuration(200L).setInterpolator(new DecelerateInterpolator()).start();
            } else {
                view.setTranslationX(0f);
                view.setTranslationY(dp(9));
                view.animate().alpha(1f).translationY(0f).setDuration(200L).setInterpolator(new DecelerateInterpolator()).start();
            }
        }

        int activeIndex = -1;
        for (int i = 0; i < navButtons.size(); i++) {
            Button nav = navButtons.get(i);
            String tag = String.valueOf(nav.getTag());
            boolean active = name.equals(tag) || ("gaming".equals(tag) && name.startsWith("gaming"));
            if (active) activeIndex = i;
            if ("gaming".equals(tag)) {
                nav.setTextColor(BG);
                nav.setBackground(interactiveBackground(ACCENT, 32, Color.TRANSPARENT, 0, Color.argb(65, 9, 10, 12)));
                float targetScale = active ? 1.08f : 1f;
                float targetAlpha = active ? 1f : .82f;
                if (animationsEnabled()) {
                    nav.animate().scaleX(targetScale).scaleY(targetScale).alpha(targetAlpha).setDuration(160L).start();
                } else {
                    nav.setAlpha(targetAlpha);
                    nav.setScaleX(targetScale);
                    nav.setScaleY(targetScale);
                }
            } else {
                nav.setTextColor(active ? TEXT : MUTED);
                nav.setBackground(interactiveBackground(active ? Color.argb(13, 157, 255, 59) : Color.TRANSPARENT, 6, Color.TRANSPARENT, 0, Color.argb(48, 157, 255, 59)));
                nav.setAlpha(1f); nav.setScaleX(1f); nav.setScaleY(1f);
            }
        }
        if (navIndicator != null && bottomNavigation != null) {
            final int targetIdx = activeIndex;
            bottomNavigation.post(() -> {
                if (targetIdx < 0 || targetIdx == 2 || targetIdx >= bottomNavigation.getChildCount()) {
                    if (animationsEnabled()) navIndicator.animate().alpha(0f).setDuration(120L).start();
                    else navIndicator.setAlpha(0f);
                    return;
                }
                View tabView = bottomNavigation.getChildAt(targetIdx);
                float targetX = tabView.getLeft() + (tabView.getWidth() - navIndicator.getWidth()) * 0.5f;
                if (animationsEnabled() && navIndicator.getAlpha() > 0.05f) {
                    navIndicator.animate().translationX(targetX).alpha(1f).setDuration(180L).setInterpolator(new DecelerateInterpolator()).start();
                } else {
                    navIndicator.setTranslationX(targetX);
                    if (animationsEnabled()) navIndicator.animate().alpha(1f).setDuration(140L).start();
                    else navIndicator.setAlpha(1f);
                }
            });
        }
    }

    private void showLoading() {
        LinearLayout loading = column();
        loading.setGravity(Gravity.CENTER);
        loading.setBackgroundColor(BG);
        ImageView mark = new ImageView(this);
        mark.setImageResource(com.brumclassics.mobile.R.drawable.ic_launcher);
        loading.addView(mark, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("BRUMCLASSICS+", 18, TEXT, true);
        title.setLetterSpacing(.07f);
        loading.addView(title, margins(-1, -2, -1, 6));
        TextView state = text("CARREGANDO BIBLIOTECA LOCAL", 7, MUTED, true);
        state.setLetterSpacing(.18f);
        loading.addView(state);
        setScreen("loading", loading);
    }

    private void showError(String message) {
        LinearLayout error = column();
        error.setGravity(Gravity.CENTER);
        error.setPadding(dp(32), dp(32), dp(32), dp(32));
        error.addView(text("ALGO SAIU DO EIXO", 10, ACCENT, true));
        TextView copy = text(message, 16, TEXT, true);
        copy.setGravity(Gravity.CENTER);
        error.addView(copy, margins(-1, 12, -1, 24));
        Button retry = primaryButton("TENTAR NOVAMENTE");
        retry.setOnClickListener(v -> { games = repository.all(); showHome(); });
        error.addView(retry, new LinearLayout.LayoutParams(-1, dp(48)));
        setScreen("error", error);
    }

    private void addTuchoEntry(LinearLayout page) {
        View entry = tuchoAssistant.launcherEntry(this::showTuchoActions);
        if (entry != null) page.addView(entry, margins(-2, 12, -1, 0));
    }

    private void showTuchoActions() {
        String connectionStatus = "connected".equals(syncState)
                ? "Conectado ao computador."
                : "Confira a conexão e o estado da biblioteca no perfil.";
        tuchoAssistant.showActions(connectionStatus, () -> showLibrary(true),
                this::openGamingMode, this::showProfile, this::showTuchoPreferences);
    }

    private void showTuchoPreferences() {
        tuchoAssistant.showPreferences(this::refreshCurrentScreen, this::showTuchoActions);
    }

    private void showHome() {
        ScrollView scroll = scroll();
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(brandHeader(bridgeClient.isConfigured() && "connected".equals(syncState) ? "CONECTADO" : "VISÃO GERAL"));
        addTuchoEntry(page);

        TextView greeting = text(MobileUiRules.greetingForHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)), 12, ACCENT, true);
        greeting.setLetterSpacing(.12f);
        page.addView(greeting, margins(-1, 28, -1, 7));
        TextView headline = text("Sua biblioteca,\nem qualquer lugar.", 31, TEXT, true);
        headline.setLineSpacing(0, .93f);
        page.addView(headline);
        page.addView(text("Continue de onde parou ou encontre a próxima história.", 12, MUTED, false), margins(-1, 12, -1, 27));

        if (MobileUiRules.SHOW_NOTIFICATION_CENTER) {
            page.addView(syncSummaryCard(), margins(-1, 0, -1, 18));

            LinearLayout notificationsAccess = row();
            notificationsAccess.setGravity(Gravity.CENTER_VERTICAL);
            notificationsAccess.setPadding(dp(16), dp(14), dp(14), dp(14));
            notificationsAccess.setBackground(interactiveBackground(SURFACE, 5, LINE, 1, Color.argb(48, 157, 255, 59)));
            attachPressScale(notificationsAccess);
            attachFocusHighlight(notificationsAccess);
            LinearLayout notificationsCopy = column();
            int unreadNotifications = Math.max(0, notificationSnapshot.optInt("unread", 0));
            notificationsCopy.addView(text("NOTIFICAÇÕES" + (unreadNotifications > 0 ? " · " + unreadNotifications : ""), 15, TEXT, true));
            notificationsCopy.addView(text(unreadNotifications > 0 ? "Avisos não lidos sincronizados com o launcher" : "Conquistas, sessões, saves e atualizações", 9, MUTED, false), margins(-1, 5, -1, 0));
            notificationsAccess.addView(notificationsCopy, new LinearLayout.LayoutParams(0, -2, 1));
            TextView notificationsArrow = text(unreadNotifications > 0 ? "●" : "›", unreadNotifications > 0 ? 14 : 28, unreadNotifications > 0 ? ACCENT : MUTED, true);
            notificationsArrow.setGravity(Gravity.CENTER);
            notificationsAccess.addView(notificationsArrow, new LinearLayout.LayoutParams(dp(42), dp(42)));
            notificationsAccess.setOnClickListener(v -> showNotifications());
            page.addView(notificationsAccess, margins(-1, 0, -1, 18));
        }

        LinearLayout profileAccess = row();
        profileAccess.setGravity(Gravity.CENTER_VERTICAL);
        profileAccess.setPadding(dp(16), dp(14), dp(14), dp(14));
        profileAccess.setBackground(interactiveBackground(SURFACE, 5, LINE, 1, Color.argb(48, 157, 255, 59)));
        attachPressScale(profileAccess);
        attachFocusHighlight(profileAccess);
        LinearLayout profileCopy = column();
        profileCopy.addView(text("PERFIL E CONFIGURAÇÕES", 15, TEXT, true));
        profileCopy.addView(text("Conta local, pareamento, CLASSICS e preferências", 9, MUTED, false), margins(-1, 5, -1, 0));
        profileAccess.addView(profileCopy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView profileArrow = text("›", 28, ACCENT, true);
        profileArrow.setGravity(Gravity.CENTER);
        profileAccess.addView(profileArrow, new LinearLayout.LayoutParams(dp(42), dp(42)));
        profileAccess.setOnClickListener(v -> showProfile());
        profileAccess.setContentDescription("Abrir perfil e configurações");
        page.addView(profileAccess, margins(-1, 0, -1, 18));

        Game activeGame = companion.optBoolean("active", false) ? gameById(companion.optString("gameId", "")) : null;
        if (activeGame != null && "connected".equals(syncState)) {
            LinearLayout active = row(); active.setGravity(Gravity.CENTER_VERTICAL);
            active.setPadding(dp(14), dp(14), dp(14), dp(14));
            active.setBackground(interactiveBackground(SURFACE, 12, Color.argb(95, 157, 255, 59), 1, Color.argb(48, 157, 255, 59)));
            attachPressScale(active);
            attachFocusHighlight(active);
            active.addView(cover(activeGame, 54, 76), new LinearLayout.LayoutParams(dp(54), dp(76)));
            LinearLayout copy = column();
            copy.addView(eyebrow("● AO VIVO NO PC · BRUMCOMPANION"));
            copy.addView(text(activeGame.title, 16, TEXT, true), margins(-1, 5, -1, 3));
            copy.addView(text("Anotações, desempenho e capturas em tempo real", 9, MUTED, false));
            copy.addView(text("ABRIR SEGUNDA TELA →", 8, ACCENT, true), margins(-1, 6, -1, 0));
            active.addView(copy, weightedMargins(12, 0, 0, 0));
            active.setOnClickListener(v -> showCompanion());
            page.addView(active, margins(-1, 0, -1, 18));
        }

        LocalClassic recentClassic = null;
        for (LocalClassic item : classicsRepository.all()) if (item.lastPlayedAt > 0 && (recentClassic == null || item.lastPlayedAt > recentClassic.lastPlayedAt)) recentClassic = item;
        Game featured = games.isEmpty() ? null : HomeLibrary.lastPlayed(games);
        String latestSource = MobileUiRules.latestPlayedSource(
                recentClassic != null ? recentClassic.lastPlayedAt : 0L,
                featured != null ? MobileUiRules.parseIsoTimestampMs(featured.lastPlayedAt) : 0L
        );

        if ("local".equals(latestSource) && recentClassic != null) {
            final LocalClassic selectedClassic = recentClassic;
            Game linkedPc = launcherGameFor(selectedClassic);
            LinearLayout hero = row();
            hero.setGravity(Gravity.CENTER_VERTICAL);
            hero.setPadding(dp(14), dp(14), dp(14), dp(14));
            hero.setBackground(interactiveBackground(SURFACE, 4, LINE, 1, Color.argb(48, 157, 255, 59)));
            attachPressScale(hero);
            attachFocusHighlight(hero);
            if (linkedPc != null) {
                hero.addView(cover(linkedPc, 122, 172));
            } else {
                hero.addView(localClassicArtwork(selectedClassic, 172), new LinearLayout.LayoutParams(dp(122), dp(172)));
            }
            LinearLayout heroInfo = column();
            heroInfo.setPadding(dp(16), 0, 0, 0);
            heroInfo.addView(eyebrow("ÚLTIMO JOGO JOGADO · NO CELULAR"));
            heroInfo.addView(text(selectedClassic.title, 20, TEXT, true), margins(-1, 8, -1, 4));
            heroInfo.addView(text(classicPlatform(selectedClassic) + " · " + formatClassicTime(selectedClassic.creditedSeconds), 9, MUTED, false));
            List<LocalClassic.Achievement> localAch = gamingRetroProgress(selectedClassic);
            if (!localAch.isEmpty()) {
                int pct = selectedClassic.progressPercent();
                heroInfo.addView(progress(pct), margins(-1, 17, -1, 8));
                heroInfo.addView(text(pct + "% CONCLUÍDO · RETROACHIEVEMENTS", 7, ACCENT, true));
            } else {
                heroInfo.addView(text("CLÁSSICO NO CELULAR", 7, ACCENT, true), margins(-1, 14, -1, 0));
            }
            hero.addView(heroInfo, new LinearLayout.LayoutParams(0, -2, 1));
            hero.setOnClickListener(v -> { classicDetailsReturnScreen = "home"; showClassicDetails(selectedClassic); });
            page.addView(hero, margins(-1, 0, -1, 18));
        } else if (featured != null) {
            LinearLayout hero = row();
            hero.setGravity(Gravity.CENTER_VERTICAL);
            hero.setPadding(dp(14), dp(14), dp(14), dp(14));
            hero.setBackground(interactiveBackground(SURFACE, 4, LINE, 1, Color.argb(48, 157, 255, 59)));
            attachPressScale(hero);
            attachFocusHighlight(hero);
            CoverView heroCover = cover(featured, 122, 172);
            hero.addView(heroCover);
            LinearLayout heroInfo = column();
            heroInfo.setPadding(dp(16), 0, 0, 0);
            heroInfo.addView(eyebrow("pc".equals(latestSource) ? "ÚLTIMO JOGO JOGADO" : "DESTAQUE DA BIBLIOTECA"));
            heroInfo.addView(text(featured.title, 20, TEXT, true), margins(-1, 8, -1, 4));
            heroInfo.addView(text(featured.platform + " · " + featured.playedLabel(), 9, MUTED, false));
            if (featured.achievementsAvailable) heroInfo.addView(progress(featured.progress), margins(-1, 17, -1, 8));
            heroInfo.addView(text(featured.achievementsAvailable ? featured.progress + "% CONCLUÍDO" : "CONQUISTAS INDISPONÍVEIS", 7, ACCENT, true));
            hero.addView(heroInfo, new LinearLayout.LayoutParams(0, -2, 1));
            final Game featuredFinal = featured;
            hero.setOnClickListener(v -> showDetails(featuredFinal));
            page.addView(hero, margins(-1, 0, -1, 18));
        }

        if (games.isEmpty()) {
            boolean paired = bridgeClient.isConfigured();
            LinearLayout empty = column();
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setPadding(dp(20), dp(26), dp(20), dp(26));
            empty.setBackground(background(SURFACE, 8, LINE, 1));
            empty.addView(eyebrow(paired ? "SINCRONIZAÇÃO DISPONÍVEL" : "PRIMEIRA CONEXÃO"));
            empty.addView(text(paired ? "BIBLIOTECA VAZIA" : "CONECTE SEU COMPUTADOR", 15, TEXT, true), margins(-1, 6, -1, 0));
            TextView emptyCopy = text(
                    paired
                        ? "Toque em sincronizar com o Brum Classics aberto no PC na mesma rede Wi-Fi."
                        : "Pareie com o computador para ver sua biblioteca real, conquistas, save sync e tempo de jogo.",
                    11, MUTED, false);
            emptyCopy.setGravity(Gravity.CENTER);
            empty.addView(emptyCopy, margins(-1, 8, -1, 16));
            if (paired) {
                Button syncBtn = gamingAction("SINCRONIZAR AGORA", true, v -> bridgeClient.fetchSnapshot());
                empty.addView(syncBtn, new LinearLayout.LayoutParams(-1, dp(44)));
            } else {
                LinearLayout pairActions = row();
                Button qrBtn = gamingAction("LER QR CODE", true, v -> launchQrScanner(REQUEST_QR_PAIR, "pair"));
                Button manualBtn = gamingAction("CONECTAR MANUALMENTE", false, v -> showPairDialog("", 46991, "", ""));
                pairActions.addView(qrBtn, weightedMargins(0, 0, 5, 0));
                pairActions.addView(manualBtn, weightedMargins(5, 0, 0, 0));
                qrBtn.getLayoutParams().height = dp(44);
                manualBtn.getLayoutParams().height = dp(44);
                empty.addView(pairActions, new LinearLayout.LayoutParams(-1, dp(44)));
            }
            page.addView(empty);
            page.addView(space(28));
            setScreen("home", scroll);
            return;
        }

        LinearLayout recentAchievements = recentAchievementsCard();
        if (recentAchievements != null) page.addView(recentAchievements, margins(-1, 26, -1, 0));

        List<Game> favorites = new ArrayList<>();
        List<Game> wantToPlay = new ArrayList<>();
        for (Game game : games) {
            if (isFavorite(game)) favorites.add(game);
            if (bridgeClient.wantToPlay(game)) wantToPlay.add(game);
        }
        page.addView(sectionHeading("FAVORITOS", "VER BIBLIOTECA", v -> { favoriteOnly = true; showLibrary(); }), margins(-1, 32, -1, 15));
        page.addView(homeGameShelf(favorites, "Marque jogos como favoritos no launcher ou no Perfil do Jogo."));

        page.addView(sectionHeading("QUERO JOGAR", "VER TODOS", v -> { statusFilter = "QUERO JOGAR"; showLibrary(); }), margins(-1, 32, -1, 15));
        page.addView(homeGameShelf(wantToPlay, "Sua lista está vazia. Marque um jogo para lembrar dele depois."));

        page.addView(sectionHeading("SUA JORNADA", "", null), margins(-1, 32, -1, 14));
        LinearLayout summary = row();
        summary.addView(metricCard(String.valueOf(games.size()), "JOGOS"), weightedMargins(0, 0, 6, 0));
        summary.addView(metricCard(totalHours() + " h", "TEMPO JOGADO"), weightedMargins(6, 0, 0, 0));
        page.addView(summary);
        LinearLayout progressSummary = row();
        progressSummary.addView(metricCard(String.valueOf(countStatus(Game.Status.COMPLETED)), "CONCLUÍDOS"), weightedMargins(0, 12, 6, 0));
        progressSummary.addView(metricCard(averageProgress() + "%", "PROGRESSO MÉDIO"), weightedMargins(6, 12, 0, 0));
        page.addView(progressSummary);
        page.addView(space(28));
        setScreen("home", scroll);
    }

    private void openGamingMode() {
        gamingOrientationLocked = true;
        gamingDetailsReturnScreen = "gaming";
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        verifiedGamingClassics = null;
        showGamingMode();
    }

    private LinearLayout gamingHeader(boolean details) {
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        String backLabel = details
                ? ("achievements".equals(gamingDetailsReturnScreen) ? "‹ Conquistas" : "‹ Biblioteca")
                : "‹ Sair";
        Button back = gamingAction(backLabel, false,
                v -> {
                    if (details) navigate(gamingDetailsReturnScreen);
                    else showHome();
                });
        header.addView(back, new LinearLayout.LayoutParams(-2, dp(40)));
        TextView brand = text("BRUMCLASSICS+", 12, TEXT, true);
        brand.setLetterSpacing(.08f);
        brand.setSingleLine(true);
        brand.setEllipsize(android.text.TextUtils.TruncateAt.END);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setPadding(dp(8), 0, dp(4), 0);
        header.addView(brand, new LinearLayout.LayoutParams(0, dp(40), 1));

        header.addView(connectionDotView(), margins(18, 0, 6, 0, 18));
        TextView connection = text(connectionDotDescription(), 11,
                "connected".equals(syncState) ? ACCENT : ("connecting".equals(syncState) ? Color.rgb(250, 204, 21) : MUTED), true);
        connection.setTag("brum_connection_label");
        configurationLayout.wideOnly(connection, 720);
        header.addView(connection, margins(-2, 0, 8, 0));

        float density = getResources().getDisplayMetrics().density;
        header.addView(topBarIconButton(new TopBarGlyphDrawable(TopBarGlyphDrawable.GLYPH_PROFILE, TEXT, density),
                "Perfil", v -> showProfile()), margins(38, 0, 6, 0, 38));
        header.addView(topBarIconButton(new TopBarGlyphDrawable(TopBarGlyphDrawable.GLYPH_QR, TEXT, density),
                "Ler QR Code", v -> launchQrScanner(REQUEST_QR_GLOBAL, "global")), margins(38, 0, 6, 0, 38));
        gamingControllerButton = gamingIcon(R.drawable.ic_gaming_gamepad, "Controles", v -> showGamingControllers());
        header.addView(gamingControllerButton, margins(38, 0, 6, 0, 38));
        header.addView(gamingIcon(R.drawable.ic_gaming_settings, "Configurações",
                v -> openSettingsFrom(details ? currentScreen : "gaming")),
                new LinearLayout.LayoutParams(dp(38), dp(38)));
        updateGamingControllers();
        return header;
    }

    private ImageButton gamingIcon(int resource, String label, View.OnClickListener action) {
        ImageButton icon = new ImageButton(this);
        icon.setImageResource(resource);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setPadding(dp(7), dp(7), dp(7), dp(7));
        icon.setContentDescription(label);
        icon.setBackground(interactiveBackground(SURFACE, 9, LINE, 1, Color.argb(48, 157, 255, 59)));
        icon.setColorFilter(TEXT);
        icon.setFocusable(true);
        attachPressScale(icon);
        icon.setOnClickListener(action);
        return icon;
    }

    private void updateGamingControllers() {
        if (gamingControllerButton == null && gamingControllerList == null) return;
        List<String> controllers = new ArrayList<>();
        InputManager manager = getSystemService(InputManager.class);
        if (manager != null) {
            for (int id : manager.getInputDeviceIds()) {
                InputDevice device = manager.getInputDevice(id);
                if (device == null || device.isVirtual() || (Build.VERSION.SDK_INT >= 27 && !device.isEnabled())) continue;
                if (device.supportsSource(InputDevice.SOURCE_GAMEPAD) || device.supportsSource(InputDevice.SOURCE_JOYSTICK)) {
                    String entry = device.getName();
                    if (Build.VERSION.SDK_INT >= 31) {
                        try {
                            android.hardware.BatteryState battery = device.getBatteryState();
                            if (battery != null && battery.isPresent()) {
                                float cap = battery.getCapacity();
                                if (!Float.isNaN(cap) && cap >= 0f && cap <= 1f) {
                                    int pct = Math.round(cap * 100f);
                                    boolean charging = battery.getStatus() == android.hardware.BatteryState.STATUS_CHARGING;
                                    entry += " · Bateria " + pct + "%" + (charging ? " (carregando)" : "");
                                }
                            }
                        } catch (Exception ignored) {}
                    }
                    controllers.add(entry);
                }
            }
        }
        if (gamingControllerButton != null) {
            gamingControllerButton.setColorFilter(controllers.isEmpty() ? MUTED : ACCENT);
            gamingControllerButton.setContentDescription(controllers.isEmpty() ? "Controles: nenhum conectado"
                    : "Controles conectados: " + controllers.size());
        }
        if (gamingControllerList != null) {
            gamingControllerList.setText(controllers.isEmpty() ? "Nenhum controle conectado ao celular."
                    : String.join("\n\n", controllers) + "\n\nConectados ao celular");
        }
    }

    private void showGamingControllers() {
        LinearLayout panel = gamingDialogPanel();
        TextView list = text("", 15, TEXT, false);
        gamingControllerList = list;
        panel.addView(list);
        panel.addView(text("Controles na tela · Disponível no celular\nD-Pad contínuo em cruz, analógico por sistema e toque na tela.",
                12, Color.rgb(173, 180, 190), false), margins(-1, 14, -1, 0));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Controles").setView(panel)
                .setPositiveButton("Fechar", null).create();
        panel.addView(gamingAction("MYbrumCONTROL · Conectar a outro PC", true, v -> {
            dialog.dismiss();
            showMyBrumControl(currentScreen);
        }), margins(-1, 14, -1, 8, 44));
        panel.addView(gamingAction("Gamepad para PC (LAN)", false, v -> {
            dialog.dismiss();
            showMurbRemoteDialog();
        }), margins(-1, 0, -1, 0, 44));
        dialog.setOnDismissListener(ignored -> gamingControllerList = null);
        updateGamingControllers();
        showDarkDialog(dialog);
    }

    private void showGamingSettings() {
        openSettingsFrom("gaming");
    }

    private void showGamingDriveDialog() {
        LinearLayout panel = gamingDialogPanel();
        ClassicDriveCloudRules.ScanCheckpoint cp = driveCloudService.getCheckpoint();
        String freeStr = Formatter.formatFileSize(this, driveCloudService.getAvailableFreeSpaceBytes());
        TextView infoLabel = text("Pasta de destino: " + driveCloudService.getStorageDirectory().getAbsolutePath()
                + "\nEspaço livre no aparelho: " + freeStr, 11, MUTED, false);
        panel.addView(infoLabel, margins(-1, 0, -1, 8));

        EditText linkField = pairingField("Link da pasta do Google Drive (HTTPS)", cp.rootUrl);
        panel.addView(linkField, margins(-1, 0, -1, 8, 48));

        EditText tokenField = pairingField("Token OAuth opcional (pastas privadas)", "");
        tokenField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        panel.addView(tokenField, margins(-1, 0, -1, 8, 48));

        final java.io.File internalDir = new java.io.File(getFilesDir(), "drive-roms");
        final java.io.File externalDir = getExternalFilesDir("drive-roms");
        Spinner storageSpinner = new Spinner(this);
        List<String> storageLabels = new ArrayList<>();
        final List<java.io.File> storageDirs = new ArrayList<>();
        storageLabels.add("Armazenamento privado do app (" + Formatter.formatFileSize(this, internalDir.getUsableSpace()) + " livres)");
        storageDirs.add(internalDir);
        if (externalDir != null) {
            storageLabels.add("Pasta externa do app (" + Formatter.formatFileSize(this, externalDir.getUsableSpace()) + " livres)");
            storageDirs.add(externalDir);
        }
        storageSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, storageLabels));
        panel.addView(storageSpinner, margins(-1, 0, -1, 8, 44));

        TextView statusText = text(cp.lastError != null && !cp.lastError.isEmpty()
                ? cp.lastError
                : (cp.rootFolderId.isEmpty() ? "Informe um link público/autorizado para iniciar." : cp.itemsById.size() + " jogo(s) no catálogo em nuvem."),
                11, MUTED, false);
        panel.addView(statusText, margins(-1, 0, -1, 8));

        LinearLayout listBox = column();
        ScrollView scroll = new ScrollView(this);
        panel.addView(listBox, margins(-1, 6, -1, 6));
        scroll.addView(panel);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Biblioteca em nuvem — Google Drive")
                .setView(scroll)
                .setNegativeButton("Fechar", null)
                .create();

        Runnable[] rebuildListHolder = new Runnable[1];
        rebuildListHolder[0] = () -> {
            listBox.removeAllViews();
            ClassicDriveCloudRules.ScanCheckpoint latest = driveCloudService.getCheckpoint();
            for (ClassicDriveCloudRules.CloudGameEntry item : latest.sortedItems()) {
                LinearLayout row = column();
                row.setPadding(dp(10), dp(8), dp(10), dp(8));
                row.setBackground(background(SURFACE, 8, LINE, 1));
                boolean isLocal = ClassicDriveCloudRules.isAvailabilityPlayableLocally(item.downloadedLocalPath);
                boolean isDownloading = "downloading".equals(item.downloadStatus);
                String stateLabel = isDownloading ? GamingModeRules.LABEL_DOWNLOADING
                        : (isLocal ? GamingModeRules.LABEL_AVAILABLE : GamingModeRules.LABEL_IN_CLOUD);
                row.addView(text(item.title, 13, TEXT, true));
                row.addView(text((item.systemHint.isEmpty() ? "Clássico" : item.systemHint.toUpperCase(Locale.ROOT)) + " · " + stateLabel, 11, MUTED, false), margins(-1, 2, -1, 6));
                if (item.downloadError != null && !item.downloadError.isEmpty()) {
                    row.addView(text(item.downloadError, 10, Color.rgb(255, 120, 120), false), margins(-1, 0, -1, 4));
                }
                if (isDownloading) {
                    row.addView(gamingAction("Cancelar download", false, v -> {
                        driveCloudService.cancelDownload(item.id);
                        rebuildListHolder[0].run();
                    }), margins(-1, 0, -1, 0, 38));
                } else if (isLocal) {
                    row.addView(gamingAction("Jogar offline", true, v -> {
                        LocalClassic local = classicsRepository.find("drive:" + item.id);
                        if (local == null || !classicsRepository.isAccessible(local)) {
                            Toast.makeText(this, "Jogo disponível na biblioteca do Gaming Mode.", Toast.LENGTH_SHORT).show();
                            dialog.dismiss();
                            verifiedGamingClassics = null;
                            openGamingMode();
                            return;
                        }
                        dialog.dismiss();
                        launchLocalClassic(local);
                    }), margins(-1, 0, -1, 4, 38));
                    row.addView(gamingAction("Liberar espaço local", false, v -> {
                        confirmRemoveDriveLocalCopy(item.id, item.title, () -> {
                            statusText.setText("Cópia local de " + item.title + " removida (catálogo e saves preservados).");
                            rebuildListHolder[0].run();
                        });
                    }), margins(-1, 0, -1, 0, 38));
                } else {
                    row.addView(gamingAction("Baixar para jogar offline", true, v -> {
                        tuchoAssistant.react(TuchoState.Event.DOWNLOADING);
                        statusText.setText("Baixando " + item.title + "…");
                        driveDownloadExecutor.execute(() -> {
                            try {
                                driveCloudService.downloadGameSync(item.id, (id, recv, total, st) -> handler.post(() -> {
                                    if (total > 0) statusText.setText("Baixando " + item.title + ": " + (recv * 100 / total) + "%");
                                    else statusText.setText("Baixando " + item.title + ": " + Formatter.formatFileSize(this, recv));
                                }));
                                List<LocalClassic> nextVerified = classicsRepository.accessibleForGaming();
                                handler.post(() -> {
                                    verifiedGamingClassics = nextVerified;
                                    tuchoAssistant.react(TuchoState.Event.DOWNLOAD_COMPLETE);
                                    statusText.setText(item.title + " pronto para jogar offline!");
                                    Toast.makeText(this, item.title + " baixado com sucesso.", Toast.LENGTH_SHORT).show();
                                    rebuildListHolder[0].run();
                                });
                            } catch (Exception err) {
                                handler.post(() -> {
                                    tuchoAssistant.react(TuchoState.Event.PROBLEM);
                                    statusText.setText("Falha no download: " + err.getMessage());
                                    rebuildListHolder[0].run();
                                });
                            }
                        });
                    }), margins(-1, 0, -1, 0, 38));
                }
                listBox.addView(row, margins(-1, 4, -1, 4));
            }
        };

        Button scanBtn = gamingAction("Validar e atualizar catálogo", true, v -> {
            int chosenIdx = storageSpinner.getSelectedItemPosition();
            if (chosenIdx >= 0 && chosenIdx < storageDirs.size()) {
                driveCloudService.setStorageDirectory(storageDirs.get(chosenIdx));
            }
            String token = tokenField.getText().toString().trim();
            if (!token.isEmpty()) {
                try { driveCloudService.setBearerToken(token); tokenField.setText(""); } catch (Exception ignored) {}
            }
            String url = linkField.getText().toString().trim();
            statusText.setText("Lendo pasta do Google Drive…");
            modelExecutor.execute(() -> {
                try {
                    ClassicDriveCloudRules.ScanCheckpoint next = driveCloudService.startOrRefreshScan(url);
                    handler.post(() -> {
                        statusText.setText(next.completed
                                ? "Varredura concluída: " + next.itemsById.size() + " jogo(s) no catálogo."
                                : "Lote salvo: " + next.totalFoldersRead + " pastas lidas, " + next.pendingFolders.size() + " pendentes.");
                        rebuildListHolder[0].run();
                    });
                } catch (Exception err) {
                    handler.post(() -> {
                        statusText.setText("Erro: " + err.getMessage());
                        rebuildListHolder[0].run();
                    });
                }
            });
        });
        panel.addView(scanBtn, margins(-1, 0, -1, 6, 44));

        Button continueBtn = gamingAction("Continuar varredura pendente", false, v -> {
            statusText.setText("Retomando lote pendente…");
            modelExecutor.execute(() -> {
                try {
                    ClassicDriveCloudRules.ScanCheckpoint next = driveCloudService.continueScan();
                    handler.post(() -> {
                        statusText.setText(next.completed
                                ? "Varredura concluída: " + next.itemsById.size() + " jogo(s)."
                                : "Progresso: " + next.totalFoldersRead + " lidas, " + next.pendingFolders.size() + " pendentes.");
                        rebuildListHolder[0].run();
                    });
                } catch (Exception err) {
                    handler.post(() -> statusText.setText("Erro ao retomar: " + err.getMessage()));
                }
            });
        });
        panel.addView(continueBtn, margins(-1, 0, -1, 8, 44));

        rebuildListHolder[0].run();
        showDarkDialog(dialog);
    }

    private void showGamingGraphicsDialog() {
        LinearLayout panel = gamingDialogPanel();
        GraphicsResolutionRules.Settings settings = GraphicsResolutionPack.load(this);
        List<GraphicsResolutionRules.CatalogEntry> catalog = GraphicsResolutionPack.catalog();

        List<String> sysIds = new ArrayList<>();
        List<String> sysLabels = new ArrayList<>();
        sysIds.add("__global__");
        sysLabels.add("Padrão global");
        for (GraphicsResolutionRules.CatalogEntry entry : catalog) {
            sysIds.add(entry.id);
            sysLabels.add(entry.label + " (" + (entry.is3D ? "3D" : "2D") + ")");
        }

        final String[] profileKeys = {
            GraphicsResolutionRules.PROFILE_AUTOMATIC,
            GraphicsResolutionRules.PROFILE_ORIGINAL,
            GraphicsResolutionRules.PROFILE_ENHANCED,
            GraphicsResolutionRules.PROFILE_CUSTOM
        };
        final String[] profileLabels = {"Automática (recomendada)", "Original (nativa)", "Melhorada", "Personalizada"};
        final String[] scaleKeys = {
            GraphicsResolutionRules.SCALE_ORIGINAL,
            GraphicsResolutionRules.SCALE_INTEGER,
            GraphicsResolutionRules.SCALE_STRETCH
        };
        final String[] scaleLabels = {"Original (preservar proporção)", "Inteira (Pixel-Perfect 2D)", "Preencher tela"};
        final String[] filterKeys = {
            GraphicsResolutionRules.FILTER_NONE,
            GraphicsResolutionRules.FILTER_CAS_SHARPEN,
            GraphicsResolutionRules.FILTER_SHARP_BILINEAR,
            GraphicsResolutionRules.FILTER_EDGE_UPSCALE_2X,
            GraphicsResolutionRules.FILTER_CRT_SCANLINES,
            GraphicsResolutionRules.FILTER_LCD_GRID,
            GraphicsResolutionRules.FILTER_BILINEAR_SUBTLE
        };
        final String[] filterLabels = {
            "Nenhum (nítido)",
            "Nitidez adaptativa (CAS)",
            "Sharp Bilinear (anti-tremor)",
            "Edge Upscale 2x (EPX 2D)",
            "CRT Scanlines",
            "Grade LCD (portáteis)",
            "Bilinear sutil"
        };
        final String[] multLabels = {"1x nativa", "2x interna", "3x interna", "4x interna"};

        Spinner sysSpinner = new Spinner(this);
        sysSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, sysLabels));
        Spinner profileSpinner = new Spinner(this);
        profileSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, profileLabels));
        Spinner multSpinner = new Spinner(this);
        multSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, multLabels));
        Spinner scaleSpinner = new Spinner(this);
        scaleSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, scaleLabels));
        Spinner filterSpinner = new Spinner(this);
        filterSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, filterLabels));

        final int customProfileIdx = java.util.Arrays.asList(profileKeys).indexOf(GraphicsResolutionRules.PROFILE_CUSTOM);
        final int[] expectedProfilePos = {0};
        final int[] expectedMultPos = {0};
        final int[] expectedScalePos = {0};
        final int[] expectedFilterPos = {0};
        final String hardwareTier = GraphicsResolutionPack.detectHardwareTier(this);

        TextView previewLabel = text("", 11, MUTED, false);
        Runnable syncUi = () -> {
            String selSys = sysIds.get(Math.max(0, sysSpinner.getSelectedItemPosition()));
            boolean isGlobal = "__global__".equals(selSys);
            String targetPreview = isGlobal ? "psp" : selSys;
            GraphicsResolutionRules.Settings previewSettings = new GraphicsResolutionRules.Settings();
            String chosenProf = profileKeys[Math.max(0, profileSpinner.getSelectedItemPosition())];
            int chosenMult = Math.max(1, multSpinner.getSelectedItemPosition() + 1);
            String chosenScale = scaleKeys[Math.max(0, scaleSpinner.getSelectedItemPosition())];
            String chosenFilter = filterKeys[Math.max(0, filterSpinner.getSelectedItemPosition())];
            previewSettings.pspEnhancements = settings.pspEnhancements;
            if (isGlobal) {
                previewSettings.profile = chosenProf;
                previewSettings.globalMultiplier = chosenMult;
                previewSettings.globalScaleMode = chosenScale;
                previewSettings.globalVideoFilter = chosenFilter;
            } else {
                previewSettings.profile = settings.profile;
                previewSettings.globalMultiplier = settings.globalMultiplier;
                previewSettings.globalScaleMode = settings.globalScaleMode;
                previewSettings.globalVideoFilter = settings.globalVideoFilter;
                GraphicsResolutionRules.SystemOverride ov = new GraphicsResolutionRules.SystemOverride();
                ov.profile = chosenProf;
                ov.multiplier = chosenMult;
                ov.scaleMode = chosenScale;
                ov.videoFilter = chosenFilter;
                previewSettings.systems.put(selSys, ov);
            }
            GraphicsResolutionRules.ResolvedConfig resolved = GraphicsResolutionRules.resolve(previewSettings, targetPreview, hardwareTier);
            multSpinner.setEnabled(isGlobal || resolved.is3D);
            previewLabel.setText((isGlobal ? "Prévia PSP: " : resolved.systemId.toUpperCase(Locale.ROOT) + ": ")
                    + (resolved.is3D ? resolved.internalMultiplier + "x interno real" : "2D escala inteira / nítida")
                    + " · Escala: " + resolved.scaleMode + " · Filtro: " + resolved.videoFilterMode
                    + " · Tier: " + resolved.hardwareTier);
        };

        Runnable loadSelectionForSystem = () -> {
            String selSys = sysIds.get(Math.max(0, sysSpinner.getSelectedItemPosition()));
            String prof = settings.profile;
            int mult = settings.globalMultiplier;
            String scale = settings.globalScaleMode;
            String filter = settings.globalVideoFilter;
            if (!"__global__".equals(selSys)) {
                GraphicsResolutionRules.SystemOverride ov = settings.systems.get(selSys);
                if (ov != null) {
                    prof = (ov.profile != null && !ov.profile.isEmpty()) ? ov.profile : settings.profile;
                    mult = ov.multiplier;
                    scale = ov.scaleMode;
                    filter = ov.videoFilter;
                } else {
                    GraphicsResolutionRules.ResolvedConfig resolved = GraphicsResolutionRules.resolve(settings, selSys, hardwareTier);
                    prof = settings.profile;
                    mult = resolved.is3D ? resolved.internalMultiplier : settings.globalMultiplier;
                    scale = resolved.scaleMode;
                    filter = resolved.videoFilterMode;
                }
            }
            int profIdx = Math.max(0, java.util.Arrays.asList(profileKeys).indexOf(prof));
            int multIdx = Math.max(0, Math.min(3, mult - 1));
            int scaleIdx = Math.max(0, java.util.Arrays.asList(scaleKeys).indexOf(scale));
            int filterIdx = Math.max(0, java.util.Arrays.asList(filterKeys).indexOf(filter));
            expectedProfilePos[0] = profIdx;
            expectedMultPos[0] = multIdx;
            expectedScalePos[0] = scaleIdx;
            expectedFilterPos[0] = filterIdx;
            profileSpinner.setSelection(profIdx);
            multSpinner.setSelection(multIdx);
            scaleSpinner.setSelection(scaleIdx);
            filterSpinner.setSelection(filterIdx);
            syncUi.run();
        };

        loadSelectionForSystem.run();

        AdapterView.OnItemSelectedListener manualChangeListener = new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                boolean changedByUser = false;
                if (parent == multSpinner && pos != expectedMultPos[0]) {
                    expectedMultPos[0] = pos;
                    changedByUser = true;
                } else if (parent == scaleSpinner && pos != expectedScalePos[0]) {
                    expectedScalePos[0] = pos;
                    changedByUser = true;
                } else if (parent == filterSpinner && pos != expectedFilterPos[0]) {
                    expectedFilterPos[0] = pos;
                    changedByUser = true;
                }
                if (changedByUser && customProfileIdx >= 0 && profileSpinner.getSelectedItemPosition() != customProfileIdx) {
                    expectedProfilePos[0] = customProfileIdx;
                    profileSpinner.setSelection(customProfileIdx);
                }
                syncUi.run();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        };
        multSpinner.setOnItemSelectedListener(manualChangeListener);
        scaleSpinner.setOnItemSelectedListener(manualChangeListener);
        filterSpinner.setOnItemSelectedListener(manualChangeListener);
        profileSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (pos != expectedProfilePos[0]) {
                    expectedProfilePos[0] = pos;
                }
                syncUi.run();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        sysSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                loadSelectionForSystem.run();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        panel.addView(text("Console", 12, TEXT, true));
        panel.addView(sysSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(text("Perfil gráfico", 12, TEXT, true));
        panel.addView(profileSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(text("Multiplicador interno 3D", 12, TEXT, true));
        panel.addView(multSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(text("Proporção / Escala", 12, TEXT, true));
        panel.addView(scaleSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(text("Filtro gráfico", 12, TEXT, true));
        panel.addView(filterSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(previewLabel, margins(-1, 4, -1, 10));
        syncUi.run();

        GraphicsResolutionRules.PspGraphicsEnhancements pspCfg = (settings.pspEnhancements == null
                ? new GraphicsResolutionRules.PspGraphicsEnhancements() : settings.pspEnhancements).sanitized();
        String[] afKeys = {"auto", "off", "1x", "2x", "4x", "8x", "16x"};
        String[] afLabels = {"Automático (Tier)", "Desligado", "1x", "2x", "4x", "8x", "16x"};
        String[] scaleLvlKeys = {"auto", "1", "2", "3", "4", "5", "0"};
        String[] scaleLvlLabels = {"Automático", "1x (Nativo)", "2x", "3x", "4x", "5x", "Desligado"};
        String[] scaleTypeKeys = {"hybrid_bicubic", "xbrz", "hybrid", "bicubic"};
        String[] scaleTypeLabels = {"Híbrido + Bicúbico", "xBRZ", "Híbrido", "Bicúbico"};
        String[] depostKeys = {"auto", "enabled", "disabled"};
        String[] depostLabels = {"Automático", "Ativado", "Desativado"};
        String[] pspFilterKeys = {"auto", "nearest", "linear", "linear(FMV)"};
        String[] pspFilterLabels = {"Automático", "Mais próximo (nítido)", "Linear", "Linear (FMV)"};
        String[] bloomKeys = {"auto", "disabled", "Safe", "Balanced", "Aggressive"};
        String[] bloomLabels = {"Automático", "Desativado", "Safe", "Balanced", "Aggressive"};

        Spinner afSpinner = new Spinner(this);
        afSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, afLabels));
        afSpinner.setSelection(Math.max(0, java.util.Arrays.asList(afKeys).indexOf(pspCfg.anisotropicFiltering)));
        Spinner texScaleLvlSpinner = new Spinner(this);
        texScaleLvlSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, scaleLvlLabels));
        texScaleLvlSpinner.setSelection(Math.max(0, java.util.Arrays.asList(scaleLvlKeys).indexOf(pspCfg.textureScalingLevel)));
        Spinner texScaleTypeSpinner = new Spinner(this);
        texScaleTypeSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, scaleTypeLabels));
        texScaleTypeSpinner.setSelection(Math.max(0, java.util.Arrays.asList(scaleTypeKeys).indexOf(pspCfg.textureScalingType)));
        Spinner depostSpinner = new Spinner(this);
        depostSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, depostLabels));
        depostSpinner.setSelection(Math.max(0, java.util.Arrays.asList(depostKeys).indexOf(pspCfg.textureDeposterize)));
        Spinner texFilterSpinner = new Spinner(this);
        texFilterSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, pspFilterLabels));
        texFilterSpinner.setSelection(Math.max(0, java.util.Arrays.asList(pspFilterKeys).indexOf(pspCfg.textureFiltering)));
        Spinner bloomSpinner = new Spinner(this);
        bloomSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, bloomLabels));
        bloomSpinner.setSelection(Math.max(0, java.util.Arrays.asList(bloomKeys).indexOf(pspCfg.lowerResolutionForEffects)));

        panel.addView(text("MELHORIAS GRÁFICAS · PSP", 11, ACCENT, true), margins(-1, 8, -1, 6));
        panel.addView(text("Filtragem anisotrópica", 12, TEXT, true));
        panel.addView(afSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(text("Nível de escala de texturas", 12, TEXT, true));
        panel.addView(texScaleLvlSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(text("Tipo de upscaling", 12, TEXT, true));
        panel.addView(texScaleTypeSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(text("Deposterize", 12, TEXT, true));
        panel.addView(depostSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(text("Filtro de texturas PSP", 12, TEXT, true));
        panel.addView(texFilterSpinner, margins(-1, 2, -1, 8, 44));
        panel.addView(text("Reduzir resolução para efeitos (Bloom Hack)", 12, TEXT, true));
        panel.addView(bloomSpinner, margins(-1, 2, -1, 10, 44));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Pacote de Melhoria de Resolução")
                .setView(scroll)
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Restaurar original", (d, w) -> {
                    GraphicsResolutionPack.reset(this, "");
                    Toast.makeText(this, "Resolução restaurada para o padrão original/automático.", Toast.LENGTH_SHORT).show();
                })
                .setPositiveButton("Salvar", (d, w) -> {
                    String selSys = sysIds.get(Math.max(0, sysSpinner.getSelectedItemPosition()));
                    String chosenProf = profileKeys[Math.max(0, profileSpinner.getSelectedItemPosition())];
                    int chosenMult = Math.max(1, multSpinner.getSelectedItemPosition() + 1);
                    String chosenScale = scaleKeys[Math.max(0, scaleSpinner.getSelectedItemPosition())];
                    String chosenFilter = filterKeys[Math.max(0, filterSpinner.getSelectedItemPosition())];
                    if ("__global__".equals(selSys)) {
                        settings.profile = chosenProf;
                        settings.globalMultiplier = chosenMult;
                        settings.globalScaleMode = chosenScale;
                        settings.globalVideoFilter = chosenFilter;
                    } else {
                        GraphicsResolutionRules.SystemOverride ov = new GraphicsResolutionRules.SystemOverride();
                        ov.profile = chosenProf;
                        ov.multiplier = chosenMult;
                        ov.scaleMode = chosenScale;
                        ov.videoFilter = chosenFilter;
                        settings.systems.put(selSys, ov);
                    }
                    settings.pspEnhancements = new GraphicsResolutionRules.PspGraphicsEnhancements(
                            afKeys[Math.max(0, afSpinner.getSelectedItemPosition())],
                            scaleLvlKeys[Math.max(0, texScaleLvlSpinner.getSelectedItemPosition())],
                            scaleTypeKeys[Math.max(0, texScaleTypeSpinner.getSelectedItemPosition())],
                            depostKeys[Math.max(0, depostSpinner.getSelectedItemPosition())],
                            pspFilterKeys[Math.max(0, texFilterSpinner.getSelectedItemPosition())],
                            bloomKeys[Math.max(0, bloomSpinner.getSelectedItemPosition())]
                    );
                    GraphicsResolutionPack.save(this, settings);
                    Toast.makeText(this, "Melhoria de resolução salva para as próximas sessões.", Toast.LENGTH_SHORT).show();
                })
                .create();
        showDarkDialog(dialog);
    }

    private void launchActiveRemoteSession(org.json.JSONObject sessionPayload) {
        if (sessionPayload == null || !sessionPayload.optBoolean("active", false)) {
            Toast.makeText(this, "Nenhuma sessão ativa no PC no momento.", Toast.LENGTH_SHORT).show();
            return;
        }
        org.json.JSONObject remote = sessionPayload.optJSONObject("remoteGamepad");
        if (remote == null) {
            showMurbRemoteDialog();
            return;
        }
        String qr = remote.optString("qrUri", "");
        String p2Qr = remote.optString("p2QrUri", "");
        String title = sessionPayload.optString("gameTitle", "Jogo no PC");
        int assignedPlayer = Math.max(1, Math.min(4, sessionPayload.optInt("assignedPlayer", 1)));
        com.brumclassics.mobile.murb.MurbRemoteClient.PairingTarget target = com.brumclassics.mobile.murb.MurbRemoteClient.parseUri(qr);
        String host = target != null ? target.host : remote.optString("host", "");
        String pairedHost = bridgeClient.pairedHost();
        if (pairedHost != null && !pairedHost.isEmpty() && !"127.0.0.1".equals(pairedHost) && !"0.0.0.0".equals(pairedHost)) {
            host = pairedHost;
        } else if (host.isEmpty() || "127.0.0.1".equals(host) || "0.0.0.0".equals(host)) {
            host = pairedHost == null ? "" : pairedHost;
        }
        int port = target != null ? target.port : remote.optInt("port", 8089);
        String token = target != null ? target.token : remote.optString("token", "");
        String sys = target != null ? target.system : com.brumclassics.mobile.murb.MurbRemoteClient.normalizeSystem(remote.optString("system", "gamepad"));
        if (host != null && !host.isEmpty() && token != null && !token.isEmpty()) {
            murbTokenStore.save(MurbTokenStore.NAMESPACE_REMOTE, host, port, token, sys, title);
            startActivity(com.brumclassics.mobile.murb.MurbRemoteGamepadActivity.intent(
                    this, host, port, token, sys, title, assignedPlayer, p2Qr));
            UiMotion.applyStartTransition(this);
        } else {
            showMurbRemoteDialog();
        }
    }

    private void showMurbRemoteDialog() {
        MurbTokenStore.Target saved = murbTokenStore.load(MurbTokenStore.NAMESPACE_REMOTE);
        LinearLayout panel = gamingDialogPanel();
        panel.addView(text("Depende do PC · Rede Local (WebSocket 8089)", 13, ACCENT, true));
        AlertDialog[] dialogRef = new AlertDialog[1];
        if (activeRemoteGamepadSession != null && activeRemoteGamepadSession.optBoolean("active", false)) {
            String activeTitle = activeRemoteGamepadSession.optString("gameTitle", "Jogo ativo no PC");
            int activePlayer = Math.max(1, Math.min(4, activeRemoteGamepadSession.optInt("assignedPlayer", 1)));
            panel.addView(text("Sessão ativa detectada no PC pareado: " + activeTitle + " (P" + activePlayer + ")",
                    12, Color.rgb(188, 224, 255), true), margins(-1, 6, -1, 6));
            panel.addView(gamingAction("CONECTAR À SESSÃO ATIVA (SEM QR)", true, v -> {
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                launchActiveRemoteSession(activeRemoteGamepadSession);
            }), margins(-1, 0, -1, 10, 44));
        }
        panel.addView(gamingAction("LER QR CODE", false, v -> {
            if (dialogRef[0] != null) dialogRef[0].dismiss();
            launchQrScanner(REQUEST_QR_MURB, "murb");
        }), margins(-1, 4, -1, 10, 44));
        panel.addView(text("Ou digite código `MBC-...`, link `murb://...` ou IP/porta/token exibidos no PC:",
                11, Color.rgb(173, 180, 190), false), margins(-1, 0, -1, 8));

        EditText uriOrIp = pairingField("Código MBC-..., link murb://... ou IP", saved.host);
        EditText portField = pairingField("Porta", String.valueOf(saved.port > 0 ? saved.port : 8089));
        portField.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText tokenField = pairingField("Token MURB", saved.token);
        EditText sysField = pairingField("Sistema (ds, 3ds, wiiu, gamepad)", saved.system.isEmpty() ? "ds" : saved.system);
        panel.addView(uriOrIp, margins(-1, 0, -1, 8, 46));
        panel.addView(portField, margins(-1, 0, -1, 8, 46));
        panel.addView(tokenField, margins(-1, 0, -1, 8, 46));
        panel.addView(sysField, new LinearLayout.LayoutParams(-1, dp(46)));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Gamepad MURB para PC")
                .setView(scroll).setNegativeButton("Cancelar", null).setPositiveButton("Conectar", null).create();
        dialogRef[0] = dialog;
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String raw = uriOrIp.getText().toString().trim();
            MurbRemoteProtocol.PairingPayload userInput = MurbRemoteProtocol.parseUserInput(raw);
            String host = userInput != null ? userInput.host : raw;
            int port = userInput != null ? userInput.port : 8089;
            String token = userInput != null ? userInput.token : tokenField.getText().toString().trim().toUpperCase(Locale.ROOT);
            String sys = userInput != null ? userInput.system : MurbRemoteProtocol.normalizeSystem(sysField.getText().toString());
            String pcLabel = userInput != null ? userInput.pcName : "";
            if (userInput == null) {
                try { port = Integer.parseInt(portField.getText().toString().trim()); }
                catch (Exception e) { portField.setError("Porta inválida."); return; }
            }
            if (!MurbRemoteProtocol.isValidHost(host, false) || !MurbRemoteProtocol.isValidToken(token) || port < 1 || port > 65535) {
                uriOrIp.setError("Informe código `MBC-...`, link `murb://` ou IP e token válidos.");
                return;
            }
            murbTokenStore.save(MurbTokenStore.NAMESPACE_REMOTE, host, port, token, sys, pcLabel);
            dialog.dismiss();
            startActivity(MurbRemoteGamepadActivity.intent(this, host, port, token, sys, "", 1, ""));
            UiMotion.applyStartTransition(this);
            });
        });
        dialog.show();
    }

    private void showGamingRetroAccount() {
        LinearLayout panel = gamingDialogPanel();
        boolean hasToken = classicsRepository.hasRaRuntimeToken();
        boolean webApiOnly = classicsRepository.hasRaWebApiKeyOnly();

        LinearLayout statusBox = column();
        statusBox.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (hasToken) {
            statusBox.setBackground(background(Color.rgb(20, 34, 24), 8, ACCENT, 1));
            statusBox.addView(text("TOKEN DE RUNTIME ATIVO (SOFTCORE)", 10, ACCENT, true));
            statusBox.addView(text("Popups no jogo e desbloqueio em tempo real no BRUM Core estão habilitados (token protegido no Android Keystore).",
                    11, TEXT, false), margins(-1, 3, -1, 0));
        } else if (webApiOnly) {
            statusBox.setBackground(background(Color.rgb(42, 30, 16), 8, Color.rgb(255, 196, 102), 1));
            statusBox.addView(text("SOMENTE WEB API KEY SALVA", 10, Color.rgb(255, 196, 102), true));
            statusBox.addView(text("Popups no jogo desativados: apenas Web API Key salva. Entre com sua senha para ativar popups em tempo real.",
                    11, TEXT, false), margins(-1, 3, -1, 0));
        } else {
            statusBox.setBackground(background(SURFACE, 8, LINE, 1));
            statusBox.addView(text("CONTA NÃO AUTENTICADA", 10, MUTED, true));
            statusBox.addView(text("Informe usuário e senha para gerar o token de runtime no Keystore e exibir popups de conquistas durante os jogos.",
                    11, MUTED, false), margins(-1, 3, -1, 0));
        }
        panel.addView(statusBox, margins(-1, 0, -1, 10));

        EditText username = pairingField("Usuário RetroAchievements", classicsRepository.raUsername());
        EditText key = pairingField("Web API Key (opcional — consulta catálogo)", "");
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText runtimePass = pairingField("Senha RetroAchievements (não salva)", "");
        runtimePass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        String storedKey = classicsRepository.raKey();
        if (!storedKey.isEmpty()) key.setHint("Nova Web API Key (opcional para a mesma conta)");
        Button runtimeLogin = gamingAction(hasToken ? "Renovar token do runtime" : "Entrar para conquistas no jogo", !hasToken, v -> {});
        panel.addView(username, margins(-1, 0, -1, 8, 48));
        panel.addView(key, margins(-1, 0, -1, 8, 48));
        panel.addView(runtimePass, margins(-1, 0, -1, 10, 48));
        panel.addView(runtimeLogin, margins(-1, 0, -1, 8, 46));
        AlertDialog[] dialogRef = new AlertDialog[1];
        if (hasToken) {
            panel.addView(gamingAction("Desconectar token do runtime", false, v -> {
                try {
                    classicsRepository.clearRetroAchievementsRuntimeToken();
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                    Toast.makeText(this, "Token de runtime RetroAchievements removido.", Toast.LENGTH_SHORT).show();
                    refreshCurrentScreen();
                    showGamingRetroAccount();
                } catch (Exception error) {
                    Toast.makeText(this, error.getMessage() != null ? error.getMessage() : "Falha ao remover token do runtime.", Toast.LENGTH_LONG).show();
                }
            }), margins(-1, 0, -1, 8, 42));
        }
        panel.addView(gamingAction("Testar popup de conquista (design BRUM)", false, v -> {
            if (dialogRef[0] != null) dialogRef[0].dismiss();
            if (achievementOverlay != null) {
                achievementOverlay.enqueuePreview(new BrumAchievementOverlay.Payload(
                        "preview-" + System.currentTimeMillis(),
                        "preview-0",
                        "Conquista de Demonstração",
                        "Popup BRUMCLASSICS+ pronto para desbloqueios em tempo real.",
                        10,
                        ""
                ));
            }
        }), margins(-1, 0, -1, 4, 42));
        ScrollView fields = new ScrollView(this);
        fields.addView(panel);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("RetroAchievements").setView(fields)
                .setNegativeButton("Cancelar", null).setPositiveButton("Salvar", null).create();
        dialogRef[0] = dialog;
        runtimeLogin.setOnClickListener(v -> {
            String account = username.getText().toString().trim();
            String password = runtimePass.getText().toString();
            runtimePass.setText("");
            runtimeLogin.setEnabled(false);
            modelExecutor.execute(() -> {
                try {
                    String canon = classicsRepository.loginRetroAchievementsRuntime(account, password);
                    handler.post(() -> {
                        dialog.dismiss();
                        Toast.makeText(this, "Token RetroAchievements salvo para " + canon + " (Softcore).", Toast.LENGTH_LONG).show();
                        refreshCurrentScreen();
                    });
                } catch (Exception err) {
                    handler.post(() -> {
                        runtimeLogin.setEnabled(true);
                        runtimePass.setError(err.getMessage());
                    });
                }
            });
        });
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String account = username.getText().toString().trim();
            String apiKey = key.getText().toString().trim();
            if (apiKey.isEmpty() && account.equalsIgnoreCase(classicsRepository.raUsername())) apiKey = storedKey;
            try {
                classicsRepository.configureRetroAchievements(account, apiKey);
                dialog.dismiss();
                Toast.makeText(this, "Conta RetroAchievements salva.", Toast.LENGTH_SHORT).show();
                refreshCurrentScreen();
            } catch (Exception error) {
                key.setError("Preencha usuário e Web API Key para salvar.");
            }
            });
        });
        dialog.show();
    }

    private LinearLayout gamingDialogPanel() {
        LinearLayout panel = column();
        panel.setPadding(dp(22), dp(11), dp(22), dp(8));
        return panel;
    }

    private Button gamingAction(String title, boolean primary, View.OnClickListener action) {
        Button button = button(title);
        button.setTextSize(14);
        button.setTextColor(primary ? BG : TEXT);
        int ripple = primary ? Color.argb(65, 9, 10, 12) : Color.argb(48, 157, 255, 59);
        button.setBackground(interactiveBackground(primary ? ACCENT : SURFACE, 8, LINE, 1, ripple));
        button.setPadding(dp(14), 0, dp(14), 0);
        button.setOnClickListener(action);
        return button;
    }

    private FrameLayout gamingHero(String title, String platform, Game computer, LocalClassic local,
                                   String playtime, String achievements, Button action) {
        FrameLayout hero = new FrameLayout(this);
        int tint = computer != null ? computer.colorEnd : Color.rgb(45, 66, 51);
        hero.setBackground(new GradientDrawable(GradientDrawable.Orientation.BL_TR, new int[]{BG, tint}));
        ImageView artwork = new ImageView(this);
        artwork.setAlpha(.48f);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(artwork, new FrameLayout.LayoutParams(-1, -1));
        final boolean[] syncLoad = {true};
        if (computer != null && !computer.artworkPath.isEmpty()) {
            bridgeClient.loadArtwork(computer, bmp -> {
                if (bmp == null || isFinishing() || isDestroyed()) return;
                artwork.setImageBitmap(bmp);
                if (syncLoad[0]) artwork.setAlpha(.48f);
                else UiMotion.fadeInImage(artwork, .48f, 160L, this::animationsEnabled);
            });
        } else if (local != null) {
            localArtwork.load(local, bmp -> {
                if (bmp == null || isFinishing() || isDestroyed()) return;
                artwork.setImageBitmap(bmp);
                if (syncLoad[0]) artwork.setAlpha(.48f);
                else UiMotion.fadeInImage(artwork, .48f, 160L, this::animationsEnabled);
            });
        }
        syncLoad[0] = false;
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{BG, Color.argb(203, 9, 10, 12), Color.argb(20, 9, 10, 12)}));
        hero.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout info = column();
        info.setPadding(dp(18), dp(22), dp(18), dp(20));
        info.addView(text(platform, 14, Color.rgb(192, 201, 207), true));
        info.addView(text(title, 34, TEXT, true), margins(-1, 4, -1, 8));
        LinearLayout stats = row();
        if (playtime != null) stats.addView(gamingMetric(playtime, "Tempo jogado"), margins(-2, 0, 22, 0));
        if (achievements != null) stats.addView(gamingMetric(achievements, "Progresso"));
        info.addView(stats, margins(-1, 0, -1, 0));
        if (action != null) info.addView(action, margins(-2, 14, -1, 0, 44));
        hero.addView(info, new FrameLayout.LayoutParams(-1, -2));
        return hero;
    }

    private View gamingMetric(String value, String label) {
        LinearLayout metric = column();
        metric.addView(text(value, 16, TEXT, true));
        metric.addView(text(label, 12, Color.rgb(173, 180, 190), false));
        return metric;
    }

    private List<LocalClassic.Achievement> gamingRetroProgress(LocalClassic game) {
        return game.progressUsername.equalsIgnoreCase(classicsRepository.raUsername())
                ? game.achievements : java.util.Collections.emptyList();
    }

    private LinearLayout gamingAchievements(String source, int unlocked, int total, String emptyMessage, View.OnClickListener refresh) {
        LinearLayout panel = column();
        panel.setPadding(dp(15), dp(12), dp(15), dp(12));
        panel.setBackground(background(SURFACE, 11, LINE, 1));
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout labels = column();
        labels.addView(text("Conquistas", 22, TEXT, true));
        if (!source.isEmpty()) labels.addView(text(source, 13, Color.rgb(173, 180, 190), false));
        header.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        if (refresh != null) header.addView(gamingAction("Atualizar", false, refresh), margins(-2, 0, -1, 0, 44));
        panel.addView(header);
        if (total > 0) {
            int percent = Math.round(unlocked * 100f / total);
            panel.addView(text(unlocked + " de " + total + " desbloqueadas  ·  " + percent + "%", 14, ACCENT, true),
                    margins(-1, 8, -1, 5));
            panel.addView(progress(percent));
        } else {
            panel.addView(text(emptyMessage, 13, Color.rgb(173, 180, 190), false), margins(-1, 9, -1, 0));
        }
        return panel;
    }

    private LinearLayout gamingBadgeShelf(LinearLayout panel, int badgeCount) {
        LinearLayout shelf = row();
        if (badgeCount > 0) {
            HorizontalScrollView horizontal = new HorizontalScrollView(this);
            horizontal.setHorizontalScrollBarEnabled(false);
            horizontal.addView(shelf);
            panel.addView(horizontal, margins(-1, 12, -1, 0));
        }
        return shelf;
    }

    private View gamingBadgeCard(String title, boolean unlocked, ImageView image) {
        LinearLayout card = row();
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(9), dp(8), dp(9), dp(8));
        card.setBackground(background(RAISED, 8, LINE, 1));
        card.addView(image, margins(40, 0, 9, 0, 40));
        LinearLayout copy = column();
        TextView label = text(title, 12, TEXT, true);
        label.setMaxLines(2);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(label);
        copy.addView(text(unlocked ? "Desbloqueada" : "Bloqueada", 10, Color.rgb(173, 180, 190), false));
        card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        return card;
    }

    private void verifyGamingLocalAvailability() {
        if (verifyingGamingClassics) return;
        verifyingGamingClassics = true;
        modelExecutor.execute(() -> {
            List<LocalClassic> accessible = classicsRepository.accessibleForGaming();
            handler.post(() -> {
                verifyingGamingClassics = false;
                verifiedGamingClassics = accessible;
                if ("gaming".equals(currentScreen)) showGamingMode();
            });
        });
    }

    private void showGamingMode() {
        if (pokedexStore != null) pokedexStore.loadFromDisk();
        ScrollView scroll = scroll(); LinearLayout page = page(); scroll.addView(page);
        page.addView(gamingHeader(false));

        LinearLayout navTabs = row();
        navTabs.setGravity(Gravity.CENTER_VERTICAL);
        navTabs.addView(gamingSectionTab("JOGADOS RECENTEMENTE", "recent"), margins(-2, 0, 10, 0, 42));
        navTabs.addView(gamingSectionTab("BIBLIOTECA", "library"), margins(-2, 0, 10, 0, 42));
        navTabs.addView(gamingSectionTab("MYbrumCONTROL", "mybrumcontrol"), margins(-2, 0, 10, 0, 42));
        navTabs.addView(gamingSectionTab("EXTENSÕES", "extensions"), new LinearLayout.LayoutParams(-2, dp(42)));
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.addView(navTabs);
        page.addView(tabScroll, margins(-1, 14, -1, 6));

        if (activeRemoteGamepadSession != null && activeRemoteGamepadSession.optBoolean("active", false)) {
            LinearLayout sessionCard = gamingDialogPanel();
            sessionCard.setBackground(background(RAISED, 14, ACCENT, 1));
            String activeTitle = activeRemoteGamepadSession.optString("gameTitle", "Jogo em execução no PC");
            int activePlayer = Math.max(1, Math.min(4, activeRemoteGamepadSession.optInt("assignedPlayer", 1)));
            sessionCard.addView(text("SESSÃO ATIVA NO PC PAREADO · P" + activePlayer, 10, ACCENT, true));
            sessionCard.addView(text(activeTitle, 15, TEXT, true), margins(-1, 4, -1, 8));
            sessionCard.addView(gamingAction("CONECTAR GAMEPAD AO JOGO NO PC (SEM QR)", true,
                    v -> launchActiveRemoteSession(activeRemoteGamepadSession)), new LinearLayout.LayoutParams(-1, dp(44)));
            page.addView(sessionCard, margins(-1, 6, -1, 10));
        }

        if ("mybrumcontrol".equals(gamingSection)) {
            renderMyBrumControlSection(page);
            page.addView(space(22));
            setScreen("gaming", scroll);
            return;
        }

        if ("extensions".equals(gamingSection)) {
            renderGamingExtensionsSection(page);
            page.addView(space(22));
            setScreen("gaming", scroll);
            return;
        }

        GamingCatalogData catalogData = buildGamingCatalogData(false);
        List<GamingModeCatalog.Descriptor> allDescriptors = catalogData.descriptors;
        GamingModeCatalog.Favorites favorites = loadGamingFavorites();

        if (!allDescriptors.isEmpty()) {
            java.util.Map<String, Integer> consoleCounts = new java.util.LinkedHashMap<>();
            for (GamingModeCatalog.Descriptor d : allDescriptors) {
                String ck = (d.consoleKey == null || d.consoleKey.isEmpty()) ? "unidentified" : d.consoleKey;
                consoleCounts.put(ck, (consoleCounts.containsKey(ck) ? consoleCounts.get(ck) : 0) + 1);
            }
            if (!"all".equals(gamingConsoleFilter) && !consoleCounts.containsKey(gamingConsoleFilter)) {
                gamingConsoleFilter = "all";
            }

            LinearLayout filterBar = column();
            filterBar.setPadding(dp(12), dp(10), dp(12), dp(10));
            filterBar.setBackground(background(SURFACE, 12, LINE, 1));
            LinearLayout searchRow = row();
            searchRow.setGravity(Gravity.CENTER_VERTICAL);
            EditText searchInput = new EditText(this);
            searchInput.setHint("Pesquisar jogos clássicos...");
            searchInput.setHintTextColor(MUTED);
            searchInput.setTextColor(TEXT);
            searchInput.setTextSize(12);
            searchInput.setSingleLine(true);
            searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            searchInput.setText(gamingSearchQuery);
            searchInput.setSelection(gamingSearchQuery.length());
            searchInput.setPadding(dp(12), dp(8), dp(12), dp(8));
            searchInput.setBackground(background(RAISED, 8, LINE, 1));
            searchRow.addView(searchInput, new LinearLayout.LayoutParams(0, dp(40), 1));
            Button clearBtn = gamingAction("Limpar", false, v -> {});
            clearBtn.setVisibility(gamingSearchQuery.isEmpty() && "all".equals(gamingConsoleFilter) ? View.GONE : View.VISIBLE);
            LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(-2, dp(40));
            clearLp.leftMargin = dp(8);
            searchRow.addView(clearBtn, clearLp);
            filterBar.addView(searchRow, new LinearLayout.LayoutParams(-1, -2));

            HorizontalScrollView chipScroll = new HorizontalScrollView(this);
            chipScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout chipRow = row();
            filterBar.addView(chipScroll, margins(-1, 8, -1, 0));
            chipScroll.addView(chipRow);
            page.addView(filterBar, margins(-1, 8, -1, 8));

            LinearLayout gamingCatalogContainer = column();
            page.addView(gamingCatalogContainer, new LinearLayout.LayoutParams(-1, -2));

            final Runnable[] rebuildChipsHolder = new Runnable[1];
            final Runnable[] renderCatalogHolder = new Runnable[1];
            renderCatalogHolder[0] = () -> {
                gamingCatalogContainer.removeAllViews();
                GamingModeCatalog.Favorites currentFavorites = loadGamingFavorites();
                List<GamingModeCatalog.Descriptor> filteredDescriptors = new ArrayList<>();
                for (GamingModeCatalog.Descriptor d : allDescriptors) {
                    if (GamingModeRules.matchesFilter(d.title, d.consoleKey, gamingSearchQuery, gamingConsoleFilter)) {
                        filteredDescriptors.add(d);
                    }
                }
                boolean hasFilter = !gamingSearchQuery.trim().isEmpty() || !"all".equals(gamingConsoleFilter);
                clearBtn.setVisibility(hasFilter ? View.VISIBLE : View.GONE);

                if (filteredDescriptors.isEmpty()) {
                    LinearLayout empty = column();
                    empty.setPadding(dp(18), dp(20), dp(18), dp(20));
                    empty.setBackground(background(SURFACE, 10, LINE, 1));
                    empty.addView(text("Nenhum jogo encontrado", 13, TEXT, true));
                    empty.addView(text("Nenhum clássico corresponde à pesquisa ou ao console selecionado.", 10, MUTED, false), margins(-1, 6, -1, 10));
                    Button resetEmpty = gamingAction("Limpar pesquisa e filtros", true, v -> {
                        gamingSearchQuery = "";
                        gamingConsoleFilter = "all";
                        searchInput.setText("");
                        rebuildChipsHolder[0].run();
                        renderCatalogHolder[0].run();
                    });
                    empty.addView(resetEmpty, new LinearLayout.LayoutParams(-2, dp(40)));
                    gamingCatalogContainer.addView(empty, margins(-1, 14, -1, 0));
                    return;
                }

                if ("recent".equals(gamingSection)) {
                    List<GamingModeCatalog.Descriptor> recentList = GamingModeCatalog.recent(filteredDescriptors, currentFavorites.keys, 24);
                    if (recentList.isEmpty()) {
                        LinearLayout emptyRecent = column();
                        emptyRecent.setPadding(dp(18), dp(22), dp(18), dp(22));
                        emptyRecent.setBackground(background(SURFACE, 12, LINE, 1));
                        emptyRecent.addView(text("NENHUM FAVORITO OU JOGO RECENTE", 13, TEXT, true));
                        emptyRecent.addView(text("Favorite jogos na estrela ★ ou abra qualquer título em Biblioteca para que ele apareça aqui.",
                                11, MUTED, false), margins(-1, 6, -1, 12));
                        emptyRecent.addView(gamingAction("Explorar Biblioteca", true, v -> {
                            gamingSection = "library";
                            showGamingMode();
                        }), new LinearLayout.LayoutParams(-2, dp(44)));
                        gamingCatalogContainer.addView(emptyRecent, margins(-1, 14, -1, 0));
                        return;
                    }

                    GamingModeCatalog.Descriptor heroDesc = recentList.get(0);
                    LocalClassic heroLocal = primaryLocal(heroDesc, catalogData);
                    Game heroPc = primaryPc(heroDesc, catalogData);
                    ClassicDriveCloudRules.CloudGameEntry heroDrive = primaryDrive(heroDesc, catalogData);
                    String heroSub = heroLocal != null
                            ? formatClassicTime(heroLocal.creditedSeconds)
                            : (heroPc != null ? heroPc.playedLabel() : "Na nuvem (Google Drive)");
                    Button heroCta = gamingAction(heroLocal == null && heroDrive != null && isDriveDownloading(heroDrive)
                            ? "Baixando…" : (heroLocal == null && heroDrive != null ? "↓ Baixar / Detalhes" : "Detalhes"),
                            true, v -> openGamingDescriptor(heroDesc, catalogData));
                    gamingCatalogContainer.addView(gamingHero(
                            heroDesc.title,
                            gamingConsoleLabel(heroDesc.consoleKey),
                            heroPc,
                            heroLocal,
                            heroSub,
                            null,
                            heroCta
                    ), margins(-1, 6, -1, 0));

                    gamingCatalogContainer.addView(
                            sectionHeading("FAVORITOS E JOGADOS RECENTEMENTE", recentList.size() + " JOGOS", null),
                            margins(-1, 20, -1, 10));
                    renderDescriptorGrid(gamingCatalogContainer, recentList, catalogData, currentFavorites, renderCatalogHolder[0]);
                } else {
                    List<GamingModeCatalog.Descriptor> libraryList = GamingModeCatalog.library(filteredDescriptors);
                    gamingCatalogContainer.addView(
                            sectionHeading("CATÁLOGO COMPLETO", libraryList.size() + " JOGOS", null),
                            margins(-1, 14, -1, 10));
                    renderDescriptorGrid(gamingCatalogContainer, libraryList, catalogData, currentFavorites, renderCatalogHolder[0]);
                }
            };

            rebuildChipsHolder[0] = () -> {
                chipRow.removeAllViews();
                List<String> keys = new ArrayList<>();
                keys.add("all");
                List<String> sortedConsoles = new ArrayList<>();
                for (String k : consoleCounts.keySet()) {
                    if (!"unidentified".equals(k)) sortedConsoles.add(k);
                }
                sortedConsoles.sort((a, b) -> GamingModeRules.consoleDisplayName(a).compareToIgnoreCase(GamingModeRules.consoleDisplayName(b)));
                keys.addAll(sortedConsoles);
                if (consoleCounts.containsKey("unidentified")) keys.add("unidentified");

                for (String k : keys) {
                    boolean active = k.equals(gamingConsoleFilter);
                    String label = "all".equals(k)
                            ? GamingModeRules.consoleDisplayName(k)
                            : GamingModeRules.consoleDisplayName(k) + " (" + consoleCounts.get(k) + ")";
                    Button chip = gamingAction(label, active, v -> {
                        gamingConsoleFilter = k;
                        rebuildChipsHolder[0].run();
                        renderCatalogHolder[0].run();
                    });
                    chip.setTextSize(10);
                    chip.setPadding(dp(12), 0, dp(12), 0);
                    chipRow.addView(chip, margins(-2, 0, 8, 0, 34));
                }
            };

            clearBtn.setOnClickListener(v -> {
                gamingSearchQuery = "";
                gamingConsoleFilter = "all";
                searchInput.setText("");
                rebuildChipsHolder[0].run();
                renderCatalogHolder[0].run();
            });
            searchInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    gamingSearchQuery = s == null ? "" : s.toString();
                    if (activeGamingSearchRunnable != null) handler.removeCallbacks(activeGamingSearchRunnable);
                    activeGamingSearchRunnable = () -> renderCatalogHolder[0].run();
                    handler.postDelayed(activeGamingSearchRunnable, 130L);
                }
            });

            rebuildChipsHolder[0].run();
            renderCatalogHolder[0].run();
        }

        if (allDescriptors.isEmpty()) {
            LinearLayout empty = column(); empty.setPadding(dp(20), dp(24), dp(20), dp(24)); empty.setBackground(background(SURFACE, 8, LINE, 1));
            empty.addView(text(verifyingGamingClassics ? "VERIFICANDO JOGOS..." : "NENHUM JOGO PRONTO", 13, TEXT, true));
            empty.addView(text(verifyingGamingClassics
                    ? "Conferindo os arquivos disponíveis neste celular."
                    : "Toque na engrenagem acima para selecionar uma pasta de ROMs, configurar o Google Drive ou sincronizar os Classics do computador.", 10, MUTED, false), margins(-1, 8, -1, 0));
            page.addView(empty, margins(-1, 28, -1, 0));
        }
        page.addView(space(22));
        setScreen("gaming", scroll);
    }

    private static final class GamingCatalogData {
        final List<GamingModeCatalog.Descriptor> descriptors;
        final Map<String, GamingModeCatalog.Descriptor> byKey = new LinkedHashMap<>();
        final Map<String, LocalClassic> localById = new HashMap<>();
        final Map<String, Game> pcById = new HashMap<>();
        final Map<String, ClassicDriveCloudRules.CloudGameEntry> driveById = new HashMap<>();

        GamingCatalogData(List<GamingModeCatalog.Descriptor> descriptors) {
            this.descriptors = descriptors;
            if (descriptors != null) {
                for (GamingModeCatalog.Descriptor d : descriptors) byKey.put(d.key, d);
            }
        }
    }

    private GamingCatalogData buildGamingCatalogData(boolean includeFallbackLocal) {
        if (verifiedGamingClassics == null && !classicsRepository.all().isEmpty()) {
            verifyGamingLocalAvailability();
        } else if (verifiedGamingClassics == null) {
            verifiedGamingClassics = new ArrayList<>();
        }
        List<LocalClassic> localGames = new ArrayList<>();
        if (verifiedGamingClassics != null && !verifiedGamingClassics.isEmpty()) {
            localGames.addAll(verifiedGamingClassics);
        } else if (includeFallbackLocal) {
            for (LocalClassic item : classicsRepository.all()) {
                if (item.uri != null && !item.uri.isEmpty()) localGames.add(item);
            }
        }

        List<Game> installedGames = new ArrayList<>();
        for (Game g : games) {
            if (GamingModeRules.includes(g)) installedGames.add(g);
        }

        ClassicDriveCloudRules.ScanCheckpoint driveCp = driveCloudService.getCheckpoint();
        List<ClassicDriveCloudRules.CloudGameEntry> cloudOnlyGames = new ArrayList<>();
        for (ClassicDriveCloudRules.CloudGameEntry entry : driveCp.sortedItems()) {
            if (ClassicDriveCloudRules.isAvailabilityPlayableLocally(entry.downloadedLocalPath)) continue;
            LocalClassic existingLocal = classicsRepository.find("drive:" + entry.id);
            if (existingLocal != null && classicsRepository.isAccessible(existingLocal)) continue;
            cloudOnlyGames.add(entry);
        }

        List<GamingModeCatalog.Source> sources = new ArrayList<>(localGames.size() + installedGames.size() + cloudOnlyGames.size());
        Map<String, LocalClassic> localMap = new HashMap<>();
        for (LocalClassic local : localGames) {
            localMap.put(local.id, local);
            sources.add(new GamingModeCatalog.Source(
                    "local", local.id, local.title, local.systemId,
                    local.filename, local.relativePath, local.lastPlayedAt, local.fileSize));
        }
        Map<String, Game> pcMap = new HashMap<>();
        for (Game game : installedGames) {
            pcMap.put(game.id, game);
            sources.add(new GamingModeCatalog.Source(
                    "pc", game.id, game.title, game.platform,
                    "", "", MobileUiRules.parseIsoTimestampMs(game.lastPlayedAt), 0L));
        }
        Map<String, ClassicDriveCloudRules.CloudGameEntry> driveMap = new HashMap<>();
        for (ClassicDriveCloudRules.CloudGameEntry entry : cloudOnlyGames) {
            driveMap.put(entry.id, entry);
            sources.add(new GamingModeCatalog.Source(
                    "drive", entry.id, entry.title, entry.systemHint,
                    entry.name, entry.parentRelativePath, 0L, entry.sizeBytes));
        }
        List<GamingModeCatalog.Descriptor> descriptors = GamingModeCatalog.build(sources);
        GamingCatalogData data = new GamingCatalogData(descriptors);
        data.localById.putAll(localMap);
        data.pcById.putAll(pcMap);
        data.driveById.putAll(driveMap);
        return data;
    }

    private GamingModeCatalog.Descriptor findDescriptorByKey(GamingCatalogData data, String key) {
        if (data == null || key == null || key.isEmpty()) return null;
        for (GamingModeCatalog.Descriptor d : data.descriptors) {
            if (key.equals(d.key)) return d;
        }
        return null;
    }

    private LocalClassic primaryLocal(GamingModeCatalog.Descriptor d, GamingCatalogData data) {
        if (d == null || d.local.isEmpty()) return null;
        return data.localById.get(d.local.get(0).id);
    }

    private Game primaryPc(GamingModeCatalog.Descriptor d, GamingCatalogData data) {
        if (d == null) return null;
        if (!d.pc.isEmpty()) {
            Game g = data.pcById.get(d.pc.get(0).id);
            if (g != null) return g;
        }
        LocalClassic local = primaryLocal(d, data);
        return local != null ? launcherGameFor(local) : null;
    }

    private ClassicDriveCloudRules.CloudGameEntry primaryDrive(GamingModeCatalog.Descriptor d, GamingCatalogData data) {
        if (d == null || d.drive.isEmpty()) return null;
        return data.driveById.get(d.drive.get(0).id);
    }

    private String gamingConsoleLabel(String consoleKey) {
        if (consoleKey == null || consoleKey.isEmpty() || "unidentified".equals(consoleKey)) return "CLASSICS";
        return GamingModeRules.consoleDisplayName(consoleKey).toUpperCase(Locale.ROOT);
    }

    private int gamingGridColumns() {
        int sw = getResources().getConfiguration().screenWidthDp;
        if (sw >= 840) return 4;
        if (sw >= 600) return 3;
        return 2;
    }

    private void renderDescriptorGrid(LinearLayout container,
                                      List<GamingModeCatalog.Descriptor> items,
                                      GamingCatalogData data,
                                      GamingModeCatalog.Favorites favorites,
                                      Runnable onStarChanged) {
        container.setClipChildren(false);
        container.setClipToPadding(false);
        int cols = gamingGridColumns();
        int rowCount = (items.size() + cols - 1) / cols;
        for (int r = 0; r < rowCount; r++) {
            LinearLayout rowLayout = row();
            rowLayout.setClipChildren(false);
            rowLayout.setClipToPadding(false);
            rowLayout.setBaselineAligned(false);
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (c < cols - 1) lp.rightMargin = dp(10);
                if (idx < items.size()) {
                    rowLayout.addView(gamingDescriptorCard(items.get(idx), data, favorites, onStarChanged), lp);
                } else {
                    rowLayout.addView(new Space(this), lp);
                }
            }
            container.addView(rowLayout, margins(-1, 0, -1, 14));
        }
    }

    private View gamingDescriptorCard(GamingModeCatalog.Descriptor d,
                                        GamingCatalogData data,
                                        GamingModeCatalog.Favorites favorites,
                                        Runnable onStarChanged) {
        LinearLayout card = column();
        card.setPadding(dp(4), dp(4), dp(4), dp(6));
        card.setBackground(interactiveBackground(Color.TRANSPARENT, 8, Color.TRANSPARENT, 0, Color.argb(44, 157, 255, 59)));
        attachPressScale(card);
        attachFocusHighlight(card);
        FrameLayout media = new FrameLayout(this);
        Game pcGame = primaryPc(d, data);
        LocalClassic localGame = primaryLocal(d, data);
        ClassicDriveCloudRules.CloudGameEntry driveEntry = primaryDrive(d, data);
        int mediaH = 186;
        if (pcGame != null) {
            media.addView(cover(pcGame, -1, mediaH), new FrameLayout.LayoutParams(-1, dp(mediaH)));
        } else if (localGame != null) {
            media.addView(localClassicArtwork(localGame, mediaH), new FrameLayout.LayoutParams(-1, dp(mediaH)));
        } else {
            FrameLayout placeholder = new FrameLayout(this);
            placeholder.setBackground(background(Color.rgb(18, 28, 38), 5, Color.argb(95, 56, 189, 248), 1));
            TextView fallback = text(d.title, 14, TEXT, true);
            fallback.setGravity(Gravity.CENTER);
            fallback.setPadding(dp(10), dp(10), dp(10), dp(10));
            placeholder.addView(fallback, new FrameLayout.LayoutParams(-1, -1));
            media.addView(placeholder, new FrameLayout.LayoutParams(-1, dp(mediaH)));
        }

        if (d.multiDisc && d.discs.size() > 1) {
            TextView discBadge = text(d.discs.size() + " DISCOS", 8, BG, true);
            discBadge.setBackground(background(ACCENT, 8, Color.TRANSPARENT, 0));
            discBadge.setPadding(dp(6), dp(3), dp(6), dp(3));
            FrameLayout.LayoutParams discLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            discLp.leftMargin = dp(6);
            discLp.topMargin = dp(6);
            media.addView(discBadge, discLp);
        }

        boolean fav = GamingModeCatalog.isFavorite(d, favorites.keys);
        Button starBtn = button(fav ? "★" : "☆");
        starBtn.setTextSize(15);
        starBtn.setTextColor(fav ? ACCENT : TEXT);
        starBtn.setPadding(0, 0, 0, 0);
        starBtn.setBackground(background(Color.argb(175, 9, 10, 12), 14,
                fav ? ACCENT : Color.argb(90, 255, 255, 255), 1));
        starBtn.setContentDescription(fav ? "Remover dos favoritos" : "Adicionar aos favoritos");
        starBtn.setOnClickListener(v -> {
            toggleGamingDescriptorFavorite(d.key);
            if (onStarChanged != null) onStarChanged.run();
        });
        FrameLayout.LayoutParams starLp = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP | Gravity.END);
        starLp.rightMargin = dp(6);
        starLp.topMargin = dp(6);
        media.addView(starBtn, starLp);

        boolean hasDrive = driveEntry != null;
        boolean driveSupportedOnMobile = localGame != null || !hasDrive
                || ClassicDriveCloudRules.isSupportedOnMobile(driveEntry.systemHint, driveEntry.name);
        if (!d.playableLocally && hasDrive && driveSupportedOnMobile) {
            FrameLayout.LayoutParams dlLp = new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.BOTTOM | Gravity.END);
            dlLp.rightMargin = dp(6);
            dlLp.bottomMargin = dp(6);
            media.addView(createDriveDownloadBadge(driveEntry, true), dlLp);
        }

        card.addView(media, new LinearLayout.LayoutParams(-1, dp(mediaH)));
        card.addView(text(gamingConsoleLabel(d.consoleKey), 7, Color.rgb(173, 180, 190), true), margins(-1, 7, -1, 2));
        TextView titleView = text(d.title, 11, TEXT, true);
        titleView.setMaxLines(2);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(titleView);

        boolean driveBusy = hasDrive && isDriveDownloading(driveEntry);
        GamingModeRules.AvailabilityState availability = GamingModeRules.resolveAvailability(
                !d.local.isEmpty() || hasDrive, d.playableLocally, hasDrive, driveBusy, driveSupportedOnMobile);
        String statusText;
        int statusColor;
        if (availability == GamingModeRules.AvailabilityState.INCOMPATIBLE) {
            statusText = pcGame != null ? GamingModeRules.LABEL_INCOMPATIBLE + " · PC" : GamingModeRules.LABEL_INCOMPATIBLE;
            statusColor = Color.rgb(251, 146, 60);
        } else if (availability == GamingModeRules.AvailabilityState.AVAILABLE) {
            statusText = GamingModeRules.commonCardAvailabilityLabel(true) + (hasDrive && d.multiDisc ? " · Drive" : "");
            statusColor = ACCENT;
        } else if (availability == GamingModeRules.AvailabilityState.DOWNLOADING) {
            Integer pct = driveEntry != null ? driveDownloadPercentById.get(driveEntry.id) : null;
            statusText = pct != null ? "Baixando " + pct + "%" : GamingModeRules.LABEL_DOWNLOADING;
            statusColor = Color.rgb(251, 146, 60);
        } else if (availability == GamingModeRules.AvailabilityState.IN_CLOUD) {
            statusText = GamingModeRules.LABEL_IN_CLOUD;
            statusColor = Color.rgb(56, 189, 248);
        } else {
            statusText = GamingModeRules.commonCardAvailabilityLabel(false);
            statusColor = MUTED;
        }
        card.addView(text(statusText, 9, statusColor, true), margins(-1, 3, -1, 0));
        card.setOnClickListener(v -> openGamingDescriptor(d, data));
        card.setFocusable(true);
        return card;
    }

    private void openGamingDescriptor(GamingModeCatalog.Descriptor d, GamingCatalogData data) {
        if (d == null) { showGamingMode(); return; }
        if (!d.local.isEmpty() || !d.drive.isEmpty()) {
            int preferredIdx = 0;
            for (int i = 0; i < d.discs.size(); i++) {
                GamingModeCatalog.Disc disc = d.discs.get(i);
                if (disc.local != null || disc.drive != null) {
                    preferredIdx = i;
                    break;
                }
            }
            selectedGamingDiscIndex = preferredIdx;
            gamingAutoIdStatus = "";
            showGamingUnifiedGame(d, data);
            return;
        }
        Game pc = primaryPc(d, data);
        if (pc != null) showGamingGame(pc);
        else showGamingMode();
    }

    private Button gamingSectionTab(String label, String sectionKey) {
        boolean selected = sectionKey.equals(gamingSection);
        Button tab = button(label);
        tab.setTextSize(12);
        tab.setTextColor(selected ? ACCENT : TEXT);
        tab.setBackground(interactiveBackground(
                selected ? Color.argb(34, 157, 255, 59) : Color.TRANSPARENT, 8,
                selected ? Color.argb(110, 157, 255, 59) : Color.TRANSPARENT, 1,
                Color.argb(48, 157, 255, 59)));
        attachFocusHighlight(tab);
        tab.setPadding(dp(14), 0, dp(14), 0);
        tab.setOnClickListener(v -> {
            gamingSection = sectionKey;
            showGamingMode();
        });
        return tab;
    }

    private void syncPokedexWithLauncher(boolean interactive) {
        if (pokedexStore == null || bridgeClient == null || !bridgeClient.isConfigured() || !"connected".equals(syncState)) {
            if (interactive) {
                pokedexSyncFeedback = "Modo offline ativo. A coleção local permanece salva neste aparelho e sincronizará quando o PC estiver online.";
                if ("gaming".equals(currentScreen) && "extensions".equals(gamingSection)) showGamingMode();
            }
            return;
        }
        if (pokedexSyncing) return;
        pokedexSyncing = true;
        if (interactive) {
            pokedexSyncFeedback = "Sincronizando Pokédex Universal com o PC…";
            if ("gaming".equals(currentScreen) && "extensions".equals(gamingSection)) showGamingMode();
        }
        modelExecutor.execute(() -> {
            try {
                pokedexStore.loadFromDisk();
                org.json.JSONObject localPayload = pokedexStore.toSyncStateJson();
                org.json.JSONObject syncRes = bridgeClient.syncPokedexBlocking(localPayload, 6000);
                org.json.JSONObject remoteState = syncRes != null && syncRes.optJSONObject("state") != null
                        ? syncRes.optJSONObject("state")
                        : bridgeClient.fetchPokedexStateBlocking(6000);
                com.brumclassics.mobile.extensions.PokedexUniversalEngine.MergeOutcome merged =
                        pokedexStore.mergeSyncPayload(remoteState);
                handler.post(() -> {
                    pokedexSyncing = false;
                    if (interactive) {
                        pokedexSyncFeedback = "Pokédex sincronizada com o PC (" + merged.totalRecords + " registros verificados).";
                    }
                    if ("gaming".equals(currentScreen) && "extensions".equals(gamingSection)) showGamingMode();
                });
            } catch (Exception error) {
                handler.post(() -> {
                    pokedexSyncing = false;
                    if (interactive) {
                        pokedexSyncFeedback = "Coleção local preservada. Não foi possível sincronizar: " + error.getMessage();
                        if ("gaming".equals(currentScreen) && "extensions".equals(gamingSection)) showGamingMode();
                    }
                });
            }
        });
    }

    private void showPokedexBackupDialog() {
        if (pokedexStore == null) return;
        String currentBackup = "";
        try {
            currentBackup = pokedexStore.exportBackupJson().toString(2);
        } catch (Exception ignored) {}
        LinearLayout panel = gamingDialogPanel();
        panel.addView(text("O pacote JSON abaixo inclui todos os registros permanentes (normais e shinies) do seu perfil com verificação de integridade SHA-256 para sobreviver à reinstalação do aplicativo.", 12, Color.rgb(173, 180, 190), false));
        EditText jsonEditor = companionEditor("BACKUP JSON (SHA-256)", currentBackup, "Cole aqui o JSON de backup da Pokédex...");
        panel.addView(jsonEditor, margins(-1, 10, -1, 8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Backup Verificado SHA-256 · Pokédex")
                .setView(scroll)
                .setNeutralButton("Copiar JSON", null)
                .setPositiveButton("Restaurar JSON", null)
                .setNegativeButton("Fechar", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("BrumPokedexBackup", jsonEditor.getText().toString()));
                    Toast.makeText(this, "Backup copiado para a área de transferência.", Toast.LENGTH_SHORT).show();
                }
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    com.brumclassics.mobile.extensions.PokedexUniversalEngine.MergeOutcome restored =
                            pokedexStore.restoreBackupJson(new org.json.JSONObject(jsonEditor.getText().toString()));
                    pokedexSyncFeedback = "Backup restaurado com sucesso (" + restored.totalRecords + " registros verificados).";
                    dialog.dismiss();
                    showGamingMode();
                } catch (Exception err) {
                    Toast.makeText(this, err.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        });
        dialog.show();
    }

    private void renderGamingExtensionsSection(LinearLayout page) {
        com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedView view = pokedexStore.projectView(pokedexScope);
        boolean enabled = pokedexStore.isExtensionEnabled();
        float density = getResources().getDisplayMetrics().density;
        int shinyGold = com.brumclassics.mobile.extensions.KantoPokedexUiHelper.SHINY_GOLD;
        int mintGreen = Color.rgb(134, 239, 172);

        // 1. Modular Extension Header Card
        LinearLayout headerCard = column();
        headerCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        headerCard.setBackground(background(SURFACE, 12, LINE, 1));

        LinearLayout topRow = row();
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = column();
        LinearLayout badgesRow = row();
        badgesRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView extBadge = text("EXTENSÃO 001", 9, BG, true);
        extBadge.setBackground(background(ACCENT, 10, Color.TRANSPARENT, 0));
        extBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
        badgesRow.addView(extBadge, margins(-2, 0, 8, 0));
        badgesRow.addView(text("KANTO EDITION · G1–G7 (#001–#809)", 9, MUTED, true));
        titleCol.addView(badgesRow);
        titleCol.addView(text("Pokédex Universal", 20, TEXT, true), margins(-1, 4, -1, 2));
        titleCol.addView(text("Coleção permanente por perfil · G1–G7 (#001–#809) · Detecção nativa BRUM Core", 11, MUTED, false));
        topRow.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout counters = row();
        LinearLayout headerNormalCounter = com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoCounterBox(
                this, "NORMAIS", view.normalDiscovered + "/" + view.pokemonTab.size(), mintGreen, density);
        LinearLayout headerShinyCounter = com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoCounterBox(
                this, "✦ SHINIES", String.valueOf(view.shinyDiscovered), shinyGold, density);
        counters.addView(headerNormalCounter, margins(-2, 0, 8, 0));
        counters.addView(headerShinyCounter);
        topRow.addView(counters);
        headerCard.addView(topRow);

        LinearLayout actionsRow = row();
        actionsRow.setGravity(Gravity.CENTER_VERTICAL);
        final Runnable[] closePokedexHolder = new Runnable[1];
        if (enabled) {
            Button toggleDevice = gamingAction(pokedexDeviceOpen ? "FECHAR POKÉDEX" : "ABRIR POKÉDEX", true, v -> {
                if (!pokedexDeviceOpen) {
                    if (Build.VERSION.SDK_INT >= 30) v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
                    else v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                    animatePokedexOpen = animationsEnabled();
                    pokedexDeviceOpen = true;
                    showGamingMode();
                } else if (closePokedexHolder[0] != null) {
                    closePokedexHolder[0].run();
                } else {
                    animatePokedexOpen = false;
                    pokedexDeviceOpen = false;
                    showGamingMode();
                }
            });
            actionsRow.addView(toggleDevice, margins(-2, 0, 8, 0, 44));
        }
        Button syncBtn = gamingAction(pokedexSyncing ? "SINCRONIZANDO…" : "SINCRONIZAR COM PC", false, v -> syncPokedexWithLauncher(true));
        syncBtn.setEnabled(!pokedexSyncing);
        actionsRow.addView(syncBtn, margins(-2, 0, 8, 0, 44));

        Button backupBtn = gamingAction("BACKUP SHA-256", false, v -> showPokedexBackupDialog());
        actionsRow.addView(backupBtn, margins(-2, 0, 8, 0, 44));

        View spacer = new View(this);
        actionsRow.addView(spacer, new LinearLayout.LayoutParams(0, dp(1), 1));

        Switch enableSwitch = new Switch(this);
        enableSwitch.setText(enabled ? "Ativa" : "Desativada");
        enableSwitch.setTextColor(enabled ? ACCENT : MUTED);
        enableSwitch.setChecked(enabled);
        enableSwitch.setOnCheckedChangeListener((btn, isChecked) -> {
            pokedexStore.setExtensionEnabled(isChecked);
            if (!isChecked) pokedexDeviceOpen = false;
            showGamingMode();
        });
        actionsRow.addView(enableSwitch);
        headerCard.addView(actionsRow, margins(-1, 12, -1, 0));

        if (!pokedexSyncFeedback.isEmpty()) {
            headerCard.addView(text(pokedexSyncFeedback, 11, ACCENT, false), margins(-1, 8, -1, 0));
        }
        page.addView(headerCard, margins(-1, 10, -1, 0));

        if (!enabled) {
            LinearLayout disabledCard = column();
            disabledCard.setPadding(dp(18), dp(18), dp(18), dp(18));
            disabledCard.setBackground(background(SURFACE, 12, LINE, 1));
            disabledCard.addView(text("Extensão Pokédex Universal desativada", 16, TEXT, true));
            disabledCard.addView(text("Seus registros permanentes continuam preservados com segurança neste perfil. Ative a chave acima para abrir a Pokédex e detectar novas capturas.", 12, MUTED, false), margins(-1, 6, -1, 0));
            page.addView(disabledCard, margins(-1, 14, -1, 0));
            return;
        }

        // 2. Classic Red Kanto Closed Pokédex Device Card
        if (!pokedexDeviceOpen) {
            LinearLayout closedShell = row();
            closedShell.setGravity(Gravity.CENTER_VERTICAL);
            closedShell.setPadding(dp(20), dp(18), dp(20), dp(18));
            closedShell.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoRedBody(dp(18), dp(2)));

            closedShell.addView(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoOpticalBlueLens(this, 48, density), margins(-2, 0, 12, 0));
            LinearLayout closedLeds = com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoStatusLeds(this, 8, density);
            closedShell.addView(closedLeds, margins(-2, 0, 12, 0));
            closedShell.addView(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoLatchTriangle(this, density), margins(-2, 0, 10, 0));

            View closedHinge = new View(this);
            closedHinge.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.rgb(139, 13, 19), Color.rgb(240, 90, 94), Color.rgb(109, 8, 13)}
            ));
            closedShell.addView(closedHinge, margins(8, 0, 14, 0, 56));

            LinearLayout deviceCopy = column();
            deviceCopy.addView(text("UNIDADE PORTÁTIL FECHADA · KANTO DEX-001", 10, Color.rgb(255, 228, 230), true));
            deviceCopy.addView(text("POKÉDEX UNIVERSAL", 22, Color.WHITE, true), margins(-1, 3, -1, 3));
            deviceCopy.addView(text(view.normalDiscovered + "/" + view.pokemonTab.size() + " espécies no visor · " + view.shinyDiscovered + " shinies", 12, Color.rgb(254, 240, 138), true));
            closedShell.addView(deviceCopy, new LinearLayout.LayoutParams(0, -2, 1));

            Button openCta = button("ABRIR POKÉDEX ↗");
            openCta.setTextSize(11);
            openCta.setTextColor(Color.rgb(15, 23, 42));
            openCta.setPadding(dp(14), dp(10), dp(14), dp(10));
            openCta.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoIvoryButtonBg(false, dp(9), dp(1)));
            closedShell.addView(openCta, new LinearLayout.LayoutParams(-2, dp(44)));

            View.OnClickListener openAction = v -> {
                if (Build.VERSION.SDK_INT >= 30) v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
                else v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                if (!animationsEnabled()) {
                    pokedexDeviceOpen = true;
                    animatePokedexOpen = false;
                    showGamingMode();
                    return;
                }
                for (int i = 0; i < closedLeds.getChildCount(); i++) {
                    View led = closedLeds.getChildAt(i);
                    led.animate().scaleX(1.38f).scaleY(1.38f).setStartDelay(i * 60L).setDuration(90L)
                            .withEndAction(() -> led.animate().scaleX(1f).scaleY(1f).setDuration(100L).start()).start();
                }
                closedShell.setCameraDistance(8000f * density);
                closedShell.setPivotX(0f);
                closedShell.animate()
                        .rotationY(-18f)
                        .scaleX(1.03f)
                        .alpha(0f)
                        .setStartDelay(90L)
                        .setDuration(220L)
                        .withEndAction(() -> {
                            pokedexDeviceOpen = true;
                            animatePokedexOpen = true;
                            showGamingMode();
                        })
                        .start();
            };
            closedShell.setOnClickListener(openAction);
            openCta.setOnClickListener(openAction);
            page.addView(closedShell, margins(-1, 14, -1, 0));
            if (animatePokedexClose) {
                animatePokedexClose = false;
                if (animationsEnabled()) {
                    closedShell.setCameraDistance(8000f * density);
                    closedShell.setPivotX(0f);
                    closedShell.setRotationY(-14f);
                    closedShell.setAlpha(0f);
                    closedShell.animate()
                            .rotationY(0f)
                            .alpha(1f)
                            .setDuration(200L)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                }
            }
            return;
        }

        // 3. Open Classic Red Kanto Gen-1 Pokédex Split View
        final List<com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry> filteredList = new ArrayList<>();
        final com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry[] selectedHolder =
                new com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry[1];
        final com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedView[] currentViewHolder = {view};

        boolean splitHorizontal = getResources().getConfiguration().screenWidthDp >= 640;
        LinearLayout splitContainer = column();
        if (splitHorizontal) {
            splitContainer.setOrientation(LinearLayout.HORIZONTAL);
            splitContainer.setBaselineAligned(false);
        }

        // LEFT HALF: Kanto Red Casing + Optical Blue Lens + Chamfered Gray Bezel Specimen LCD + Lower Controls
        LinearLayout leftKantoHalf = column();
        leftKantoHalf.setPadding(dp(12), dp(12), dp(12), dp(12));
        leftKantoHalf.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoRedBody(dp(18), dp(2)));

        LinearLayout leftStepHead = row();
        leftStepHead.setGravity(Gravity.CENTER_VERTICAL);
        leftStepHead.setPadding(dp(2), 0, dp(2), dp(8));
        leftStepHead.addView(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoOpticalBlueLens(this, 34, density), margins(-2, 0, 10, 0));
        LinearLayout openLeds = com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoStatusLeds(this, 8, density);
        leftStepHead.addView(openLeds, margins(-2, 0, 8, 0));
        leftStepHead.addView(new View(this), new LinearLayout.LayoutParams(0, dp(1), 1));
        Button foldTopBtn = button("TAMPA ✕");
        foldTopBtn.setTextSize(10);
        foldTopBtn.setTextColor(Color.rgb(255, 232, 234));
        foldTopBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        foldTopBtn.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.pillBg(
                Color.rgb(120, 12, 18), Color.rgb(88, 6, 11), Color.rgb(65, 5, 9), dp(14), dp(1)));
        leftStepHead.addView(foldTopBtn);
        leftKantoHalf.addView(leftStepHead);

        // Chamfered Light-Gray Inner Screen Bezel
        LinearLayout grayBezel = column();
        grayBezel.setPadding(dp(10), dp(7), dp(10), dp(7));
        grayBezel.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoChamferedGrayBezel(dp(10), dp(2)));

        LinearLayout bezelTopDots = row();
        bezelTopDots.setGravity(Gravity.CENTER_HORIZONTAL);
        for (int i = 0; i < 2; i++) {
            View redDot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Color.rgb(220, 38, 38));
            redDot.setBackground(g);
            bezelTopDots.addView(redDot, margins(5, 0, i == 0 ? 12 : 0, 5, 5));
        }
        grayBezel.addView(bezelTopDots);

        LinearLayout specimenLcd = column();
        specimenLcd.setPadding(dp(11), dp(10), dp(11), dp(10));

        LinearLayout leftTop = row();
        leftTop.setGravity(Gravity.CENTER_VERTICAL);
        TextView dexBadge = text("#---", 13, Color.WHITE, true);
        dexBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        dexBadge.setPadding(dp(9), dp(3), dp(9), dp(3));
        leftTop.addView(dexBadge);
        leftTop.addView(new View(this), new LinearLayout.LayoutParams(0, dp(1), 1));
        TextView statusPill = text("", 10, Color.WHITE, true);
        statusPill.setPadding(dp(9), dp(3), dp(9), dp(3));
        leftTop.addView(statusPill);
        specimenLcd.addView(leftTop);

        FrameLayout specimenScreen = new FrameLayout(this);
        ImageView spriteView = new ImageView(this);
        spriteView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        specimenScreen.addView(spriteView, new FrameLayout.LayoutParams(dp(102), dp(102), Gravity.CENTER));
        LinearLayout retryBox = column();
        retryBox.setGravity(Gravity.CENTER);
        retryBox.setVisibility(View.GONE);
        TextView unavailableTxt = text("Imagem indisponível", 11, MUTED, true);
        unavailableTxt.setGravity(Gravity.CENTER);
        retryBox.addView(unavailableTxt, margins(-1, 0, -1, 6));
        Button retryBtn = gamingAction("TENTAR NOVAMENTE", false, null);
        retryBox.addView(retryBtn, new LinearLayout.LayoutParams(-2, dp(36)));
        specimenScreen.addView(retryBox, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        specimenLcd.addView(specimenScreen, margins(-1, 8, -1, 8, 122));

        TextView detailName = text("", 18, TEXT, true);
        TextView detailGenus = text("", 11, Color.rgb(147, 180, 172), true);
        LinearLayout traitsRow = row();
        traitsRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView detailAbilities = text("", 10, Color.rgb(167, 192, 185), false);
        TextView detailDesc = text("", 12, MUTED, false);
        specimenLcd.addView(detailName);
        specimenLcd.addView(detailGenus, margins(-1, 2, -1, 4));
        specimenLcd.addView(traitsRow, margins(-1, 2, -1, 4));
        specimenLcd.addView(detailAbilities, margins(-1, 0, -1, 4));
        specimenLcd.addView(detailDesc, margins(-1, 2, -1, 8));

        LinearLayout captureContainer = column();
        captureContainer.setPadding(dp(10), dp(8), dp(10), dp(8));
        specimenLcd.addView(captureContainer);

        grayBezel.addView(specimenLcd);

        LinearLayout bezelBottomBar = row();
        bezelBottomBar.setGravity(Gravity.CENTER_VERTICAL);
        bezelBottomBar.setPadding(dp(10), dp(6), dp(6), dp(2));
        View bezelRedLed = new View(this);
        GradientDrawable ledG = new GradientDrawable();
        ledG.setShape(GradientDrawable.OVAL);
        ledG.setColor(Color.rgb(220, 38, 38));
        ledG.setStroke(dp(1), Color.rgb(69, 10, 10));
        bezelRedLed.setBackground(ledG);
        bezelBottomBar.addView(bezelRedLed, margins(9, 0, 0, 0, 9));
        bezelBottomBar.addView(new View(this), new LinearLayout.LayoutParams(0, dp(1), 1));
        LinearLayout speakerSlits = column();
        for (int s = 0; s < 4; s++) {
            View slit = new View(this);
            slit.setBackgroundColor(Color.rgb(71, 85, 105));
            speakerSlits.addView(slit, margins(22, s > 0 ? 2 : 0, 0, 0, 2));
        }
        bezelBottomBar.addView(speakerSlits);
        grayBezel.addView(bezelBottomBar);
        leftKantoHalf.addView(grayBezel, margins(-1, 0, -1, 10));

        // Lower Left Physical Controls: Dark Round Close + R/B Region Pills + Olive Mini-LCD + D-Pad Nav
        LinearLayout lowerControls = row();
        lowerControls.setGravity(Gravity.CENTER_VERTICAL);

        Button closeRoundBtn = button("✕");
        closeRoundBtn.setTextSize(13);
        closeRoundBtn.setTextColor(Color.rgb(226, 232, 240));
        GradientDrawable roundBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(51, 65, 85), Color.rgb(15, 23, 42)}
        );
        roundBg.setShape(GradientDrawable.OVAL);
        roundBg.setStroke(dp(2), Color.rgb(9, 13, 22));
        closeRoundBtn.setBackground(roundBg);
        closeRoundBtn.setContentDescription("Fechar Pokédex");
        lowerControls.addView(closeRoundBtn, margins(36, 0, 10, 0, 36));

        LinearLayout miniCluster = column();
        LinearLayout rbRow = row();
        Button redRegionBtn = button("◀ REG");
        redRegionBtn.setTextSize(9);
        redRegionBtn.setTextColor(Color.WHITE);
        redRegionBtn.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.pillBg(
                Color.rgb(248, 113, 113), Color.rgb(220, 38, 38), Color.rgb(127, 29, 29), dp(14), dp(1)));
        rbRow.addView(redRegionBtn, weightedMargins(0, 0, 4, 0));

        Button blueRegionBtn = button("REG ▶");
        blueRegionBtn.setTextSize(9);
        blueRegionBtn.setTextColor(Color.WHITE);
        blueRegionBtn.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.pillBg(
                Color.rgb(56, 189, 248), Color.rgb(2, 132, 199), Color.rgb(7, 89, 133), dp(14), dp(1)));
        rbRow.addView(blueRegionBtn, weightedMargins(4, 0, 0, 0));
        miniCluster.addView(rbRow, new LinearLayout.LayoutParams(-1, dp(24)));

        LinearLayout oliveMiniLcd = row();
        oliveMiniLcd.setGravity(Gravity.CENTER_VERTICAL);
        oliveMiniLcd.setPadding(dp(8), dp(5), dp(8), dp(5));
        oliveMiniLcd.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoOliveMiniLcd(dp(6), dp(1)));
        TextView miniLcdRegion = text(com.brumclassics.mobile.extensions.KantoPokedexPresenter.miniLcdRegionLabel(pokedexScope), 10, Color.rgb(11, 30, 8), true);
        miniLcdRegion.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        oliveMiniLcd.addView(miniLcdRegion, new LinearLayout.LayoutParams(0, -2, 1));
        TextView miniLcdDex = text("#---", 10, Color.rgb(11, 30, 8), true);
        miniLcdDex.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        oliveMiniLcd.addView(miniLcdDex);
        miniCluster.addView(oliveMiniLcd, margins(-1, 5, -1, 0));
        lowerControls.addView(miniCluster, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout dpadPair = row();
        Button previousSpecies = button("◀");
        previousSpecies.setTextSize(12);
        previousSpecies.setTextColor(Color.WHITE);
        previousSpecies.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.pillBg(
                Color.rgb(51, 65, 85), Color.rgb(15, 23, 42), Color.rgb(9, 13, 22), dp(6), dp(1)));
        previousSpecies.setContentDescription("Espécie anterior");

        Button nextSpecies = button("▶");
        nextSpecies.setTextSize(12);
        nextSpecies.setTextColor(Color.WHITE);
        nextSpecies.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.pillBg(
                Color.rgb(51, 65, 85), Color.rgb(15, 23, 42), Color.rgb(9, 13, 22), dp(6), dp(1)));
        nextSpecies.setContentDescription("Próxima espécie");

        dpadPair.addView(previousSpecies, margins(38, 0, 4, 0, 38));
        dpadPair.addView(nextSpecies, margins(38, 0, 0, 0, 38));
        LinearLayout.LayoutParams dpadPairLp = new LinearLayout.LayoutParams(-2, -2);
        dpadPairLp.leftMargin = dp(10);
        lowerControls.addView(dpadPair, dpadPairLp);
        leftKantoHalf.addView(lowerControls);

        final int[] lastLcdSpecies = {-1};
        final boolean[] lastLcdShiny = {false};
        Runnable[] refreshLeftPanel = new Runnable[1];
        refreshLeftPanel[0] = () -> {
            com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry entry = selectedHolder[0];
            miniLcdDex.setText(entry == null ? "#---" : "#" + entry.formattedNumber);
            int curDex = entry == null ? -2 : entry.nationalDexNumber;
            boolean curShiny = entry != null && entry.discovered && entry.isShiny;
            if (lastLcdSpecies[0] != -1 && (lastLcdSpecies[0] != curDex || lastLcdShiny[0] != curShiny) && animationsEnabled()) {
                specimenLcd.animate().cancel();
                specimenLcd.setAlpha(0.35f);
                specimenLcd.animate().alpha(1f).setDuration(150L).setInterpolator(new DecelerateInterpolator()).start();
            }
            lastLcdSpecies[0] = curDex;
            lastLcdShiny[0] = curShiny;
            if (entry == null) {
                specimenLcd.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoSpecimenLcd(false, false, dp(8), dp(2)));
                dexBadge.setText("#---");
                dexBadge.setTextColor(Color.rgb(17, 33, 22));
                dexBadge.setBackground(background(Color.argb(30, 0, 0, 0), 10, Color.argb(55, 16, 32, 20), 1));
                statusPill.setVisibility(View.GONE);
                specimenScreen.setBackground(background(Color.argb(22, 12, 26, 15), 8, Color.argb(45, 0, 0, 0), 1));
                spriteView.setVisibility(View.GONE);
                retryBox.setVisibility(View.GONE);
                detailName.setText("Nenhuma espécie nesta aba");
                detailName.setTextColor(Color.rgb(16, 27, 19));
                detailGenus.setVisibility(View.GONE);
                traitsRow.setVisibility(View.GONE);
                detailAbilities.setVisibility(View.GONE);
                detailDesc.setText("Use as abas ou os filtros de região.");
                detailDesc.setTextColor(Color.rgb(22, 38, 26));
                captureContainer.setBackground(background(Color.argb(20, 0, 0, 0), 8, Color.argb(40, 0, 0, 0), 1));
                captureContainer.removeAllViews();
                captureContainer.addView(text("Nenhum registro selecionado.", 11, Color.rgb(22, 38, 26), false));
                return;
            }
            boolean shiny = entry.discovered && entry.isShiny;
            specimenLcd.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoSpecimenLcd(entry.discovered, shiny, dp(8), dp(2)));
            int primaryInk = entry.discovered ? Color.rgb(238, 245, 242) : Color.rgb(16, 27, 19);
            int secondaryInk = entry.discovered ? Color.rgb(165, 196, 188) : Color.rgb(22, 38, 26);

            dexBadge.setText("#" + entry.formattedNumber);
            dexBadge.setTextColor(entry.discovered ? (shiny ? shinyGold : mintGreen) : Color.rgb(17, 33, 22));
            dexBadge.setBackground(background(
                    entry.discovered ? Color.argb(28, 134, 239, 172) : Color.argb(30, 0, 0, 0),
                    10,
                    entry.discovered ? Color.argb(95, 134, 239, 172) : Color.argb(55, 16, 32, 20),
                    1));

            statusPill.setVisibility(View.VISIBLE);
            statusPill.setText(shiny ? "✦ SHINY" : (entry.discovered ? "CAPTURADO" : "NÃO DESCOBERTO"));
            statusPill.setTextColor(shiny ? Color.rgb(9, 13, 14) : (entry.discovered ? mintGreen : Color.rgb(18, 33, 22)));
            statusPill.setBackground(background(
                    shiny ? shinyGold : (entry.discovered ? Color.argb(38, 134, 239, 172) : Color.argb(34, 0, 0, 0)),
                    10,
                    shiny ? shinyGold : Color.argb(60, 0, 0, 0),
                    1));

            specimenScreen.setBackground(background(
                    entry.discovered ? Color.argb(85, 0, 0, 0) : Color.argb(22, 12, 26, 15),
                    8,
                    shiny ? shinyGold : Color.argb(55, 0, 0, 0),
                    1));

            int spriteMode = !entry.discovered
                    ? com.brumclassics.mobile.extensions.PokedexSpriteRenderer.MODE_SILHOUETTE
                    : (entry.isShiny
                        ? com.brumclassics.mobile.extensions.PokedexSpriteRenderer.MODE_SHINY
                        : com.brumclassics.mobile.extensions.PokedexSpriteRenderer.MODE_NORMAL);
            spriteView.setVisibility(View.VISIBLE);
            retryBox.setVisibility(View.GONE);
            unavailableTxt.setTextColor(secondaryInk);
            com.brumclassics.mobile.extensions.PokedexSpriteRenderer.LoadListener spriteListener = (loading, ok) -> {
                if (!loading && !ok) {
                    spriteView.setVisibility(View.INVISIBLE);
                    retryBox.setVisibility(View.VISIBLE);
                } else if (ok) {
                    spriteView.setVisibility(View.VISIBLE);
                    retryBox.setVisibility(View.GONE);
                }
            };
            com.brumclassics.mobile.extensions.PokedexSpriteRenderer.bind(spriteView, entry.nationalDexNumber, spriteMode, true, spriteListener, false);
            retryBtn.setOnClickListener(v -> {
                spriteView.setVisibility(View.VISIBLE);
                retryBox.setVisibility(View.GONE);
                com.brumclassics.mobile.extensions.PokedexSpriteRenderer.bind(spriteView, entry.nationalDexNumber, spriteMode, true, spriteListener, true);
            });

            detailName.setText("#" + entry.formattedNumber + " · " + (entry.discovered ? entry.name : "???"));
            detailName.setTextColor(primaryInk);

            String genusLine = com.brumclassics.mobile.extensions.KantoPokedexPresenter.formatGenusAndRegion(entry);
            if (!genusLine.isEmpty()) {
                detailGenus.setText(genusLine);
                detailGenus.setVisibility(View.VISIBLE);
            } else {
                detailGenus.setVisibility(View.GONE);
            }

            List<String> visibleTypes = com.brumclassics.mobile.extensions.KantoPokedexPresenter.visibleTypes(entry);
            String metricsText = com.brumclassics.mobile.extensions.KantoPokedexPresenter.formatTraitsSummary(entry);
            traitsRow.removeAllViews();
            if (entry.discovered && (!visibleTypes.isEmpty() || !metricsText.isEmpty())) {
                for (String tp : visibleTypes) {
                    TextView typeChip = text(tp.toUpperCase(Locale.ROOT), 9, Color.WHITE, true);
                    typeChip.setPadding(dp(7), dp(2), dp(7), dp(2));
                    typeChip.setBackground(background(Color.argb(38, 255, 255, 255), 10, Color.argb(65, 255, 255, 255), 1));
                    traitsRow.addView(typeChip, margins(-2, 0, 6, 0));
                }
                if (!metricsText.isEmpty()) {
                    TextView metricsTv = text(metricsText, 10, secondaryInk, true);
                    metricsTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                    traitsRow.addView(metricsTv);
                }
                traitsRow.setVisibility(View.VISIBLE);
            } else {
                traitsRow.setVisibility(View.GONE);
            }

            String abilitiesText = com.brumclassics.mobile.extensions.KantoPokedexPresenter.formatAbilitiesSummary(entry);
            if (!abilitiesText.isEmpty()) {
                detailAbilities.setText(abilitiesText);
                detailAbilities.setVisibility(View.VISIBLE);
            } else {
                detailAbilities.setVisibility(View.GONE);
            }

            detailDesc.setText(entry.discovered ? entry.description : "???");
            detailDesc.setTextColor(entry.discovered ? Color.rgb(215, 229, 224) : Color.rgb(22, 38, 26));

            captureContainer.removeAllViews();
            captureContainer.setBackground(background(
                    entry.discovered ? Color.argb(65, 0, 0, 0) : Color.argb(20, 0, 0, 0),
                    8,
                    entry.discovered ? Color.argb(40, 255, 255, 255) : Color.argb(40, 0, 0, 0),
                    1));
            if (entry.discovered && entry.capture != null) {
                com.brumclassics.mobile.extensions.PokedexUniversalEngine.CaptureRecord cap = entry.capture;
                captureContainer.addView(text("REGISTRO DA PRIMEIRA CAPTURA", 9, shiny ? shinyGold : mintGreen, true));
                captureContainer.addView(text("Jogo: " + cap.firstCapturedGame, 11, primaryInk, true), margins(-1, 4, -1, 0));
                captureContainer.addView(text("Data/Hora: " + formatPokedexTimestamp(cap.capturedAt), 10, secondaryInk, false), margins(-1, 2, -1, 0));
                captureContainer.addView(text("Localização: " + (cap.captureLocation == null || cap.captureLocation.isEmpty() ? "Localização desconhecida" : cap.captureLocation), 10, secondaryInk, false), margins(-1, 2, -1, 0));
                captureContainer.addView(text("Categoria: " + (entry.isShiny ? "Shiny (Independente)" : "Normal"), 10, entry.isShiny ? shinyGold : mintGreen, true), margins(-1, 2, -1, 0));
            } else {
                captureContainer.addView(text("Informações e características ocultas até a captura confirmada.", 10, secondaryInk, true));
            }
        };
        refreshLeftPanel[0].run();

        // RIGHT FLIP COVER: Recessed Dark Electronic Screen + Region Chips + Virtualized List + Ivory Tabs + Counters
        LinearLayout rightKantoHalf = column();
        rightKantoHalf.setPadding(dp(12), dp(12), dp(12), dp(12));
        rightKantoHalf.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoRedBody(dp(18), dp(2)));

        View topNotch = new View(this);
        topNotch.setBackgroundColor(Color.rgb(143, 12, 17));
        rightKantoHalf.addView(topNotch, margins(-1, 0, -1, 8, 8));

        LinearLayout rightDarkLcd = column();
        rightDarkLcd.setPadding(dp(9), dp(9), dp(9), dp(9));
        rightDarkLcd.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoDarkLcdPanel(dp(10), dp(2)));

        LinearLayout searchRow = row();
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText searchInput = pairingField("Buscar por #025 ou espécie capturada…", pokedexSearchQuery);
        searchRow.addView(searchInput, new LinearLayout.LayoutParams(0, dp(40), 1));
        Button applySearch = gamingAction("Filtrar", false, null);
        searchRow.addView(applySearch, margins(-2, 4, 0, 0, 40));
        Button clearSearch = gamingAction("Limpar", false, null);
        clearSearch.setVisibility(pokedexSearchQuery.isEmpty() ? View.GONE : View.VISIBLE);
        searchRow.addView(clearSearch, margins(-2, 4, 0, 0, 40));
        rightDarkLcd.addView(searchRow, margins(-1, 0, -1, 7));

        LinearLayout emptyBox = column();
        emptyBox.setPadding(dp(14), dp(14), dp(14), dp(14));
        emptyBox.setBackground(background(Color.rgb(15, 26, 30), 8, Color.rgb(31, 49, 56), 1));
        TextView emptyBoxTitle = text("", 13, Color.WHITE, true);
        TextView emptyBoxDesc = text("", 11, Color.rgb(148, 163, 184), false);
        emptyBox.addView(emptyBoxTitle);
        emptyBox.addView(emptyBoxDesc, margins(-1, 5, -1, 0));

        android.widget.ListView listView = new android.widget.ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(dp(5));
        listView.setNestedScrollingEnabled(true);
        android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return filteredList.size(); }
            @Override public com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry getItem(int pos) { return filteredList.get(pos); }
            @Override public long getItemId(int pos) { return filteredList.get(pos).nationalDexNumber; }
            @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                LinearLayout itemRow;
                FrameLayout iconBox;
                ImageView miniSprite;
                TextView numTv, nameTv, subTv, tagTv;
                if (convertView instanceof LinearLayout && convertView.getTag() instanceof View[]) {
                    itemRow = (LinearLayout) convertView;
                    View[] refs = (View[]) convertView.getTag();
                    iconBox = (FrameLayout) refs[0];
                    miniSprite = (ImageView) refs[1];
                    numTv = (TextView) refs[2];
                    nameTv = (TextView) refs[3];
                    subTv = (TextView) refs[4];
                    tagTv = (TextView) refs[5];
                } else {
                    itemRow = row();
                    itemRow.setGravity(Gravity.CENTER_VERTICAL);
                    itemRow.setPadding(dp(8), dp(6), dp(8), dp(6));

                    iconBox = new FrameLayout(MainActivity.this);
                    miniSprite = new ImageView(MainActivity.this);
                    miniSprite.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    iconBox.addView(miniSprite, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
                    itemRow.addView(iconBox, margins(36, 0, 9, 0, 36));

                    numTv = text("", 11, MUTED, true);
                    numTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                    itemRow.addView(numTv, margins(46, 0, 6, 0));

                    LinearLayout nameCol = column();
                    nameTv = text("", 12, Color.WHITE, true);
                    subTv = text("", 9, MUTED, false);
                    nameCol.addView(nameTv);
                    nameCol.addView(subTv);
                    itemRow.addView(nameCol, new LinearLayout.LayoutParams(0, -2, 1));

                    tagTv = text("", 10, mintGreen, true);
                    tagTv.setPadding(dp(6), dp(2), dp(6), dp(2));
                    itemRow.addView(tagTv);
                    itemRow.setTag(new View[]{iconBox, miniSprite, numTv, nameTv, subTv, tagTv});
                }

                com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry entry = getItem(position);
                boolean isSel = selectedHolder[0] != null && selectedHolder[0].nationalDexNumber == entry.nationalDexNumber;
                int rowAccent = (entry.discovered && entry.isShiny) ? shinyGold : mintGreen;
                itemRow.setBackground(background(
                        isSel ? Color.argb(46, 56, 189, 248) : Color.rgb(15, 26, 30),
                        7,
                        isSel ? Color.rgb(56, 189, 248) : Color.rgb(31, 49, 56),
                        1));
                iconBox.setBackground(background(
                        entry.discovered ? Color.rgb(19, 34, 38) : Color.rgb(143, 170, 145),
                        6,
                        Color.rgb(43, 56, 53),
                        1));

                int mode = !entry.discovered
                        ? com.brumclassics.mobile.extensions.PokedexSpriteRenderer.MODE_SILHOUETTE
                        : (entry.isShiny
                            ? com.brumclassics.mobile.extensions.PokedexSpriteRenderer.MODE_SHINY
                            : com.brumclassics.mobile.extensions.PokedexSpriteRenderer.MODE_NORMAL);
                com.brumclassics.mobile.extensions.PokedexSpriteRenderer.bind(miniSprite, entry.nationalDexNumber, mode);

                numTv.setText("#" + entry.formattedNumber);
                numTv.setTextColor(entry.discovered ? rowAccent : Color.rgb(158, 174, 184));
                nameTv.setText(entry.discovered ? entry.name : "???");
                nameTv.setTextColor(entry.discovered ? Color.WHITE : Color.rgb(166, 180, 190));
                subTv.setText(entry.discovered && entry.capture != null
                        ? (entry.capture.firstCapturedGame + " · " + entry.capture.captureLocation)
                        : "Silhueta · Não capturado");
                subTv.setTextColor(Color.rgb(142, 160, 172));
                if (entry.discovered) {
                    tagTv.setVisibility(View.VISIBLE);
                    tagTv.setText(entry.isShiny ? "✦" : "●");
                    tagTv.setTextColor(rowAccent);
                    tagTv.setBackgroundColor(Color.TRANSPARENT);
                } else {
                    tagTv.setVisibility(View.GONE);
                }
                return itemRow;
            }
        };
        listView.setAdapter(adapter);
        int listHeightPx = dp(splitHorizontal ? 310 : 250);
        rightDarkLcd.addView(emptyBox, new LinearLayout.LayoutParams(-1, listHeightPx));
        rightDarkLcd.addView(listView, new LinearLayout.LayoutParams(-1, listHeightPx));
        rightKantoHalf.addView(rightDarkLcd, margins(-1, 0, -1, 10));

        // Ivory-White Tactile Pokémon / Shinies Buttons + Twin Dark Vents & Amber Indicator
        LinearLayout ivoryBar = row();
        ivoryBar.setGravity(Gravity.CENTER_VERTICAL);
        Button pokemonTabBtn = button("POKÉMON");
        pokemonTabBtn.setTextSize(11);
        ivoryBar.addView(pokemonTabBtn, weightedMargins(0, 0, 5, 0));

        Button shiniesTabBtn = button("✦ SHINIES");
        shiniesTabBtn.setTextSize(11);
        ivoryBar.addView(shiniesTabBtn, weightedMargins(5, 0, 8, 0));
        for (int idx = 0; idx < ivoryBar.getChildCount(); idx++) {
            ivoryBar.getChildAt(idx).getLayoutParams().height = dp(38);
        }

        LinearLayout footerNormalCounter = com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoCounterBox(
                this, "NORMAIS", view.normalDiscovered + "/" + view.pokemonTab.size(), mintGreen, density);
        LinearLayout footerShinyCounter = com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoCounterBox(
                this, "✦ SHINIES", String.valueOf(view.shinyDiscovered), shinyGold, density);

        Runnable refreshPokedexContent = () -> {
            com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedView scopedView = pokedexStore.projectView(pokedexScope);
            currentViewHolder[0] = scopedView;
            miniLcdRegion.setText(com.brumclassics.mobile.extensions.KantoPokedexPresenter.miniLcdRegionLabel(pokedexScope));
            String normalCountText = scopedView.normalDiscovered + "/" + scopedView.pokemonTab.size();
            String shinyCountText = String.valueOf(scopedView.shinyDiscovered);
            com.brumclassics.mobile.extensions.KantoPokedexUiHelper.updateCounterValue(headerNormalCounter, normalCountText);
            com.brumclassics.mobile.extensions.KantoPokedexUiHelper.updateCounterValue(headerShinyCounter, shinyCountText);
            com.brumclassics.mobile.extensions.KantoPokedexUiHelper.updateCounterValue(footerNormalCounter, normalCountText);
            com.brumclassics.mobile.extensions.KantoPokedexUiHelper.updateCounterValue(footerShinyCounter, shinyCountText);

            boolean onPokemonTab = !"shinies".equals(pokedexActiveTab);
            pokemonTabBtn.setTextColor(onPokemonTab ? Color.rgb(28, 18, 0) : Color.rgb(15, 23, 42));
            pokemonTabBtn.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoIvoryButtonBg(onPokemonTab, dp(7), dp(1)));
            shiniesTabBtn.setTextColor(!onPokemonTab ? Color.rgb(28, 18, 0) : Color.rgb(15, 23, 42));
            shiniesTabBtn.setBackground(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoIvoryButtonBg(!onPokemonTab, dp(7), dp(1)));

            List<com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry> rawList =
                    onPokemonTab ? scopedView.pokemonTab : scopedView.shiniesTab;
            filteredList.clear();
            String q = pokedexSearchQuery == null ? "" : pokedexSearchQuery.trim().toLowerCase(Locale.ROOT);
            String numQ = q.replace("#", "");
            clearSearch.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
            for (com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry item : rawList) {
                if (q.isEmpty()) {
                    filteredList.add(item);
                    continue;
                }
                if (item.formattedNumber.toLowerCase(Locale.ROOT).contains(numQ)
                        || String.valueOf(item.nationalDexNumber).equals(numQ)) {
                    filteredList.add(item);
                    continue;
                }
                if (item.discovered) {
                    String haystack = (item.name + " " + (item.capture != null ? item.capture.firstCapturedGame + " " + item.capture.captureLocation : "")).toLowerCase(Locale.ROOT);
                    if (haystack.contains(q)) filteredList.add(item);
                }
            }

            selectedHolder[0] = null;
            for (com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry item : filteredList) {
                if (item.nationalDexNumber == pokedexSelectedDex) { selectedHolder[0] = item; break; }
            }
            if (selectedHolder[0] == null && !filteredList.isEmpty()) {
                selectedHolder[0] = filteredList.get(0);
                pokedexSelectedDex = selectedHolder[0].nationalDexNumber;
            }

            previousSpecies.setEnabled(filteredList.size() > 1);
            nextSpecies.setEnabled(filteredList.size() > 1);
            if (filteredList.isEmpty()) {
                emptyBoxTitle.setText(!onPokemonTab ? "Nenhum Pokémon shiny registrado ainda" : "Nenhuma espécie corresponde ao filtro");
                emptyBoxDesc.setText(!onPokemonTab
                        ? "A aba Shinies exibe exclusivamente Pokémon shiny capturados sem sobrescrever a Pokédex normal."
                        : "Digite o número oficial da Pokédex Nacional (ex.: 001, 025) ou o nome de um Pokémon já capturado.");
                emptyBox.setVisibility(View.VISIBLE);
                listView.setVisibility(View.GONE);
            } else {
                emptyBox.setVisibility(View.GONE);
                listView.setVisibility(View.VISIBLE);
            }
            adapter.notifyDataSetChanged();
            refreshLeftPanel[0].run();
        };

        listView.setOnItemClickListener((parent, view1, pos, id) -> {
            if (pos < 0 || pos >= filteredList.size()) return;
            com.brumclassics.mobile.extensions.PokedexUniversalEngine.ProjectedEntry chosen = filteredList.get(pos);
            selectedHolder[0] = chosen;
            pokedexSelectedDex = chosen.nationalDexNumber;
            adapter.notifyDataSetChanged();
            refreshLeftPanel[0].run();
        });
        java.util.function.IntConsumer stepNav = (delta) -> {
            if (filteredList.isEmpty()) return;
            int idx = 0;
            for (int i = 0; i < filteredList.size(); i++) {
                if (filteredList.get(i).nationalDexNumber == pokedexSelectedDex) { idx = i; break; }
            }
            int nextPos = (idx + delta + filteredList.size()) % filteredList.size();
            selectedHolder[0] = filteredList.get(nextPos);
            pokedexSelectedDex = selectedHolder[0].nationalDexNumber;
            adapter.notifyDataSetChanged();
            listView.smoothScrollToPosition(nextPos);
            refreshLeftPanel[0].run();
        };
        previousSpecies.setOnClickListener(ignored -> stepNav.accept(-1));
        nextSpecies.setOnClickListener(ignored -> stepNav.accept(1));

        redRegionBtn.setOnClickListener(v -> {
            pokedexScope = com.brumclassics.mobile.extensions.KantoPokedexPresenter.nextScope(pokedexScope, -1);
            refreshPokedexContent.run();
        });
        blueRegionBtn.setOnClickListener(v -> {
            pokedexScope = com.brumclassics.mobile.extensions.KantoPokedexPresenter.nextScope(pokedexScope, 1);
            refreshPokedexContent.run();
        });
        pokemonTabBtn.setOnClickListener(v -> {
            if (!"pokemon".equals(pokedexActiveTab)) {
                pokedexActiveTab = "pokemon";
                refreshPokedexContent.run();
            }
        });
        shiniesTabBtn.setOnClickListener(v -> {
            if (!"shinies".equals(pokedexActiveTab)) {
                pokedexActiveTab = "shinies";
                refreshPokedexContent.run();
            }
        });
        applySearch.setOnClickListener(v -> {
            pokedexSearchQuery = searchInput.getText().toString();
            refreshPokedexContent.run();
        });
        clearSearch.setOnClickListener(v -> {
            pokedexSearchQuery = "";
            searchInput.setText("");
            refreshPokedexContent.run();
        });
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                pokedexSearchQuery = s == null ? "" : s.toString();
                if (activePokedexSearchRunnable != null) handler.removeCallbacks(activePokedexSearchRunnable);
                activePokedexSearchRunnable = refreshPokedexContent;
                handler.postDelayed(activePokedexSearchRunnable, 130L);
            }
        });
        refreshPokedexContent.run();

        View amberLed = new View(this);
        GradientDrawable amberG = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(255, 245, 166), shinyGold, Color.rgb(173, 107, 5)}
        );
        amberG.setShape(GradientDrawable.OVAL);
        amberG.setStroke(dp(1), Color.rgb(107, 61, 5));
        amberLed.setBackground(amberG);
        ivoryBar.addView(amberLed, margins(14, 0, 0, 0, 14));
        rightKantoHalf.addView(ivoryBar, margins(-1, 0, -1, 10));

        // Twin Recessed Bottom Electronic Counter Windows
        LinearLayout rightCounters = row();
        rightCounters.addView(footerNormalCounter, weightedMargins(0, 0, 5, 0));
        rightCounters.addView(footerShinyCounter, weightedMargins(5, 0, 0, 0));
        rightKantoHalf.addView(rightCounters);

        if (splitHorizontal) {
            splitContainer.addView(leftKantoHalf, new LinearLayout.LayoutParams(0, -2, 0.48f));
            splitContainer.addView(com.brumclassics.mobile.extensions.KantoPokedexUiHelper.kantoHingeSpine(this, density), new LinearLayout.LayoutParams(dp(14), -1));
            splitContainer.addView(rightKantoHalf, new LinearLayout.LayoutParams(0, -2, 0.52f));
        } else {
            splitContainer.addView(leftKantoHalf, margins(-1, 0, -1, 10));
            splitContainer.addView(rightKantoHalf, new LinearLayout.LayoutParams(-1, -2));
        }
        page.addView(splitContainer, margins(-1, 14, -1, 0));

        final boolean[] closingPokedex = {false};
        Runnable closePokedexAction = () -> {
            if (closingPokedex[0]) return;
            closingPokedex[0] = true;
            if (!animationsEnabled()) {
                pokedexDeviceOpen = false;
                animatePokedexClose = false;
                showGamingMode();
                return;
            }
            for (int i = 0; i < openLeds.getChildCount(); i++) {
                View led = openLeds.getChildAt(i);
                led.animate().scaleX(1.25f).scaleY(1.25f).setStartDelay(i * 40L).setDuration(70L)
                        .withEndAction(() -> led.animate().scaleX(1f).scaleY(1f).setDuration(70L).start()).start();
            }
            rightKantoHalf.setCameraDistance(8000f * density);
            if (splitHorizontal) {
                rightKantoHalf.setPivotX(0f);
                rightKantoHalf.animate()
                        .rotationY(-78f)
                        .alpha(0f)
                        .setDuration(240L)
                        .setInterpolator(new android.view.animation.AccelerateInterpolator())
                        .withEndAction(() -> {
                            pokedexDeviceOpen = false;
                            animatePokedexClose = true;
                            showGamingMode();
                        })
                        .start();
            } else {
                rightKantoHalf.setPivotY(0f);
                rightKantoHalf.animate()
                        .rotationX(-24f)
                        .alpha(0f)
                        .setDuration(240L)
                        .setInterpolator(new android.view.animation.AccelerateInterpolator())
                        .withEndAction(() -> {
                            pokedexDeviceOpen = false;
                            animatePokedexClose = true;
                            showGamingMode();
                        })
                        .start();
            }
        };
        closePokedexHolder[0] = closePokedexAction;
        foldTopBtn.setOnClickListener(v -> closePokedexAction.run());
        closeRoundBtn.setOnClickListener(v -> closePokedexAction.run());

        if (animatePokedexOpen) {
            animatePokedexOpen = false;
            if (animationsEnabled()) {
                for (int i = 0; i < openLeds.getChildCount(); i++) {
                    View led = openLeds.getChildAt(i);
                    led.animate().scaleX(1.38f).scaleY(1.38f).setStartDelay(i * 65L).setDuration(95L)
                            .withEndAction(() -> led.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()).start();
                }
                rightKantoHalf.setCameraDistance(8000f * density);
                if (splitHorizontal) {
                    rightKantoHalf.setPivotX(0f);
                    rightKantoHalf.setRotationY(-78f);
                } else {
                    rightKantoHalf.setPivotY(0f);
                    rightKantoHalf.setRotationX(-24f);
                }
                rightKantoHalf.setAlpha(0f);
                rightKantoHalf.animate()
                        .rotationY(0f)
                        .rotationX(0f)
                        .alpha(1f)
                        .setDuration(320L)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator())
                        .start();
            }
        }
    }

    private void showMyBrumControl(String returnScreen) {
        if (returnScreen != null && !returnScreen.isEmpty() && !"mybrumcontrol".equals(returnScreen)) {
            myBrumReturnScreen = returnScreen;
        }
        gamingOrientationLocked = false;
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        ScrollView scroll = scroll();
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(backHeader("MYbrumCONTROL", () -> navigate(myBrumReturnScreen)));
        renderMyBrumControlSection(page);
        page.addView(space(28));
        setScreen("mybrumcontrol", scroll);
    }

    private void renderMyBrumControlSection(LinearLayout page) {
        MurbTokenStore.Target savedTarget = murbTokenStore.load(MurbTokenStore.NAMESPACE_MYBRUM);
        String savedHost = savedTarget.host;
        int savedPort = savedTarget.port;
        String savedToken = savedTarget.token;
        String savedSys = savedTarget.system.isEmpty() ? "gamepad" : savedTarget.system;
        String savedPcName = savedTarget.pcName;
        boolean hasSavedTarget = savedTarget.isComplete();

        LinearLayout headerCard = column();
        headerCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        headerCard.setBackground(background(SURFACE, 12, LINE, 1));

        LinearLayout badgesRow = row();
        badgesRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = text("REDE LOCAL ONLY", 9, BG, true);
        badge.setBackground(background(ACCENT, 10, Color.TRANSPARENT, 0));
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        badgesRow.addView(badge, margins(-2, 0, 8, 0));
        badgesRow.addView(text("MYbrumCONTROL · CONTROLE VIRTUAL PARA OUTRO PC", 9, MUTED, true));
        headerCard.addView(badgesRow);
        headerCard.addView(text("Usar celular como controle em outro PC", 19, TEXT, true), margins(-1, 6, -1, 4));
        headerCard.addView(text(
                "Conecta apenas como controle virtual na mesma rede Wi-Fi/LAN. Nunca sincroniza saves, biblioteca, credenciais ou o PC principal já pareado.",
                11, Color.rgb(176, 184, 194), false));
        TextView statusView = text(myBrumControlStatus, 11, ACCENT, true);
        statusView.setVisibility(myBrumControlStatus.isEmpty() ? View.GONE : View.VISIBLE);
        headerCard.addView(statusView, margins(-1, 8, -1, 0));
        TextView errorView = text(myBrumControlError, 11, Color.rgb(255, 138, 128), true);
        errorView.setVisibility(myBrumControlError.isEmpty() ? View.GONE : View.VISIBLE);
        headerCard.addView(errorView, margins(-1, 6, -1, 0));
        page.addView(headerCard, margins(-1, 8, -1, 10));

        if (hasSavedTarget) {
            LinearLayout activeCard = column();
            activeCard.setPadding(dp(16), dp(14), dp(16), dp(14));
            activeCard.setBackground(background(RAISED, 12, ACCENT, 1));
            String pcLabel = savedPcName.isEmpty() ? savedHost : (savedPcName + " (" + savedHost + ")");
            activeCard.addView(text("DESTINO LAN PRONTO (ISOLADO)", 10, ACCENT, true));
            activeCard.addView(text(pcLabel, 15, TEXT, true), margins(-1, 4, -1, 2));
            activeCard.addView(text("Porta " + savedPort + " · Perfil " + MurbRemoteProtocol.normalizeSystem(savedSys).toUpperCase(Locale.ROOT),
                    11, MUTED, false), margins(-1, 0, -1, 10));

            MurbRemoteProtocol.PairingPayload savedPayload = new MurbRemoteProtocol.PairingPayload(
                    savedHost, savedPort, savedToken, savedSys, "", savedPcName);
            LinearLayout btnRow = row();
            Button openPad = gamingAction("Abrir Joystick Virtual", true, v -> openMyBrumGamepad(savedPayload));
            Button reconnectPad = gamingAction("Reconectar", false, v -> openMyBrumGamepad(savedPayload));
            btnRow.addView(openPad, weightedMargins(0, 0, 5, 0));
            btnRow.addView(reconnectPad, weightedMargins(5, 0, 0, 0));
            activeCard.addView(btnRow, new LinearLayout.LayoutParams(-1, dp(44)));
            Button disconnectBtn = gamingAction("Encerrar conexão", false, v -> {
                murbTokenStore.clear(MurbTokenStore.NAMESPACE_MYBRUM);
                myBrumControlError = "";
                myBrumControlStatus = "Sessão MYbrumCONTROL encerrada com segurança. PC principal intacto.";
                if ("gaming".equals(currentScreen)) showGamingMode();
                else showMyBrumControl(myBrumReturnScreen);
            });
            activeCard.addView(disconnectBtn, margins(-1, 8, -1, 0, 42));
            page.addView(activeCard, margins(-1, 0, -1, 10));
        }

        LinearLayout pairCard = column();
        pairCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        pairCard.setBackground(background(SURFACE, 12, LINE, 1));
        pairCard.addView(text("PAREAR COM OUTRO PC NA REDE LOCAL", 12, TEXT, true));
        pairCard.addView(text(
                "Escaneie o QR Code exibido em Configurações -> Controles -> MYbrumCONTROL no PC de destino, ou digite o código MBC-... / link murb://...",
                11, MUTED, false), margins(-1, 4, -1, 10));

        Button qrBtn = gamingAction("Ler QR Code com a Câmera", true, v -> triggerMyBrumQrScan());
        pairCard.addView(qrBtn, margins(-1, 0, -1, 10, 44));

        EditText codeInput = pairingField("MBC-XXXX-... ou murb://...", "");
        codeInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        pairCard.addView(codeInput, margins(-1, 0, -1, 8, 46));

        Button connectCodeBtn = gamingAction("Conectar pelo Código ou Link murb://", false, v -> {
            String raw = codeInput.getText().toString().trim();
            MurbRemoteProtocol.PairingPayload parsed = MurbRemoteProtocol.parseUserInput(raw);
            if (parsed == null) {
                myBrumControlError = "Código MBC-... ou link murb://... inválido para rede local.";
                myBrumControlStatus = "";
                statusView.setVisibility(View.GONE);
                errorView.setText(myBrumControlError);
                errorView.setVisibility(View.VISIBLE);
                return;
            }
            connectMyBrumControl(parsed);
        });
        pairCard.addView(connectCodeBtn, margins(-1, 0, -1, 10, 44));

        LinearLayout manualBox = column();
        manualBox.setVisibility(myBrumManualExpanded ? View.VISIBLE : View.GONE);
        Button manualToggleBtn = gamingAction(
                myBrumManualExpanded ? "Ocultar IP / Porta / Token" : "IP / Porta / Token (manual)",
                false, null);
        manualToggleBtn.setOnClickListener(v -> {
            if (pairCard.isAttachedToWindow() && animationsEnabled()) {
                TransitionManager.beginDelayedTransition(pairCard, new AutoTransition().setDuration(180L));
            }
            myBrumManualExpanded = manualBox.getVisibility() != View.VISIBLE;
            manualBox.setVisibility(myBrumManualExpanded ? View.VISIBLE : View.GONE);
            manualToggleBtn.setText(myBrumManualExpanded ? "Ocultar IP / Porta / Token" : "IP / Porta / Token (manual)");
        });
        pairCard.addView(manualToggleBtn, margins(-1, 0, -1, 10, 42));

        EditText hostField = pairingField("IP local do PC (ex.: 192.168.1.40)", savedHost);
        EditText portField = pairingField("Porta LAN", String.valueOf(savedPort > 0 ? savedPort : 8089));
        portField.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText tokenField = pairingField("Token MURB (6+ caracteres)", savedToken);
        tokenField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);

        final String[] systemKeys = {"gamepad", "ds", "3ds", "wiiu", "psp", "ps2", "gamecube", "snes", "n64", "gba"};
        final String[] systemLabels = {
                "Gamepad Padrão (PC / Multi)", "Nintendo DS (Dual Screen)", "Nintendo 3DS (Dual Screen)",
                "Nintendo Wii U (Gamepad)", "PlayStation Portable (PSP)", "PlayStation 2 (PS2)",
                "Nintendo GameCube", "Super Nintendo (SNES)", "Nintendo 64 (N64)", "Game Boy Advance (GBA)"
        };
        Spinner sysSpinner = new Spinner(this);
        sysSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, systemLabels));
        String normalizedSavedSys = MurbRemoteProtocol.normalizeSystem(savedSys);
        for (int i = 0; i < systemKeys.length; i++) {
            if (systemKeys[i].equals(normalizedSavedSys)) {
                sysSpinner.setSelection(i);
                break;
            }
        }

        manualBox.addView(hostField, margins(-1, 0, -1, 8, 44));
        manualBox.addView(portField, margins(-1, 0, -1, 8, 44));
        manualBox.addView(tokenField, margins(-1, 0, -1, 8, 44));
        manualBox.addView(sysSpinner, margins(-1, 0, -1, 10, 44));

        Button manualBtn = gamingAction("Conectar Manualmente (Somente Controle)", false, v -> {
            String host = hostField.getText().toString().trim();
            int port;
            try { port = Integer.parseInt(portField.getText().toString().trim()); }
            catch (Exception ignored) {
                myBrumControlError = "Porta inválida (use 1 a 65535).";
                myBrumControlStatus = "";
                statusView.setVisibility(View.GONE);
                errorView.setText(myBrumControlError);
                errorView.setVisibility(View.VISIBLE);
                return;
            }
            String token = tokenField.getText().toString().trim().toUpperCase(Locale.ROOT);
            String sys = systemKeys[Math.max(0, sysSpinner.getSelectedItemPosition())];
            if (!MurbRemoteProtocol.isValidHost(host, false) || port < 1 || port > 65535 || !MurbRemoteProtocol.isValidToken(token)) {
                myBrumControlError = "Informe um IP/host da rede local e um token válido (sem loopback 127.0.0.1).";
                myBrumControlStatus = "";
                statusView.setVisibility(View.GONE);
                errorView.setText(myBrumControlError);
                errorView.setVisibility(View.VISIBLE);
                return;
            }
            connectMyBrumControl(new MurbRemoteProtocol.PairingPayload(host, port, token, sys, "", ""));
        });
        manualBox.addView(manualBtn, new LinearLayout.LayoutParams(-1, dp(44)));
        pairCard.addView(manualBox);
        page.addView(pairCard);
    }

    private void triggerMyBrumQrScan() {
        launchQrScanner(REQUEST_MYBRUM_QR_SCAN, "mybrum");
    }

    private void connectMyBrumControl(MurbRemoteProtocol.PairingPayload target) {
        if (target == null) return;
        murbTokenStore.save(MurbTokenStore.NAMESPACE_MYBRUM, target.host, target.port, target.token,
                target.system, target.pcName == null ? "" : target.pcName);
        myBrumControlError = "";
        myBrumControlStatus = "Conectando ao controle virtual em " + target.host + ":" + target.port + "…";
        openMyBrumGamepad(target);
    }

    private void openMyBrumGamepad(MurbRemoteProtocol.PairingPayload target) {
        if (target == null) return;
        Intent remoteIntent = MurbRemoteGamepadActivity.intent(
                this, target.host, target.port, target.token, target.system, "", 1, "");
        if (target.pcName != null && !target.pcName.isEmpty()) {
            remoteIntent.putExtra("pcName", target.pcName);
        }
        startActivity(remoteIntent);
        UiMotion.applyStartTransition(this);
    }

    private String formatPokedexTimestamp(String iso) {
        if (iso == null || iso.isEmpty()) return "Data desconhecida";
        String clean = iso.replace('T', ' ').replace("Z", " UTC");
        int dot = clean.indexOf('.');
        return dot > 0 ? clean.substring(0, dot) + " UTC" : clean;
    }

    private boolean isDriveDownloading(ClassicDriveCloudRules.CloudGameEntry item) {
        return item != null && (activeDriveDownloadIds.contains(item.id) || "downloading".equals(item.downloadStatus));
    }

    private ClassicDriveCloudRules.CloudGameEntry findMatchingCloudEntry(Game game) {
        if (game == null || driveCloudService == null) return null;
        for (ClassicDriveCloudRules.CloudGameEntry entry : driveCloudService.getCheckpoint().sortedItems()) {
            if (ClassicDriveCloudRules.isAvailabilityPlayableLocally(entry.downloadedLocalPath)) continue;
            LocalClassic existingLocal = classicsRepository.find("drive:" + entry.id);
            if (existingLocal != null && classicsRepository.isAccessible(existingLocal)) continue;
            if (ClassicsRules.sameClassicGame(entry.title, entry.systemHint, game.title, game.platform)) {
                return entry;
            }
        }
        return null;
    }

    private View createDriveDownloadBadge(ClassicDriveCloudRules.CloudGameEntry item, boolean compact) {
        boolean busy = isDriveDownloading(item);
        FrameLayout badge = new FrameLayout(this);
        int size = dp(compact ? 36 : 42);
        badge.setLayoutParams(new FrameLayout.LayoutParams(size, size, Gravity.BOTTOM | Gravity.END));
        int accentCyan = Color.rgb(56, 189, 248);
        int accentAmber = Color.rgb(251, 146, 60);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.argb(228, 12, 16, 22));
        circle.setStroke(dp(1), busy ? accentAmber : accentCyan);
        badge.setBackground(circle);

        ImageView icon = new ImageView(this);
        icon.setImageResource(busy ? android.R.drawable.ic_menu_close_clear_cancel : android.R.drawable.stat_sys_download);
        icon.setColorFilter(busy ? accentAmber : accentCyan);
        int pad = dp(8);
        icon.setPadding(pad, pad, pad, pad);
        badge.addView(icon, new FrameLayout.LayoutParams(-1, -1));
        badge.setContentDescription(busy ? "Cancelar download de " + item.title : "Baixar " + item.title + " do Google Drive");
        badge.setOnClickListener(v -> {
            if (busy) {
                driveCloudService.cancelDownload(item.id);
                activeDriveDownloadIds.remove(item.id);
                driveDownloadPercentById.remove(item.id);
                Toast.makeText(this, "Download cancelado: " + item.title, Toast.LENGTH_SHORT).show();
                if ("gaming".equals(currentScreen)) showGamingMode();
            } else {
                triggerGamingDriveDownload(item, null, () -> {
                    if ("gaming".equals(currentScreen)) showGamingMode();
                }, () -> {
                    if ("gaming".equals(currentScreen)) showGamingMode();
                });
                if ("gaming".equals(currentScreen)) showGamingMode();
            }
        });
        return badge;
    }

    private void triggerGamingDriveDownload(ClassicDriveCloudRules.CloudGameEntry item,
                                            TextView liveLabel,
                                            Runnable onCompletedUi,
                                            Runnable onErrorUi) {
        if (item == null) return;
        activeDriveDownloadIds.add(item.id);
        tuchoAssistant.react(TuchoState.Event.DOWNLOADING);
        driveDownloadPercentById.put(item.id, 0);
        if (liveLabel != null) {
            liveLabel.setText("BAIXANDO DO GOOGLE DRIVE…");
            liveLabel.setTextColor(Color.rgb(251, 146, 60));
        } else {
            Toast.makeText(this, "Baixando " + item.title + "…", Toast.LENGTH_SHORT).show();
        }
        driveDownloadExecutor.execute(() -> {
            try {
                driveCloudService.downloadGameSync(item.id, (id, recv, total, st) -> {
                    int pct = total > 0 ? (int) Math.min(100L, (recv * 100L) / total) : -1;
                    handler.post(() -> {
                        if (pct >= 0) driveDownloadPercentById.put(id, pct);
                        if (liveLabel != null) {
                            liveLabel.setText(pct >= 0
                                    ? "BAIXANDO " + item.title.toUpperCase(Locale.ROOT) + " (" + pct + "%)"
                                    : "BAIXANDO " + Formatter.formatFileSize(this, recv) + "…");
                        }
                    });
                });
                List<LocalClassic> nextVerified = classicsRepository.accessibleForGaming();
                handler.post(() -> {
                    verifiedGamingClassics = nextVerified;
                    activeDriveDownloadIds.remove(item.id);
                    driveDownloadPercentById.remove(item.id);
                    tuchoAssistant.react(TuchoState.Event.DOWNLOAD_COMPLETE);
                    Toast.makeText(this, item.title + " pronto para jogar offline!", Toast.LENGTH_SHORT).show();
                    if (onCompletedUi != null) onCompletedUi.run();
                });
            } catch (Exception err) {
                handler.post(() -> {
                    activeDriveDownloadIds.remove(item.id);
                    driveDownloadPercentById.remove(item.id);
                    tuchoAssistant.react(TuchoState.Event.PROBLEM);
                    String msg = err.getMessage() == null ? "Falha no download" : err.getMessage();
                    if (liveLabel != null) {
                        liveLabel.setText(msg);
                        liveLabel.setTextColor(Color.rgb(255, 118, 118));
                    } else {
                        Toast.makeText(this, "Falha ao baixar " + item.title + ": " + msg, Toast.LENGTH_LONG).show();
                    }
                    if (onErrorUi != null) onErrorUi.run();
                });
            }
        });
    }

    private View gamingRouteRow(String icon, String title, String detail, String status, View.OnClickListener listener) {
        LinearLayout item = row(); item.setGravity(Gravity.CENTER_VERTICAL); item.setPadding(dp(15), dp(14), dp(15), dp(14)); item.setBackground(background(SURFACE, 6, LINE, 1));
        TextView glyph = text(icon, 19, ACCENT, true); glyph.setGravity(Gravity.CENTER); item.addView(glyph, new LinearLayout.LayoutParams(dp(36), dp(40)));
        LinearLayout copy = column(); copy.setPadding(dp(10), 0, dp(8), 0); copy.addView(text(title, 11, TEXT, true)); copy.addView(text(detail, 8, MUTED, false), margins(-1, 4, -1, 0)); item.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        item.addView(text(status, 7, ACCENT, true)); item.setOnClickListener(listener); item.setFocusable(true); return item;
    }

    private void openGamingGame(Game game) {
        if (!GamingModeRules.includes(game)) {
            showGamingMode();
            return;
        }
        LocalClassic local = localClassicFor(game);
        if (local != null) { showGamingClassicGame(local); return; }
        showGamingGame(game);
    }

    private void showGamingClassicGame(LocalClassic game) {
        if (game == null) { showGamingMode(); return; }
        currentClassicId = game.id;
        GamingCatalogData data = buildGamingCatalogData(true);
        for (GamingModeCatalog.Descriptor d : data.descriptors) {
            for (GamingModeCatalog.Source src : d.local) {
                if (game.id.equals(src.id)) {
                    for (int i = 0; i < d.discs.size(); i++) {
                        GamingModeCatalog.Disc disc = d.discs.get(i);
                        if (disc.local != null && game.id.equals(disc.local.id)) {
                            selectedGamingDiscIndex = i;
                            break;
                        }
                    }
                    showGamingUnifiedGame(d, data);
                    return;
                }
            }
        }
        GamingModeCatalog.Source src = new GamingModeCatalog.Source(
                "local", game.id, game.title, game.systemId,
                game.filename, game.relativePath, game.lastPlayedAt, game.fileSize);
        GamingModeCatalog.Disc disc = new GamingModeCatalog.Disc(0, src, null, null, "");
        GamingModeCatalog.Descriptor fallback = new GamingModeCatalog.Descriptor(
                "local:" + game.id,
                game.title,
                GamingModeRules.canonicalConsoleKey(game.systemId),
                Collections.singletonList(src),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.singletonList(disc),
                game.lastPlayedAt,
                true,
                false);
        data.localById.put(game.id, game);
        data.byKey.put(fallback.key, fallback);
        selectedGamingDiscIndex = 0;
        showGamingUnifiedGame(fallback, data);
    }

    private void showGamingUnifiedGame(GamingModeCatalog.Descriptor descriptor, GamingCatalogData data) {
        if (descriptor == null) { showGamingMode(); return; }
        currentGamingDescriptorKey = descriptor.key;
        int discCount = descriptor.discs.size();
        if (discCount == 0 || selectedGamingDiscIndex < 0 || selectedGamingDiscIndex >= discCount) {
            selectedGamingDiscIndex = 0;
        }
        GamingModeCatalog.Disc activeDisc = discCount > 0 ? descriptor.discs.get(selectedGamingDiscIndex) : null;
        LocalClassic activeLocal = activeDisc != null
                ? (activeDisc.local != null ? data.localById.get(activeDisc.local.id) : null)
                : primaryLocal(descriptor, data);
        ClassicDriveCloudRules.CloudGameEntry activeDrive = activeDisc != null
                ? (activeDisc.drive != null ? data.driveById.get(activeDisc.drive.id) : null)
                : primaryDrive(descriptor, data);
        Game linked = (activeDisc != null && activeDisc.pc != null)
                ? data.pcById.get(activeDisc.pc.id)
                : primaryPc(descriptor, data);
        if (linked == null && activeLocal != null) linked = launcherGameFor(activeLocal);
        if (activeLocal != null) currentClassicId = activeLocal.id;
        final Game linkedFinal = linked;

        ScrollView scroll = scroll();
        LinearLayout page = page();
        scroll.addView(page);
        currentScreen = "gaming-unified-details";
        page.addView(gamingHeader(true));

        String platLabel = activeLocal != null ? classicPlatform(activeLocal) : gamingConsoleLabel(descriptor.consoleKey);
        String heroPlaytime = activeLocal != null
                ? formatClassicTime(activeLocal.creditedSeconds)
                : (linked != null ? linked.playedLabel() : "Na nuvem (Google Drive)");
        List<LocalClassic.Achievement> earned = activeLocal != null ? gamingRetroProgress(activeLocal) : Collections.emptyList();
        String summary = (activeLocal != null && !earned.isEmpty())
                ? activeLocal.unlockedCount() + " de " + earned.size() + " conquistas"
                : null;
        Button heroCta = activeLocal != null
                ? gamingAction("Jogar", true, v -> launchLocalClassic(activeLocal))
                : null;
        page.addView(gamingHero(descriptor.title, platLabel, linked, activeLocal, heroPlaytime, summary, heroCta),
                margins(-1, 10, -1, 0));

        GamingModeCatalog.Favorites favs = loadGamingFavorites();
        boolean isFav = GamingModeCatalog.isFavorite(descriptor, favs.keys);
        Button favToggle = gamingAction(isFav ? "★ Favorito no Gaming Mode" : "☆ Favoritar no Gaming Mode", false, v -> {
            toggleGamingDescriptorFavorite(descriptor.key);
            showGamingUnifiedGame(descriptor, data);
        });
        page.addView(favToggle, margins(-1, 10, -1, 4, 42));

        if (descriptor.multiDisc && discCount > 1) {
            page.addView(sectionHeading("DISCOS DO JOGO", discCount + " DISCOS", null), margins(-1, 10, -1, 6));
            HorizontalScrollView discScroll = new HorizontalScrollView(this);
            discScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout discRow = row();
            for (int i = 0; i < discCount; i++) {
                final int discIdx = i;
                GamingModeCatalog.Disc disc = descriptor.discs.get(i);
                String discTitle = (disc.label != null && !disc.label.isEmpty())
                        ? disc.label
                        : "Disco " + (disc.number > 0 ? disc.number : (i + 1));
                String discTag = disc.local != null ? "Local" : (disc.drive != null ? "Drive" : "PC");
                Button discChip = gamingAction(discTitle + " · " + discTag, i == selectedGamingDiscIndex, v -> {
                    selectedGamingDiscIndex = discIdx;
                    gamingAutoIdStatus = "";
                    showGamingUnifiedGame(descriptor, data);
                });
                discChip.setTextSize(11);
                discChip.setPadding(dp(12), 0, dp(12), 0);
                discRow.addView(discChip, margins(-2, 0, 8, 0, 38));
            }
            discScroll.addView(discRow);
            page.addView(discScroll, margins(-1, 0, -1, 8));
        }

        if (activeLocal != null) {
            final LocalClassic targetLocal = activeLocal;
            String pathHint = classicPathHint(targetLocal);
            CoreRegistry.Descriptor core = CoreRegistry.integratedCore(targetLocal.systemId, pathHint);
            boolean isPsp = isPspClassic(targetLocal);
            TextView availability = text(GamingModeRules.LABEL_AVAILABLE, 10, ACCENT, true);
            availability.setGravity(Gravity.CENTER);
            page.addView(availability, margins(-1, 10, -1, 6));
            page.addView(gamingActionTriplet(
                    "JOGAR",
                    v -> launchLocalClassic(targetLocal),
                    "GAMEPAD",
                    v -> launchGamepadOnPC(linkedFinal, targetLocal.filename, targetLocal.title, 1, "mobile1-pc2", 1, null),
                    "MULTIJOGADOR LOCAL",
                    v -> showLocalMultiplayerDialog(targetLocal.title, linkedFinal, targetLocal, targetLocal.filename, core != null)
            ), margins(-1, 4, -1, 4));
            if (core != null && !isPsp) {
                TextView syncSaveStatus = text("", 12, Color.rgb(173, 180, 190), false);
                NativeAutoSaveQueue.Entry queuedEntry = nativeAutoSaveQueue != null && targetLocal.canonicalGameId != null
                        ? nativeAutoSaveQueue.get(targetLocal.canonicalGameId) : null;
                if (queuedEntry != null) {
                    syncSaveStatus.setVisibility(View.VISIBLE);
                    syncSaveStatus.setTextColor(queuedEntry.conflict ? Color.rgb(255, 196, 102) : MUTED);
                    syncSaveStatus.setText(queuedEntry.conflict
                            ? "Conflito na fila offline: " + queuedEntry.lastError
                            : "Save .srm na fila para sincronizar ao reconectar.");
                } else {
                    syncSaveStatus.setVisibility(View.GONE);
                }
                Button syncSave = gamingAction("SINCRONIZAR SAVE COM PC", false, null);
                syncSave.setEnabled("connected".equals(syncState));
                syncSave.setAlpha(syncSave.isEnabled() ? 1f : .42f);
                syncSave.setOnClickListener(v -> triggerManualSaveSync(targetLocal, linkedFinal, syncSave, syncSaveStatus, null));
                page.addView(syncSave, margins(-1, 6, -1, 4, 44));
                page.addView(syncSaveStatus, margins(-1, 0, -1, 6));
            }
            if (isPsp) {
                Button pspSave = gamingAction("SAVE PSP · ENVIAR / RECEBER", false, null);
                String pspSummary = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).getString(pspAutoStatusKey(targetLocal.id, bridgeClient.serverFingerprint()),
                        "Vincule a pasta uma vez. O Save Sync automático funciona ao abrir, encerrar e reconectar.");
                if (!getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).getBoolean("auto_save_sync", true))
                    pspSummary = "Save Sync automático desativado nas configurações. A transferência manual continua disponível.";
                TextView pspStatus = text(pspSummary, 11, MUTED, false);
                pspSave.setEnabled("connected".equals(syncState) && !pspSaveBusy);
                pspSave.setOnClickListener(v -> openPspSaves(targetLocal, linkedFinal, pspSave, pspStatus));
                page.addView(pspSave, margins(-1, 6, -1, 4, 44));
                page.addView(pspStatus, margins(-1, 0, -1, 6));

                Button pspTexturesBtn = gamingAction("TEXTURAS HD · PSP", false, v -> openPspTexturesForClassic(targetLocal));
                page.addView(pspTexturesBtn, margins(-1, 4, -1, 6, 44));
            }
            String infoText = isPsp
                    ? "Disponível neste celular.\nSave PSP manual: associe uma pasta antes de enviar ou receber do PC.\nArquivo: " + targetLocal.filename
                    : "Disponível neste celular.\nArquivo: " + targetLocal.filename;
            page.addView(noteCard("INFORMAÇÕES DO JOGO", infoText), margins(-1, 10, -1, 0));
            if (targetLocal.id != null && targetLocal.id.startsWith("drive:")) {
                final String driveId = targetLocal.id.substring("drive:".length());
                Button freeSpaceBtn = gamingAction("Liberar espaço local", false, v ->
                        confirmRemoveDriveLocalCopy(driveId, targetLocal.title, () -> {
                            GamingCatalogData nextData = buildGamingCatalogData(true);
                            GamingModeCatalog.Descriptor refreshedDesc = findDescriptorByKey(nextData, descriptor.key);
                            if (refreshedDesc != null) showGamingUnifiedGame(refreshedDesc, nextData);
                            else showGamingMode();
                        }));
                freeSpaceBtn.setTextColor(Color.rgb(251, 146, 60));
                page.addView(freeSpaceBtn, margins(-1, 8, -1, 2, 42));
            }

            boolean hasCreds = classicsRepository.hasRaRuntimeToken()
                    || (!classicsRepository.raUsername().isEmpty() && !classicsRepository.raKey().isEmpty());
            String unavailable = targetLocal.raGameId <= 0
                    ? "ID RetroAchievements ainda não identificado. Use Auto-ID abaixo para detectar pelo hash oficial da ROM."
                    : (!hasCreds
                    ? "Configure a conta RetroAchievements nas configurações para carregar as conquistas."
                    : "Nenhuma conquista carregada. Use Atualizar para consultar o progresso.");
            LinearLayout achievements = gamingAchievements("RetroAchievements", targetLocal.unlockedCount(), earned.size(),
                    unavailable, v -> syncClassic(targetLocal, true));
            LinearLayout shelf = gamingBadgeShelf(achievements, earned.size());
            for (int i = 0; i < Math.min(4, earned.size()); i++) {
                LocalClassic.Achievement item = earned.get(i);
                shelf.addView(gamingBadgeCard(item.title, item.unlocked, achievementBadge(item.unlocked, item.badgeUrl())),
                        margins(166, 0, 10, 0));
            }
            String autoIdInfo = !gamingAutoIdStatus.isEmpty()
                    ? gamingAutoIdStatus
                    : (targetLocal.raGameId > 0
                    ? "RA ID #" + targetLocal.raGameId + (targetLocal.raAutoIdentified ? " · identificado automaticamente" : " · vinculado")
                    : "Use o hash nativo BRUM Core para identificar automaticamente no RetroAchievements.");
            TextView autoIdLabel = text(autoIdInfo, 10, targetLocal.raGameId > 0 ? ACCENT : MUTED, false);
            achievements.addView(autoIdLabel, margins(-1, 10, -1, 6));
            Button autoIdBtn = gamingAction(
                    targetLocal.raGameId > 0 ? "Re-identificar RetroAchievements (Auto-ID)" : "Identificar automaticamente (RA)",
                    targetLocal.raGameId <= 0, null);
            autoIdBtn.setOnClickListener(v -> runGamingAutoIdentifyRa(targetLocal, autoIdBtn, autoIdLabel, descriptor));
            achievements.addView(autoIdBtn, margins(-1, 0, -1, 8, 42));

            Button details = gamingAction(earned.isEmpty() ? "Editar vínculo do jogo" : "Ver todas as conquistas", false, v -> {
                if (earned.isEmpty()) editClassicLinks(targetLocal);
                else showGamingClassicAchievements(targetLocal, earned);
            });
            achievements.addView(details, margins(-1, 2, -1, 0, 44));
            page.addView(achievements, margins(-1, 16, -1, 16));
        } else if (activeDrive != null) {
            final ClassicDriveCloudRules.CloudGameEntry driveTarget = activeDrive;
            final boolean supportedOnMobile = ClassicDriveCloudRules.isSupportedOnMobile(driveTarget.systemHint, driveTarget.name);
            TextView statusLabel = text(
                    !supportedOnMobile
                            ? GamingModeRules.LABEL_INCOMPATIBLE.toUpperCase(Locale.ROOT) + " COM EXECUÇÃO NATIVA NESTE CELULAR"
                            : (isDriveDownloading(driveTarget)
                                ? "BAIXANDO DO GOOGLE DRIVE…"
                                : "ESTE DISCO ESTÁ DISPONÍVEL NO GOOGLE DRIVE"),
                    10,
                    !supportedOnMobile
                            ? Color.rgb(251, 146, 60)
                            : (isDriveDownloading(driveTarget) ? Color.rgb(251, 146, 60) : Color.rgb(56, 189, 248)),
                    true);
            statusLabel.setGravity(Gravity.CENTER);
            page.addView(statusLabel, margins(-1, 12, -1, 8));

            LinearLayout actionBox = column();
            page.addView(actionBox, margins(-1, 4, -1, 10));
            Runnable[] rebuildDriveBox = new Runnable[1];
            rebuildDriveBox[0] = () -> {
                actionBox.removeAllViews();
                if (!supportedOnMobile) {
                    page.removeView(actionBox);
                    actionBox.removeAllViews();
                    actionBox.addView(noteCard(
                            "COMPATIBILIDADE MÓVEL",
                            "Este console (" + gamingConsoleLabel(descriptor.consoleKey) + ") não possui emulação nativa neste aparelho. Use o Companion para iniciar o jogo no computador."),
                            margins(-1, 0, -1, 8));
                    Button companionBtn = primaryButton("Jogar no computador (Companion)");
                    companionBtn.setOnClickListener(v -> triggerDriveCompanionPlay(driveTarget, linkedFinal, statusLabel));
                    actionBox.addView(companionBtn, new LinearLayout.LayoutParams(-1, dp(50)));
                    return;
                }
                LocalClassic downloaded = classicsRepository.find("drive:" + driveTarget.id);
                if (downloaded != null && classicsRepository.isAccessible(downloaded)) {
                    Button playBtn = primaryButton("▶ JOGAR AGORA");
                    playBtn.setOnClickListener(v -> launchLocalClassic(downloaded));
                    actionBox.addView(playBtn, new LinearLayout.LayoutParams(-1, dp(50)));
                    Button freeBtn = gamingAction("Liberar espaço local", false, v ->
                            confirmRemoveDriveLocalCopy(driveTarget.id, driveTarget.title, () -> {
                                GamingCatalogData nextData = buildGamingCatalogData(true);
                                GamingModeCatalog.Descriptor refreshedDesc = findDescriptorByKey(nextData, descriptor.key);
                                if (refreshedDesc != null) showGamingUnifiedGame(refreshedDesc, nextData);
                                else showGamingMode();
                            }));
                    freeBtn.setTextColor(Color.rgb(251, 146, 60));
                    actionBox.addView(freeBtn, margins(-1, 8, -1, 0, 42));
                    return;
                }
                if (isDriveDownloading(driveTarget)) {
                    Button cancelBtn = gamingAction("✕ CANCELAR DOWNLOAD", false, v -> {
                        driveCloudService.cancelDownload(driveTarget.id);
                        activeDriveDownloadIds.remove(driveTarget.id);
                        driveDownloadPercentById.remove(driveTarget.id);
                        statusLabel.setText("Download cancelado.");
                        statusLabel.setTextColor(MUTED);
                        rebuildDriveBox[0].run();
                    });
                    actionBox.addView(cancelBtn, new LinearLayout.LayoutParams(-1, dp(48)));
                    return;
                }
                Button dlBtn = gamingAction("↓ BAIXAR DO GOOGLE DRIVE", true, v -> {
                    triggerGamingDriveDownload(driveTarget, statusLabel, () -> {
                        GamingCatalogData nextData = buildGamingCatalogData(true);
                        GamingModeCatalog.Descriptor refreshedDesc = findDescriptorByKey(nextData, descriptor.key);
                        if (refreshedDesc != null) showGamingUnifiedGame(refreshedDesc, nextData);
                        else showGamingMode();
                    }, () -> rebuildDriveBox[0].run());
                    rebuildDriveBox[0].run();
                });
                actionBox.addView(dlBtn, new LinearLayout.LayoutParams(-1, dp(50)));
            };
            if (!supportedOnMobile) {
                actionBox.addView(noteCard(
                        "COMPATIBILIDADE MÓVEL",
                        "Este console (" + gamingConsoleLabel(descriptor.consoleKey) + ") não possui emulação nativa neste aparelho. Use o Companion para iniciar o jogo no computador."),
                        margins(-1, 0, -1, 8));
                Button companionBtn = primaryButton("Jogar no computador (Companion)");
                companionBtn.setOnClickListener(v -> triggerDriveCompanionPlay(driveTarget, linkedFinal, statusLabel));
                actionBox.addView(companionBtn, new LinearLayout.LayoutParams(-1, dp(50)));
            } else {
                rebuildDriveBox[0].run();
            }
            String info = "Arquivo: " + driveTarget.name
                    + (driveTarget.parentRelativePath.isEmpty() ? "" : "\nPasta no Drive: " + driveTarget.parentRelativePath)
                    + (driveTarget.sizeBytes > 0 ? "\nTamanho: " + Formatter.formatFileSize(this, driveTarget.sizeBytes) : "");
            page.addView(noteCard("INFORMAÇÕES DO DISCO · GOOGLE DRIVE", info), margins(-1, 10, -1, 20));
        } else if (linkedFinal != null) {
            appendPcLaunchControls(page, linkedFinal, true);
        }

        setScreen("gaming-unified-details", scroll);
    }

    private void runGamingAutoIdentifyRa(LocalClassic game, Button actionBtn, TextView statusLabel,
                                         GamingModeCatalog.Descriptor descriptor) {
        if (game == null) return;
        actionBtn.setEnabled(false);
        actionBtn.setText("IDENTIFICANDO HASH OFICIAL…");
        statusLabel.setTextColor(Color.rgb(56, 189, 248));
        statusLabel.setText("Calculando hash oficial RetroAchievements via BRUM Core…");
        modelExecutor.execute(() -> {
            try {
                ClassicsRepository.AutoIdentifyResult result = classicsRepository.autoIdentifyRetroAchievementsBlocking(
                        game,
                        retroAchievements,
                        (classic, systemId, localRomFile) -> BrumCoreBridge.hashRomForRetroAchievements(
                                localRomFile.getAbsolutePath(),
                                RetroAchievementsConsole.idForSystem(systemId)),
                        true);
                if (result.identified && result.gameId > 0) {
                    String username = classicsRepository.raUsername();
                    if (!username.isEmpty() && classicsRepository.hasRaRuntimeToken()) {
                        try {
                            RetroAchievementsClient.ProgressResult prog = retroAchievements.fetchProgressViaRuntimeBlocking(
                                    result.gameId, username, classicsRepository.raRuntimeToken());
                            classicsRepository.updateProgress(game.id, result.gameId, username, prog.title, prog.achievements);
                        } catch (Exception ignored) {}
                    } else if (!username.isEmpty() && !classicsRepository.raKey().isEmpty()) {
                        try {
                            RetroAchievementsClient.ProgressResult prog = retroAchievements.fetchProgressBlocking(
                                    result.gameId, username, classicsRepository.raKey());
                            classicsRepository.updateProgress(game.id, result.gameId, username, prog.title, prog.achievements);
                        } catch (Exception ignored) {}
                    }
                    gamingAutoIdStatus = "Identificado automaticamente · RA ID #" + result.gameId;
                } else {
                    gamingAutoIdStatus = result.note.isEmpty() ? "Nenhuma correspondência encontrada no RetroAchievements." : result.note;
                }
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if ("gaming-unified-details".equals(currentScreen) || "gaming-classic-details".equals(currentScreen)) {
                        GamingCatalogData nextData = buildGamingCatalogData(true);
                        GamingModeCatalog.Descriptor refreshed = findDescriptorByKey(nextData, descriptor != null ? descriptor.key : currentGamingDescriptorKey);
                        if (refreshed != null) showGamingUnifiedGame(refreshed, nextData);
                        else showGamingClassicGame(game);
                    }
                });
            } catch (Exception error) {
                String safeMsg = error.getMessage() == null ? "Falha ao calcular hash RetroAchievements." : error.getMessage();
                gamingAutoIdStatus = safeMsg;
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    actionBtn.setEnabled(true);
                    actionBtn.setText("Identificar automaticamente (RA)");
                    statusLabel.setTextColor(Color.rgb(255, 118, 118));
                    statusLabel.setText(safeMsg);
                });
            }
        });
    }

    private void openPspTexturesForClassic(LocalClassic game) {
        if (game == null) return;
        Toast.makeText(this, "Lendo PARAM.SFO e pacote de texturas PSP…", Toast.LENGTH_SHORT).show();
        modelExecutor.execute(() -> {
            try {
                File romFile = resolveLocalRomFile(game);
                PspDiscIdentityReader.PspDiscIdentity identity = PspDiscIdentityReader.inspect(romFile);
                PspTexturePackManager mgr = PspTexturePackManager.forAppFilesDir(getFilesDir());
                PspTexturePackManager.StatusSnapshot status = identity != null
                        ? mgr.statusForDiscId(identity.discId, identity.discVersion)
                        : mgr.status(romFile);
                handler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showPspTexturesDialog(game, identity, status);
                    }
                });
            } catch (Exception error) {
                handler.post(() -> Toast.makeText(this,
                        error.getMessage() != null ? error.getMessage() : "Não foi possível inspecionar a ISO/CSO do PSP.",
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showPspTexturesDialog(LocalClassic game) {
        openPspTexturesForClassic(game);
    }

    private void showPspTexturesDialog(LocalClassic game,
                                       PspDiscIdentityReader.PspDiscIdentity identity,
                                       PspTexturePackManager.StatusSnapshot status) {
        LinearLayout panel = gamingDialogPanel();
        PspTexturePackManager mgr = PspTexturePackManager.forAppFilesDir(getFilesDir());
        String discId = (identity != null && !identity.discId.isEmpty()) ? identity.discId : status.discId;
        String discVer = (identity != null && !identity.discVersion.isEmpty()) ? identity.discVersion : status.discVersion;
        String discTitle = (identity != null && !identity.title.isEmpty()) ? identity.title : game.title;

        LinearLayout idCard = column();
        idCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        idCard.setBackground(background(SURFACE, 8, LINE, 1));
        idCard.addView(text("DISC_ID: " + (discId.isEmpty() ? "NÃO DETECTADO" : discId)
                + (discVer.isEmpty() ? "" : " · v" + discVer), 12, ACCENT, true));
        idCard.addView(text(discTitle + (identity != null && !identity.format.isEmpty() ? " (" + identity.format.toUpperCase(Locale.ROOT) + ")" : ""),
                12, TEXT, false), margins(-1, 3, -1, 0));
        idCard.addView(text("Estado: " + status.label, 11,
                status.active ? ACCENT : (status.installed ? Color.rgb(255, 196, 102) : MUTED), true), margins(-1, 4, -1, 0));
        if (!status.incompatibleReason.isEmpty()) {
            idCard.addView(text(status.incompatibleReason, 10, Color.rgb(255, 118, 118), false), margins(-1, 4, -1, 0));
        }
        panel.addView(idCard, margins(-1, 0, -1, 10));

        if (status.catalogEntry != null) {
            PspTexturePackManager.CatalogEntry cat = status.catalogEntry;
            panel.addView(noteCard("CATÁLOGO VERIFICADO · " + cat.gameTitle,
                    "Autor: " + cat.author + "\nLicença: " + cat.license
                            + "\nFonte: " + cat.officialSource
                            + (cat.notes.isEmpty() ? "" : "\n" + cat.notes)),
                    margins(-1, 0, -1, 10));
        }

        if (status.record != null) {
            String proofLine = "";
            if (status.record.lastRuntimeProof != null && !status.record.lastRuntimeProof.status.isEmpty()) {
                proofLine = "\nProva de runtime PPSSPP: " + status.record.lastRuntimeProof.status
                        + (status.record.lastRuntimeProof.detail.isEmpty() ? "" : " — " + status.record.lastRuntimeProof.detail);
            }
            String recInfo = "Arquivos: " + status.record.textureCount + " · Tamanho: "
                    + Formatter.formatFileSize(this, status.record.totalBytes)
                    + (status.record.hasTexturesIni ? " · textures.ini OK" : " · sem textures.ini")
                    + proofLine;
            panel.addView(noteCard("PACOTE INSTALADO", recInfo), margins(-1, 0, -1, 10));
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Texturas HD · PSP")
                .setView(scroll)
                .setNegativeButton("Fechar", null)
                .create();

        if (!discId.isEmpty()) {
            panel.addView(gamingAction("Importar pacote PNG + textures.ini (pasta)", true, v -> {
                pendingPspTextureDiscId = discId;
                pendingPspTextureDiscVersion = discVer;
                pendingPspTextureGameId = game.id;
                dialog.dismiss();
                Intent treeIntent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                treeIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(treeIntent, REQUEST_PSP_TEXTURE_TREE);
            }), margins(-1, 0, -1, 8, 44));
        }

        if (status.installed && !discId.isEmpty()) {
            final boolean targetEnable = !status.enabled;
            panel.addView(gamingAction(targetEnable ? "Ativar texturas HD" : "Desativar texturas HD", false, v -> {
                dialog.dismiss();
                modelExecutor.execute(() -> {
                    try {
                        PspTexturePackManager.StatusSnapshot next = mgr.setEnabled(targetEnable, discId, discVer);
                        handler.post(() -> {
                            Toast.makeText(this, next.label, Toast.LENGTH_SHORT).show();
                            showPspTexturesDialog(game, identity, next);
                        });
                    } catch (Exception err) {
                        handler.post(() -> Toast.makeText(this, err.getMessage(), Toast.LENGTH_LONG).show());
                    }
                });
            }), margins(-1, 0, -1, 8, 44));

            panel.addView(gamingAction("Remover pacote de texturas", false, v -> {
                dialog.dismiss();
                showDarkDialog(new AlertDialog.Builder(this)
                        .setTitle("Remover pacote HD?")
                        .setMessage("Remove as texturas HD de " + discTitle + " (" + discId + ") deste aparelho.")
                        .setPositiveButton("Remover", (d, w) -> modelExecutor.execute(() -> {
                            try {
                                PspTexturePackManager.StatusSnapshot next = mgr.removePack(discId, discVer);
                                handler.post(() -> {
                                    Toast.makeText(this, "Pacote de texturas removido.", Toast.LENGTH_SHORT).show();
                                    showPspTexturesDialog(game, identity, next);
                                });
                            } catch (Exception err) {
                                handler.post(() -> Toast.makeText(this, err.getMessage(), Toast.LENGTH_LONG).show());
                            }
                        }))
                        .setNegativeButton("Cancelar", null)
                        .create());
            }), margins(-1, 0, -1, 4, 42));
        }
        showDarkDialog(dialog);
    }

    private void showGamingClassicAchievements(LocalClassic game, List<LocalClassic.Achievement> items) {
        android.widget.ListView list = new android.widget.ListView(this);
        list.setPadding(dp(16), dp(8), dp(16), dp(8));
        list.setBackgroundColor(BG);
        list.setAdapter(new android.widget.BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public LocalClassic.Achievement getItem(int position) { return items.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public boolean isEnabled(int position) { return false; }
            @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                LocalClassic.Achievement item = getItem(position);
                if (convertView != null && convertView.getTag() == item) return convertView;
                View card = gamingBadgeCard(item.title, item.unlocked, achievementBadge(item.unlocked, item.badgeUrl()));
                card.setTag(item);
                return card;
            }
        });
        showDarkDialog(new AlertDialog.Builder(this).setTitle("Conquistas · " + game.title).setView(list)
                .setPositiveButton("Fechar", null).create());
    }

    private TextView appendPcLaunchControls(LinearLayout page, Game game) {
        return appendPcLaunchControls(page, game, false);
    }

    private TextView appendPcLaunchControls(LinearLayout page, Game game, boolean includeInfoCard) {
        org.json.JSONObject streamingStatus = experience.optJSONObject("streaming");
        boolean streamingReady = streamingStatus != null && streamingStatus.optBoolean("available", false);
        TextView launchState = text(GamingModeRules.LABEL_ON_COMPUTER, 10, MUTED, true);
        launchState.setGravity(Gravity.CENTER);
        page.addView(launchState, margins(-1, 12, -1, 6));
        page.addView(gamingActionTriplet(
                "JOGAR",
                v -> {
                    if (streamingReady) {
                        launchState.setText("INICIANDO TRANSMISSÃO...");
                        bridgeClient.launchStream(game, "new", new BridgeClient.BCardCallback() {
                            @Override public void onResult(org.json.JSONObject result) { launchState.setText("JOGO INICIADO · ABRINDO STREAMING"); launchState.setTextColor(ACCENT); openMoonlightClient(result.optJSONObject("session")); bridgeClient.fetchSnapshot(); }
                            @Override public void onError(String safeMessage) { launchState.setText(safeMessage.toUpperCase(Locale.ROOT)); launchState.setTextColor(Color.rgb(255, 118, 118)); }
                        });
                    } else {
                        launchState.setText("INICIANDO NO COMPUTADOR...");
                        bridgeClient.launchBCard(game, "new", new BridgeClient.BCardCallback() {
                            @Override public void onResult(org.json.JSONObject result) { launchState.setText("JOGO INICIADO NO COMPUTADOR"); launchState.setTextColor(ACCENT); bridgeClient.fetchSnapshot(); }
                            @Override public void onError(String safeMessage) { launchState.setText(safeMessage.toUpperCase(Locale.ROOT)); launchState.setTextColor(Color.rgb(255, 118, 118)); }
                        });
                    }
                },
                "GAMEPAD",
                v -> launchGamepadOnPC(game, null, game.title, 1, "mobile1-pc2", 1, launchState),
                "MULTIJOGADOR LOCAL",
                v -> showLocalMultiplayerDialog(game.title, game, null, null, false)
        ), margins(-1, 4, -1, 10));
        if (streamingReady) {
            Button pcOnly = button("SOMENTE INICIAR NO COMPUTADOR");
            pcOnly.setTextColor(ACCENT);
            pcOnly.setBackground(background(SURFACE, 5, ACCENT, 1));
            pcOnly.setEnabled(game.installed && "connected".equals(syncState));
            pcOnly.setAlpha(pcOnly.isEnabled() ? 1f : .42f);
            pcOnly.setOnClickListener(v -> {
                pcOnly.setEnabled(false);
                pcOnly.setText("INICIANDO...");
                bridgeClient.launchBCard(game, "new", new BridgeClient.BCardCallback() {
                    @Override public void onResult(org.json.JSONObject result) { launchState.setText("JOGO INICIADO NO COMPUTADOR"); launchState.setTextColor(ACCENT); pcOnly.setText("INICIADO"); bridgeClient.fetchSnapshot(); }
                    @Override public void onError(String safeMessage) { launchState.setText(safeMessage.toUpperCase(Locale.ROOT)); launchState.setTextColor(Color.rgb(255, 118, 118)); pcOnly.setText("TENTAR NOVAMENTE"); pcOnly.setEnabled(true); }
                });
            });
            page.addView(pcOnly, margins(-1, 6, -1, 0, 46));
        }
        if (includeInfoCard) {
            page.addView(noteCard("INFORMAÇÕES DO JOGO · " + game.platform.toUpperCase(Locale.ROOT),
                    "Disponível somente no computador." + (game.genre.isEmpty() ? "" : "\nGênero: " + game.genre)),
                    margins(-1, 12, -1, 20));
        }
        return launchState;
    }

    private void showGamingGame(Game game) {
        if (!GamingModeRules.includes(game)) {
            gamingGameId = "";
            showGamingMode();
            return;
        }
        gamingGameId = game.id;
        ScrollView scroll = scroll();
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(gamingHeader(true));
        int unlocked = 0;
        for (Game.Achievement item : game.achievements) if (item.unlocked) unlocked++;
        String summary = game.achievements.isEmpty() ? null : unlocked + " de " + game.achievements.size() + " conquistas";
        if (summary == null && game.achievementsAvailable) summary = game.progressLabel();
        page.addView(gamingHero(game.title, game.platform, game, null, game.playedLabel(), summary, null),
                margins(-1, 10, -1, 0));
        TextView launchState = appendPcLaunchControls(page, game);
        org.json.JSONObject streamingStatus = experience.optJSONObject("streaming");
        boolean streamingReady = streamingStatus != null && streamingStatus.optBoolean("available", false);
        ClassicDriveCloudRules.CloudGameEntry matchedDrive = findMatchingCloudEntry(game);
        if (matchedDrive != null) {
            LinearLayout driveBox = column();
            page.addView(driveBox, margins(-1, 8, -1, 0));
            Runnable[] rebuildDriveBox = new Runnable[1];
            rebuildDriveBox[0] = () -> {
                driveBox.removeAllViews();
                LocalClassic downloaded = classicsRepository.find("drive:" + matchedDrive.id);
                if (downloaded != null && classicsRepository.isAccessible(downloaded)) {
                    Button playOffline = primaryButton("▶ JOGAR NO CELULAR (OFFLINE)");
                    playOffline.setOnClickListener(v -> launchLocalClassic(downloaded));
                    driveBox.addView(playOffline, new LinearLayout.LayoutParams(-1, dp(48)));
                    Button freeBtn = gamingAction("Liberar espaço local", false, v ->
                            confirmRemoveDriveLocalCopy(matchedDrive.id, matchedDrive.title, () -> {
                                launchState.setText("Cópia local removida. O catálogo e saves foram preservados.");
                                launchState.setTextColor(MUTED);
                                rebuildDriveBox[0].run();
                            }));
                    freeBtn.setTextColor(Color.rgb(251, 146, 60));
                    driveBox.addView(freeBtn, margins(-1, 8, -1, 0, 42));
                    return;
                }
                if (isDriveDownloading(matchedDrive)) {
                    Button cancelBtn = gamingAction("✕ CANCELAR DOWNLOAD DO DRIVE", false, v -> {
                        driveCloudService.cancelDownload(matchedDrive.id);
                        activeDriveDownloadIds.remove(matchedDrive.id);
                        driveDownloadPercentById.remove(matchedDrive.id);
                        launchState.setText("Download cancelado.");
                        launchState.setTextColor(MUTED);
                        rebuildDriveBox[0].run();
                    });
                    driveBox.addView(cancelBtn, new LinearLayout.LayoutParams(-1, dp(46)));
                    return;
                }
                LinearLayout dlBtn = row();
                dlBtn.setGravity(Gravity.CENTER);
                dlBtn.setBackground(background(Color.rgb(56, 189, 248), 8, Color.argb(60, 255, 255, 255), 1));
                dlBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
                ImageView dlIcon = new ImageView(this);
                dlIcon.setImageResource(android.R.drawable.stat_sys_download);
                dlIcon.setColorFilter(BG);
                dlBtn.addView(dlIcon, margins(20, 0, 8, 0, 20));
                dlBtn.addView(text("BAIXAR DO GOOGLE DRIVE PARA O CELULAR", 11, BG, true));
                dlBtn.setOnClickListener(v -> {
                    triggerGamingDriveDownload(matchedDrive, launchState, () -> {
                        launchState.setText("Pronto para jogar offline no celular!");
                        launchState.setTextColor(ACCENT);
                        rebuildDriveBox[0].run();
                    }, () -> rebuildDriveBox[0].run());
                    rebuildDriveBox[0].run();
                });
                driveBox.addView(dlBtn, new LinearLayout.LayoutParams(-1, dp(46)));
            };
            rebuildDriveBox[0].run();
        }
        page.addView(noteCard("INFORMAÇÕES DO JOGO · " + game.platform.toUpperCase(Locale.ROOT),
                "Disponível somente no computador." + (game.genre.isEmpty() ? "" : "\nGênero: " + game.genre)),
                margins(-1, 12, -1, 0));
        if (!game.description.trim().isEmpty()) page.addView(text(game.description, 12, TEXT, false), margins(-1, 14, -1, 0));

        LinearLayout streaming = column(); streaming.setPadding(dp(15), dp(15), dp(15), dp(15)); streaming.setBackground(background(SURFACE, 7, LINE, 1));
        org.json.JSONObject network = streamingStatus == null ? null : streamingStatus.optJSONObject("network");
        String streamDetail = streamingStatus == null ? "Atualize e sincronize o launcher para verificar Sunshine e Moonlight."
            : streamingReady ? ((network != null && network.optBoolean("remoteReady", false)) ? "Sunshine ativo · rede local e acesso remoto protegido prontos." : "Sunshine ativo na rede local · use Tailscale para jogar fora de casa.")
            : streamingStatus.optString("message", "Configure o Sunshine no computador.");
        streaming.addView(eyebrow("STREAMING · " + (streamingReady ? "PRONTO" : "AÇÃO NECESSÁRIA"))); streaming.addView(text(streamDetail, 9, MUTED, false), margins(-1, 8, -1, 0));
        streaming.setOnClickListener(v -> showStreamingRoadmap()); page.addView(streaming, margins(-1, 23, -1, 0));
        LinearLayout achievements = gamingAchievements(isClassicGame(game) ? "RetroAchievements" : "",
                unlocked, game.achievements.size(),
                game.achievementsAvailable ? game.progressLabel() : "O progresso ainda não foi sincronizado.", null);
        LinearLayout shelf = gamingBadgeShelf(achievements, game.achievements.size());
        for (int i = 0; i < Math.min(4, game.achievements.size()); i++) {
            Game.Achievement item = game.achievements.get(i);
            shelf.addView(gamingBadgeCard(item.title, item.unlocked, achievementBadge(item)), margins(166, 0, 10, 0));
        }
        if (!game.achievements.isEmpty()) achievements.addView(gamingAction("Ver todas as conquistas", false,
                v -> showAchievementBrowser(game)), margins(-1, 10, -1, 0, 44));
        page.addView(achievements, margins(-1, 16, -1, 0));
        Button details = gamingAction("Ver perfil completo do jogo", false, v -> {
            detailsReturnScreen = "gaming-details";
            showDetails(game);
        });
        page.addView(details, margins(-1, 10, -1, 24, 46));
        setScreen("gaming-details", scroll);
    }

    private LocalClassic localClassicFor(Game game) {
        if (game == null || !isClassicGame(game)) return null;
        String wanted = ClassicsRules.normalizedTitle(game.title); LocalClassic match = null; int matches = 0;
        List<LocalClassic> source = verifiedGamingClassics != null ? verifiedGamingClassics : classicsRepository.all();
        for (LocalClassic local : source) {
            if (!local.launcherGameId.isEmpty() && local.launcherGameId.equals(game.id)) return local;
            if (ClassicsRules.normalizedTitle(local.title).equals(wanted)) { match = local; matches++; }
        }
        return matches == 1 ? match : null;
    }

    private void showStreamingRoadmap() {
        showDarkDialog(new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("STREAMING BRUMCLASSICS+")
            .setMessage("O BRUMCLASSICS inicia o jogo e entrega a sessão ao Moonlight. No computador, instale e pareie o Sunshine. Para jogar fora de casa, conecte computador e celular à mesma rede privada Tailscale. Nenhuma porta do launcher deve ser aberta na internet.")
            .setPositiveButton("ABRIR MOONLIGHT", (dialog, which) -> openMoonlightClient(null))
            .setNegativeButton("FECHAR", null).create());
    }

    private void openMoonlightClient(org.json.JSONObject session) {
        Intent intent = getPackageManager().getLaunchIntentForPackage("com.limelight");
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
            return;
        }
        showDarkDialog(new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("MOONLIGHT NECESSÁRIO")
            .setMessage("Instale o cliente Moonlight uma vez. Depois do pareamento com Sunshine, JOGAR abrirá a transmissão automaticamente.")
            .setPositiveButton("INSTALAR", (dialog, which) -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.limelight"))))
            .setNegativeButton("AGORA NÃO", null).create());
    }

    private void showClassics() {
        LinearLayout root = column(); root.setBackgroundColor(BG);
        LinearLayout header = page(); header.setPadding(dp(20), dp(18), dp(20), dp(12));
        header.addView(backHeader("CLASSICS EVERYWHERE", () -> navigate(classicsReturnScreen)));
        header.addView(text("Seus clássicos no Android", 26, TEXT, true), margins(-1, 20, -1, 5));
        header.addView(text("As ROMs compatíveis rodam localmente nos 19 núcleos integrados do BRUM Core; sistemas não integrados podem usar o RetroArch.", 10, MUTED, false));
        Button refresh = primaryButton(classicsRepository.romFolderConfigured() ? "VERIFICAR " + classicsRepository.romFolderName().toUpperCase(Locale.ROOT) : "SELECIONAR PASTA DE ROMS");
        refresh.setOnClickListener(v -> {
            if (!classicsRepository.romFolderConfigured()) { chooseTree(REQUEST_ROM_TREE); return; }
            refresh.setEnabled(false); refresh.setText("VERIFICANDO...");
            modelExecutor.execute(() -> {
                try { classicsRepository.scan(); handler.post(this::showClassics); }
                catch (Exception error) { handler.post(() -> { Toast.makeText(this, "Autorize novamente a pasta de ROMs. " + error.getMessage(), Toast.LENGTH_LONG).show(); showClassicSettings(); }); }
            });
        });
        header.addView(refresh, margins(-1, 17, -1, 0, 48)); root.addView(header);

        List<LocalClassic> localGames = classicsRepository.all();
        if (!classicsRepository.romFolderConfigured() || localGames.isEmpty()) {
            LinearLayout empty = column(); empty.setGravity(Gravity.CENTER); empty.setPadding(dp(30), dp(42), dp(30), dp(42));
            empty.addView(text(classicsRepository.romFolderConfigured() ? "NENHUMA ROM COMPATÍVEL" : "PASTA NÃO CONFIGURADA", 12, TEXT, true));
            TextView copy = text(classicsRepository.romFolderConfigured()
                ? "Formatos suportados incluem GB, GBA, NES, SNES, N64, NDS, Mega Drive, CHD, ISO, CUE, M3U e ZIP."
                : "Escolha uma pasta uma vez. O Android preservará somente a permissão de leitura.", 10, MUTED, false);
            copy.setGravity(Gravity.CENTER); empty.addView(copy, margins(-1, 10, -1, 0));
            root.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1)); setScreen("classics", root); return;
        }

        GridView grid = new GridView(this); grid.setNumColumns(getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2);
        grid.setHorizontalSpacing(dp(12)); grid.setVerticalSpacing(dp(16)); grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setClipToPadding(false); grid.setVerticalScrollBarEnabled(false); grid.setPadding(dp(14), dp(10), dp(14), dp(30));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return localGames.size(); }
            @Override public LocalClassic getItem(int position) { return localGames.get(position); }
            @Override public long getItemId(int position) { return getItem(position).id.hashCode(); }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                LocalClassic game = getItem(position); LinearLayout card = column(); Game launcherGame = launcherGameFor(game);
                if (launcherGame != null) card.addView(cover(launcherGame, -1, 214), new LinearLayout.LayoutParams(-1, dp(214)));
                else card.addView(localClassicArtwork(game, 214), new LinearLayout.LayoutParams(-1, dp(214)));
                card.addView(text(classicPlatform(game), 7, ACCENT, true), margins(-1, 9, -1, 3));
                card.addView(text(game.title, 12, TEXT, true));
                String progress = game.achievements.isEmpty() ? "CONQUISTAS NÃO CONSULTADAS" : game.unlockedCount() + "/" + game.achievements.size() + " · " + game.progressPercent() + "%";
                card.addView(text(progress, 7, MUTED, true), margins(-1, 4, -1, 0));
                card.setOnClickListener(v -> { classicDetailsReturnScreen = "classics"; showClassicDetails(game); }); return card;
            }
        });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1)); setScreen("classics", root);
    }

    private void showClassicDetails(LocalClassic game) {
        currentClassicId = game.id; ScrollView scroll = scroll(); LinearLayout page = page(); scroll.addView(page);
        page.addView(backHeader("CLASSICS EVERYWHERE", () -> navigate(classicDetailsReturnScreen))); Game launcherGame = launcherGameFor(game);
        if (launcherGame != null) {
            LinearLayout.LayoutParams coverLp = margins(210, 25, -1, 0, 294); coverLp.gravity = Gravity.CENTER_HORIZONTAL;
            page.addView(cover(launcherGame, 210, 294), coverLp);
        } else {
            LinearLayout.LayoutParams coverLp = margins(210, 25, -1, 0, 294); coverLp.gravity = Gravity.CENTER_HORIZONTAL;
            page.addView(localClassicArtwork(game, 294), coverLp);
        }
        CoreRegistry.Descriptor integratedCore = CoreRegistry.integratedCore(game.systemId, classicPathHint(game));
        TextView platform = eyebrow(classicPlatform(game)); platform.setGravity(Gravity.CENTER);
        page.addView(platform, margins(-1, launcherGame == null ? 28 : 20, -1, 8));
        TextView title = text(game.title, 27, TEXT, true); title.setGravity(Gravity.CENTER); page.addView(title);
        page.addView(text(game.filename, 8, MUTED, false), margins(-1, 7, -1, 20));

        Button play = primaryButton("JOGAR"); play.setOnClickListener(v -> launchLocalClassic(game));
        page.addView(play, new LinearLayout.LayoutParams(-1, dp(50)));
        page.addView(text(integratedCore != null ? "Executa no BRUM Core (" + integratedCore.displayName + ")." : "Disponível via RetroArch neste celular.", 8, ACCENT, true), margins(-1, 8, -1, 0));

        page.addView(sectionHeading("HORAS NO ANDROID", "ATUALIZAR", v -> syncClassic(game, true)), margins(-1, 28, -1, 10));
        long pending = Math.max(0L, game.creditedSeconds - Math.max(0L, game.acknowledgedSeconds));
        page.addView(metricCard(formatClassicTime(game.creditedSeconds), pending > 0 ? (pending / 60) + " MIN PENDENTES NO PC" : game.acknowledgedSeconds < 0 ? "AGUARDANDO VÍNCULO" : "SINCRONIZADO"));
        if (game.counterReset) {
            Button baseline = button("REESTABELECER PONTO DE PARTIDA"); baseline.setTextColor(ACCENT); baseline.setBackground(background(SURFACE, 3, ACCENT, 1));
            baseline.setOnClickListener(v -> modelExecutor.execute(() -> { try { classicsRepository.rebaseline(game.id); handler.post(() -> showClassicDetails(classicsRepository.find(game.id))); } catch (Exception error) { handler.post(() -> Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show()); } }));
            page.addView(baseline, margins(-1, 8, -1, 0, 46));
        }

        page.addView(sectionHeading("VÍNCULOS", "EDITAR", v -> editClassicLinks(game)), margins(-1, 28, -1, 10));
        page.addView(noteCard("MESMO JOGO NO LAUNCHER", launcherGame == null ? "Não vinculado" : launcherGame.title));
        page.addView(noteCard("RETROACHIEVEMENTS", game.raGameId > 0 ? "ID " + game.raGameId : "ID não informado"), margins(-1, 6, -1, 0));

        List<LocalClassic.Achievement> earned = gamingRetroProgress(game);
        page.addView(sectionHeading("CONQUISTAS · " + (earned.isEmpty() ? "—" : game.unlockedCount() + "/" + earned.size()), "ATUALIZAR", v -> syncClassic(game, true)), margins(-1, 28, -1, 10));
        if (earned.isEmpty()) page.addView(text("Informe o ID oficial e configure sua conta RetroAchievements em Configurações.", 9, MUTED, false));
        int shown = 0;
        for (LocalClassic.Achievement achievement : earned) {
            if (shown++ >= 100) break;
            LinearLayout row = row(); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(dp(13), dp(13), dp(13), dp(13)); row.setBackground(background(SURFACE, 3, LINE, 1));
            row.addView(achievementBadge(achievement.unlocked, achievement.badgeUrl()), margins(40, 0, 10, 0, 40));
            LinearLayout copy = column(); copy.addView(text(achievement.title, 11, achievement.unlocked ? TEXT : MUTED, true));
            if (!achievement.description.isEmpty()) copy.addView(text(achievement.description, 8, MUTED, false), margins(-1, 4, -1, 0));
            row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
            if (achievement.points > 0) row.addView(text(achievement.points + " PTS", 7, achievement.unlocked ? ACCENT : MUTED, true));
            page.addView(row, margins(-1, 5, -1, 0));
        }
        page.addView(space(28)); setScreen("classic-details", scroll);
    }

    private void showClassicSettings() {
        ScrollView scroll = scroll(); LinearLayout page = page(); scroll.addView(page);
        page.addView(backHeader("CLASSICS NO ANDROID", () -> navigate(classicSettingsReturnScreen)));
        page.addView(text("RetroArch e RetroAchievements", 25, TEXT, true), margins(-1, 22, -1, 6));
        page.addView(text("Configuração equivalente ao CLASSICS Everywhere do iPhone, adaptada ao armazenamento do Android.", 10, MUTED, false));

        page.addView(sectionHeading("1 · PASTA DE ROMS", "", null), margins(-1, 28, -1, 10));
        page.addView(text(classicsRepository.romFolderConfigured() ? "Autorizada: " + classicsRepository.romFolderName() : "Nenhuma pasta autorizada.", 10, TEXT, true));
        Button roms = primaryButton(classicsRepository.romFolderConfigured() ? "TROCAR PASTA DE ROMS" : "SELECIONAR PASTA DE ROMS"); roms.setOnClickListener(v -> chooseTree(REQUEST_ROM_TREE));
        page.addView(roms, margins(-1, 10, -1, 0, 47));

        page.addView(sectionHeading("2 · RETROARCH", "", null), margins(-1, 28, -1, 10));
        page.addView(text("O BRUMCLASSICS+ envia a URI autorizada da ROM e o núcleo sugerido ao RetroArch. Para formatos ambíguos, abra o conteúdo pelo próprio emulador.", 9, MUTED, false));
        Button openRetro = button("ABRIR RETROARCH"); openRetro.setTextColor(ACCENT); openRetro.setBackground(background(SURFACE, 3, ACCENT, 1)); openRetro.setOnClickListener(v -> openRetroArchMenu());
        page.addView(openRetro, margins(-1, 10, -1, 0, 46));

        page.addView(sectionHeading("3 · RETROACHIEVEMENTS", "", null), margins(-1, 28, -1, 10));
        boolean hasToken = !classicsRepository.raRuntimeToken().isEmpty();
        page.addView(text("A Web API Key consulta catálogo. Para desbloqueio em tempo real no BRUM Core, autentique abaixo (somente o token é protegido pelo Android Keystore, nunca a senha). Status: " + (hasToken ? "token ativo (Softcore)" : "não autenticado"), 9, MUTED, false));
        EditText username = pairingField("USUÁRIO RETROACHIEVEMENTS", classicsRepository.raUsername());
        EditText apiKey = pairingField("WEB API KEY", classicsRepository.raKey()); apiKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText runtimePass = pairingField("SENHA RETROACHIEVEMENTS (NÃO SALVA)", ""); runtimePass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        page.addView(username, margins(-1, 12, -1, 8, 48)); page.addView(apiKey, new LinearLayout.LayoutParams(-1, dp(48)));
        page.addView(runtimePass, margins(-1, 8, -1, 0, 48));
        Button saveAccount = primaryButton("SALVAR WEB API KEY"); saveAccount.setOnClickListener(v -> {
            try { classicsRepository.configureRetroAchievements(username.getText().toString(), apiKey.getText().toString()); Toast.makeText(this, "Conta salva com proteção do Android Keystore.", Toast.LENGTH_LONG).show(); }
            catch (Exception error) { Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show(); }
        }); page.addView(saveAccount, margins(-1, 10, -1, 0, 47));
        Button loginRuntime = button(hasToken ? "RENOVAR TOKEN DO RUNTIME" : "ENTRAR PARA CONQUISTAS NO JOGO");
        loginRuntime.setTextColor(ACCENT); loginRuntime.setBackground(background(SURFACE, 3, ACCENT, 1));
        loginRuntime.setOnClickListener(v -> {
            String u = username.getText().toString().trim();
            String p = runtimePass.getText().toString();
            runtimePass.setText("");
            modelExecutor.execute(() -> {
                try {
                    String canon = classicsRepository.loginRetroAchievementsRuntime(u, p);
                    handler.post(() -> {
                        Toast.makeText(this, "Token RetroAchievements salvo para " + canon + " (Softcore).", Toast.LENGTH_LONG).show();
                        showClassicSettings();
                    });
                } catch (Exception err) {
                    handler.post(() -> Toast.makeText(this, err.getMessage(), Toast.LENGTH_LONG).show());
                }
            });
        });
        page.addView(loginRuntime, margins(-1, 8, -1, 0, 46));

        page.addView(sectionHeading("4 · HORAS OFFLINE", "", null), margins(-1, 28, -1, 10));
        page.addView(text("Recomendado: no RetroArch ative Save runtime log (aggregate) e selecione abaixo a pasta Runtime Logs. Sem ela, usamos o intervalo entre sair para o emulador e voltar ao BRUMCLASSICS+.", 9, MUTED, false));
        page.addView(text(classicsRepository.runtimeFolderConfigured() ? "Autorizada: " + classicsRepository.runtimeFolderName() : "Cronômetro de contingência ativo.", 9, TEXT, true), margins(-1, 8, -1, 0));
        Button logs = button(classicsRepository.runtimeFolderConfigured() ? "REAUTORIZAR PASTA DE LOGS" : "AUTORIZAR PASTA DE LOGS"); logs.setTextColor(ACCENT); logs.setBackground(background(SURFACE, 3, ACCENT, 1)); logs.setOnClickListener(v -> chooseTree(REQUEST_RUNTIME_TREE));
        page.addView(logs, margins(-1, 10, -1, 0, 46)); page.addView(space(28)); setScreen("classic-settings", scroll);
    }

    private void chooseTree(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        startActivityForResult(intent, requestCode);
    }

    private void syncAllClassicsIfDue() {
        android.content.SharedPreferences state = getSharedPreferences("brum_classics_android", MODE_PRIVATE);
        long now = System.currentTimeMillis(); if (now - state.getLong("last_auto_sync", 0L) < 60_000L) return;
        state.edit().putLong("last_auto_sync", now).apply();
        for (LocalClassic game : classicsRepository.all()) {
            if (game.raGameId > 0 || game.creditedSeconds > game.acknowledgedSeconds) syncClassic(game, false);
        }
    }

    private void editClassicLinks(LocalClassic game) {
        LinearLayout form = column(); form.setPadding(dp(18), dp(4), dp(18), 0);
        EditText raId = pairingField("ID DO JOGO NO RETROACHIEVEMENTS", game.raGameId > 0 ? String.valueOf(game.raGameId) : ""); raId.setInputType(InputType.TYPE_CLASS_NUMBER);
        TextView linked = text(launcherGameFor(game) == null ? "Mesmo jogo no launcher: não vinculado" : "Mesmo jogo no launcher: " + launcherGameFor(game).title, 9, TEXT, true);
        Button choose = button("ESCOLHER JOGO DO LAUNCHER"); choose.setTextColor(ACCENT); choose.setBackground(background(SURFACE, 3, ACCENT, 1));
        final String[] selected = {game.launcherGameId}; choose.setOnClickListener(v -> chooseLauncherClassic(selected, linked));
        form.addView(raId, new LinearLayout.LayoutParams(-1, dp(48))); form.addView(linked, margins(-1, 12, -1, 7)); form.addView(choose, new LinearLayout.LayoutParams(-1, dp(44)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("VÍNCULOS · " + game.title).setView(form).setNegativeButton("CANCELAR", null).setPositiveButton("SALVAR", null).create();
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try { int id = raId.getText().toString().trim().isEmpty() ? 0 : Integer.parseInt(raId.getText().toString().trim()); classicsRepository.updateLinks(game.id, id, selected[0]); dialog.dismiss(); if ("gaming-classic-details".equals(currentScreen) || "gaming-unified-details".equals(currentScreen)) refreshCurrentScreen(); else showClassicDetails(classicsRepository.find(game.id)); }
                catch (Exception error) { raId.setError("Informe um número válido."); }
            });
        });
        dialog.show();
    }

    private void chooseLauncherClassic(String[] selected, TextView label) {
        List<Game> classics = new ArrayList<>(); for (Game game : games) if (isClassicGame(game)) classics.add(game);
        String[] labels = new String[classics.size() + 1]; labels[0] = "Não vinculado"; int checked = 0;
        for (int index = 0; index < classics.size(); index++) { labels[index + 1] = classics.get(index).title + " · " + classics.get(index).platform; if (classics.get(index).id.equals(selected[0])) checked = index + 1; }
        final int initial = checked;
        showDarkDialog(new AlertDialog.Builder(this).setTitle("MESMO JOGO NO LAUNCHER").setSingleChoiceItems(labels, initial, (dialog, which) -> {
            selected[0] = which == 0 ? "" : classics.get(which - 1).id; label.setText(which == 0 ? "Mesmo jogo no launcher: não vinculado" : "Mesmo jogo no launcher: " + classics.get(which - 1).title); dialog.dismiss();
        }).setNegativeButton("CANCELAR", null).create());
    }

    private Game launcherGameFor(LocalClassic local) {
        if (local == null) return null;
        return GamingModeRules.launcherGameFor(local.title, local.systemId, local.launcherGameId, games);
    }

    private String classicPathHint(LocalClassic game) {
        return game.relativePath != null && !game.relativePath.isEmpty() ? game.relativePath : game.filename;
    }

    private boolean isPspClassic(LocalClassic game) {
        return "psp".equalsIgnoreCase(game.systemId) || CoreRegistry.PPSSPP == CoreRegistry.integratedCore(game.systemId, classicPathHint(game));
    }

    private void launchLocalClassic(LocalClassic game) {
        Game launcherGame = launcherGameFor(game);
        try { if (game.launcherGameId.isEmpty() && launcherGame != null) classicsRepository.updateLinks(game.id, game.raGameId, launcherGame.id); }
        catch (Exception ignored) {}
        String pathHint = classicPathHint(game);
        if (CoreRegistry.supportsIntegrated(game.systemId, pathHint)) { startIntegratedClassic(game); return; }
        if ((game.systemId == null || game.systemId.isEmpty()) && "iso".equals(ClassicsRules.extension(game.filename))) {
            Toast.makeText(this, "Identificando imagem ISO…", Toast.LENGTH_SHORT).show();
            modelExecutor.execute(() -> {
                String resolved = "";
                LocalClassic updated = game;
                try {
                    resolved = classicsRepository.resolveSystemId(game);
                    LocalClassic found = classicsRepository.find(game.id);
                    if (found != null) updated = found;
                } catch (Exception ignored) {}
                final String detectedSystem = resolved;
                final LocalClassic target = updated;
                handler.post(() -> {
                    if (CoreRegistry.supportsIntegrated(detectedSystem, classicPathHint(target))) {
                        startIntegratedClassic(target);
                    } else {
                        launchViaRetroArch(target);
                    }
                });
            });
            return;
        }
        launchViaRetroArch(game);
    }

    private void launchViaRetroArch(LocalClassic game) {
        List<String> packages = installedRetroArchPackages();
        if (packages.isEmpty()) { showDarkDialog(new AlertDialog.Builder(this).setTitle("RetroArch não encontrado").setMessage("Instale o RetroArch oficial e tente novamente.").setPositiveButton("ABRIR SITE", (d, w) -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.retroarch.com/?page=platforms")))).setNegativeButton("CANCELAR", null).create()); return; }
        String preferred = getSharedPreferences("brum_classics_android", MODE_PRIVATE).getString("retroarch_package", "");
        if (packages.contains(preferred)) { startRetroArch(game, preferred); return; }
        if (packages.size() == 1) { getSharedPreferences("brum_classics_android", MODE_PRIVATE).edit().putString("retroarch_package", packages.get(0)).apply(); startRetroArch(game, packages.get(0)); return; }
        String[] labels = new String[packages.size()]; for (int i = 0; i < packages.size(); i++) labels[i] = retroArchLabel(packages.get(i));
        showDarkDialog(new AlertDialog.Builder(this).setTitle("ESCOLHA O RETROARCH").setItems(labels, (d, which) -> { String selected = packages.get(which); getSharedPreferences("brum_classics_android", MODE_PRIVATE).edit().putString("retroarch_package", selected).apply(); startRetroArch(game, selected); }).create());
    }

    private LinearLayout gamingActionTriplet(
            String playLabel, View.OnClickListener onPlay,
            String gamepadLabel, View.OnClickListener onGamepad,
            String multiLabel, View.OnClickListener onMulti) {
        LinearLayout bar = row();
        Button play = primaryButton(playLabel);
        play.setOnClickListener(onPlay);
        Button pad = gamingAction(gamepadLabel, false, onGamepad);
        Button multi = gamingAction(multiLabel, false, onMulti);
        for (Button item : new Button[]{play, pad, multi}) {
            item.setTextSize(11.5f);
            item.setSingleLine(false);
            item.setMaxLines(2);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(6), dp(2), dp(6), dp(2));
        }
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, dp(52), 1f);
        p1.setMargins(0, 0, dp(6), 0);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(52), 1f);
        p2.setMargins(0, 0, dp(6), 0);
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0, dp(52), 1.3f);
        bar.addView(play, p1);
        bar.addView(pad, p2);
        bar.addView(multi, p3);
        return bar;
    }

    private void showLocalMultiplayerDialog(String gameTitle, Game pcGame, LocalClassic localClassic, String filename, boolean phoneCoopAvailable) {
        LinearLayout panel = gamingDialogPanel();
        panel.addView(text("Multijogador Local no PC (LAN)", 15, TEXT, true));
        panel.addView(text("Abre o jogo no computador em modo multijogador e conecta este celular como controle virtual.",
                12, Color.rgb(173, 180, 190), false), margins(-1, 4, -1, 10));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Multijogador · " + gameTitle)
                .setView(panel).setNegativeButton("Fechar", null).create();
        panel.addView(gamingAction("PC (Jogador 1) + Este celular (Jogador 2)", true, v -> {
            dialog.dismiss();
            launchGamepadOnPC(pcGame, filename, gameTitle, 2, "pc1-mobile2", 2, null);
        }), margins(-1, 0, -1, 8, 44));
        panel.addView(gamingAction("Este celular (Jogador 1) + PC (Jogador 2)", false, v -> {
            dialog.dismiss();
            launchGamepadOnPC(pcGame, filename, gameTitle, 2, "mobile1-pc2", 1, null);
        }), margins(-1, 0, -1, 8, 44));
        panel.addView(gamingAction("2 celulares no Wi-Fi (P1 e P2)", false, v -> {
            dialog.dismiss();
            launchGamepadOnPC(pcGame, filename, gameTitle, 2, "dual-mobile", 1, null);
        }), margins(-1, 0, -1, 12, 44));
        if (phoneCoopAvailable && localClassic != null) {
            panel.addView(text("Multijogador neste celular (Offline)", 15, TEXT, true), margins(-1, 4, -1, 4));
            panel.addView(gamingAction("Controles conectados (Virtual = P1)", false, v -> {
                dialog.dismiss();
                startIntegratedClassic(localClassic, 0);
            }), margins(-1, 0, -1, 8, 44));
            panel.addView(gamingAction("Bluetooth P1 + Tela do celular P2", false, v -> {
                dialog.dismiss();
                startIntegratedClassic(localClassic, 1);
            }), margins(-1, 0, -1, 0, 44));
        }
        showDarkDialog(dialog);
    }

    private void launchGamepadOnPC(Game pcGame, String filename, String title, int players, String hybridMode, int myPlayerNumber, TextView statusTarget) {
        if (!"connected".equals(syncState)) {
            Toast.makeText(this, "Computador offline. Abrindo conexão manual Gamepad MURB.", Toast.LENGTH_SHORT).show();
            showMurbRemoteDialog();
            return;
        }
        if (statusTarget != null) {
            statusTarget.setText("ABRINDO NO COMPUTADOR + JOYSTICK VIRTUAL...");
            statusTarget.setTextColor(ACCENT);
        } else {
            Toast.makeText(this, "Abrindo " + title + " no computador…", Toast.LENGTH_SHORT).show();
        }
        bridgeClient.launchGamepad(pcGame, filename, title, "new", players, hybridMode, new BridgeClient.BCardCallback() {
            @Override public void onResult(org.json.JSONObject result) {
                bridgeClient.fetchSnapshot();
                org.json.JSONObject remote = result.optJSONObject("remoteGamepad");
                String qr = remote == null ? "" : remote.optString("qrUri", "");
                String p2Qr = remote == null ? "" : remote.optString("p2QrUri", "");
                com.brumclassics.mobile.murb.MurbRemoteClient.PairingTarget target = com.brumclassics.mobile.murb.MurbRemoteClient.parseUri(qr);
                String host = target != null ? target.host : (remote == null ? "" : remote.optString("host", ""));
                String pairedHost = bridgeClient.pairedHost();
                if (pairedHost != null && !pairedHost.isEmpty() && !"127.0.0.1".equals(pairedHost) && !"0.0.0.0".equals(pairedHost)) {
                    host = pairedHost;
                } else if (host.isEmpty() || "127.0.0.1".equals(host) || "0.0.0.0".equals(host)) {
                    host = pairedHost == null ? "" : pairedHost;
                }
                int port = target != null ? target.port : (remote == null ? 8089 : remote.optInt("port", 8089));
                String token = target != null ? target.token : (remote == null ? "" : remote.optString("token", ""));
                String sys = target != null ? target.system : com.brumclassics.mobile.murb.MurbRemoteClient.normalizeSystem(remote == null ? "gamepad" : remote.optString("system", "gamepad"));
                if (host != null && !host.isEmpty() && token != null && !token.isEmpty()) {
                    if (statusTarget != null) statusTarget.setText("JOGO ABERTO NO COMPUTADOR");
                    murbTokenStore.save(MurbTokenStore.NAMESPACE_REMOTE, host, port, token, sys, title);
                    startActivity(com.brumclassics.mobile.murb.MurbRemoteGamepadActivity.intent(
                            MainActivity.this, host, port, token, sys, title, myPlayerNumber, p2Qr));
                    UiMotion.applyStartTransition(MainActivity.this);
                } else {
                    if (statusTarget != null) statusTarget.setText("JOGO ABERTO · CONECTE VIA MURB MANUAL");
                    showMurbRemoteDialog();
                }
            }
            @Override public void onError(String safeMessage) {
                if (statusTarget != null) {
                    statusTarget.setText(safeMessage.toUpperCase(Locale.ROOT));
                    statusTarget.setTextColor(Color.rgb(255, 118, 118));
                }
                Toast.makeText(MainActivity.this, safeMessage, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void markPendingPspSave(String gameId, boolean pending) throws java.io.IOException {
        markPendingPspSave(gameId, bridgeClient == null ? null : bridgeClient.serverFingerprint(), pending);
    }
    private void markPendingPspSave(String gameId, String fingerprint, boolean pending) throws java.io.IOException {
        android.content.SharedPreferences prefs = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE);
        synchronized (PSP_AUTO_QUEUE_LOCK) {
            Set<String> ids = PspAutoSaveSync.updatePending(prefs.getStringSet(PSP_AUTO_PENDING, java.util.Collections.emptySet()), fingerprint, gameId, pending);
            if (!prefs.edit().putStringSet(PSP_AUTO_PENDING, ids).commit()) throw new java.io.IOException("Não foi possível guardar a pendência de Save Sync PSP.");
        }
    }
    private List<String> pendingPspSaveIds() {
        return pendingPspSaveIds(bridgeClient == null ? null : bridgeClient.serverFingerprint());
    }
    private List<String> pendingPspSaveIds(String fingerprint) {
        synchronized (PSP_AUTO_QUEUE_LOCK) {
            List<String> result = new ArrayList<>();
            for (String entry : getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).getStringSet(PSP_AUTO_PENDING, java.util.Collections.emptySet())) {
                String gameId = PspAutoSaveSync.pendingGame(entry, fingerprint);
                if (gameId != null) result.add(gameId);
            }
            java.util.Collections.sort(result); return result;
        }
    }
    private String pspAutoStatusKey(String gameId, String fingerprint) {
        String key = PspAutoSaveSync.pendingKey(fingerprint, gameId);
        return "psp_auto_status_" + (key == null ? "unowned|" + gameId : key);
    }
    private void reportAutomaticPspSave(LocalClassic game, String fingerprint, String message, boolean announce) {
        android.content.SharedPreferences prefs = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE);
        String key = pspAutoStatusKey(game.id, fingerprint);
        boolean changed = !message.equals(prefs.getString(key, ""));
        prefs.edit().putString(key, message).apply();
        if (announce && changed) handler.post(() -> {
            if (!isFinishing() && !isDestroyed() && pspAutoForeground) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }
    /** Runs on the model worker, before launch or after the native core has stopped. */
    private void syncAutomaticPspSave(LocalClassic game, boolean announce) {
        syncAutomaticPspSave(game, announce, bridgeClient == null ? null : bridgeClient.serverFingerprint());
    }
    private void syncAutomaticPspSave(LocalClassic game, boolean announce, String fingerprint) {
        android.content.SharedPreferences prefs = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE);
        if (!prefs.getBoolean("auto_save_sync", true)) return;
        try {
            markPendingPspSave(game.id, fingerprint, true);
            if (!bridgeClient.isConfigured() || !"connected".equals(syncState)) {
                reportAutomaticPspSave(game, fingerprint, "Save PSP local preservado; será sincronizado quando reconectar ao PC.", announce);
                return;
            }
            String identity = classicsRepository.preparePspSaveSyncIdentity(game);
            Game linked = launcherGameFor(game);
            PspSaveSyncClient client = bridgeClient.pspSaves();
            if (fingerprint == null || !fingerprint.equalsIgnoreCase(client.fingerprint()) || !client.isCurrentPairing())
                throw new java.io.IOException("O computador pareado mudou; a pendência anterior foi preservada.");
            PspSaveSyncClient.AutomaticResult result = client.automatic(identity, linked == null ? game.launcherGameId : linked.id);
            if (!bridgeClient.isConfigured() || !client.isCurrentPairing() || !fingerprint.equalsIgnoreCase(bridgeClient.serverFingerprint()))
                throw new java.io.IOException("O pareamento mudou após a transferência; pendência anterior preservada.");
            if (result.completed) markPendingPspSave(game.id, fingerprint, false);
            reportAutomaticPspSave(game, fingerprint, result.message, announce);
        } catch (Exception error) {
            String message = error instanceof PspSaveSyncClient.Conflict ? error.getMessage()
                    : "Save PSP preservado; sincronização pendente: " + (error.getMessage() == null ? "falha de conexão" : error.getMessage());
            reportAutomaticPspSave(game, fingerprint, message, announce);
        }
    }
    private void retryPendingPspSaves() {
        handler.removeCallbacks(pspAutoRetry);
        if (!pspAutoForeground || isFinishing() || isDestroyed() || classicsRepository == null || bridgeClient == null ||
                !getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).getBoolean("auto_save_sync", true)) return;
        if (!integratedLaunchPending && !pspSaveBusy && bridgeClient.isConfigured() && "connected".equals(syncState) &&
                pspAutoRetryQueued.compareAndSet(false, true)) {
            try { modelExecutor.execute(() -> {
                try {
                    String fingerprint = bridgeClient.serverFingerprint();
                    List<String> ids = pendingPspSaveIds(fingerprint);
                    int count = Math.min(4, ids.size());
                    for (int i = 0; i < count && pspAutoForeground && !integratedLaunchPending && !pspSaveBusy; i++) {
                        String id = ids.get((pspAutoRetryCursor + i) % ids.size());
                        LocalClassic game = classicsRepository.find(id);
                        if (!fingerprint.equalsIgnoreCase(bridgeClient.serverFingerprint())) break;
                        if (game != null && "psp".equalsIgnoreCase(game.systemId)) syncAutomaticPspSave(game, false, fingerprint);
                    }
                    if (!ids.isEmpty()) pspAutoRetryCursor = (pspAutoRetryCursor + count) % ids.size();
                } finally { pspAutoRetryQueued.set(false); }
            }); } catch (java.util.concurrent.RejectedExecutionException ignored) { pspAutoRetryQueued.set(false); }
        }
        if (!pendingPspSaveIds().isEmpty() && pspAutoForeground) handler.postDelayed(pspAutoRetry, 30_000);
    }

    /** Enqueues or pushes the native battery save (.srm) right after integrated emulation exits. */
    private void handlePostEmulatorNativeSaveSync(LocalClassic game) {
        if (game == null || "psp".equalsIgnoreCase(game.systemId) || nativeAutoSaveQueue == null) return;
        try {
            IntegratedEmulatorLaunch target = classicsRepository.prepareSaveSyncTarget(game);
            if (target.saveFile == null || !target.saveFile.isFile() || target.saveFile.length() <= 0) return;
            Game linked = launcherGameFor(game);
            String linkedGameId = linked != null ? linked.id : game.launcherGameId;
            String saveSha = "";
            try { saveSha = NativeSaveSync.sha256Hex(target.saveFile); } catch (Exception ignored) {}
            NativeAutoSaveQueue.Entry entry = new NativeAutoSaveQueue.Entry(
                    target.canonicalGameId,
                    linkedGameId,
                    target.title,
                    target.systemId,
                    target.coreId,
                    target.coreVersion,
                    target.saveFile.getAbsolutePath(),
                    target.manifestFile == null ? "" : target.manifestFile.getAbsolutePath(),
                    saveSha,
                    System.currentTimeMillis(),
                    0, 0L, 0L, false, ""
            );
            if (bridgeClient == null || !bridgeClient.isConfigured() || !"connected".equals(syncState)) {
                nativeAutoSaveQueue.enqueue(entry);
                return;
            }
            try {
                BridgeClient.NativeSaveSyncResult pushResult = bridgeClient.syncNativeSaveBlocking(target, linkedGameId, false, null, 3000);
                String status = pushResult == null || pushResult.status == null ? "" : pushResult.status;
                if ("synced".equals(status) || "up-to-date".equals(status)) {
                    nativeAutoSaveQueue.remove(entry.canonicalGameId);
                } else if ("conflict".equals(status) || "quarantined".equals(status)) {
                    nativeAutoSaveQueue.enqueue(entry);
                    nativeAutoSaveQueue.markConflict(entry.canonicalGameId, pushResult.message, System.currentTimeMillis());
                    handler.post(() -> Toast.makeText(this, "Conflito no Auto Save Sync — resolva no Perfil ou nos detalhes do jogo.", Toast.LENGTH_LONG).show());
                } else {
                    nativeAutoSaveQueue.enqueue(entry);
                    nativeAutoSaveQueue.markFailed(entry.canonicalGameId, pushResult == null ? "Resposta inesperada." : pushResult.message, System.currentTimeMillis());
                }
            } catch (Exception pushError) {
                nativeAutoSaveQueue.enqueue(entry);
                nativeAutoSaveQueue.markFailed(entry.canonicalGameId,
                        pushError.getMessage() == null ? "Falha ao sincronizar save nativo." : pushError.getMessage(),
                        System.currentTimeMillis());
            }
        } catch (Exception ignored) {}
    }

    private void retryPendingNativeSaves() {
        handler.removeCallbacks(nativeAutoRetry);
        if (!pspAutoForeground || isFinishing() || isDestroyed() || nativeAutoSaveQueue == null || bridgeClient == null
                || !getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).getBoolean("auto_save_sync", true)) return;
        if (!integratedLaunchPending && bridgeClient.isConfigured() && "connected".equals(syncState)
                && !nativeAutoSaveQueue.dueEntries(System.currentTimeMillis()).isEmpty()) {
            drainNativeSaveQueueAsync(false);
        }
        if (nativeAutoSaveQueue.pendingCount() > 0 && pspAutoForeground) {
            handler.postDelayed(nativeAutoRetry, 30_000);
        }
    }

    private void drainNativeSaveQueueAsync(boolean announce) {
        if (nativeAutoSaveQueue == null || bridgeClient == null || !bridgeClient.isConfigured() || !"connected".equals(syncState)) {
            if (announce) Toast.makeText(this, "Conecte ao PC para sincronizar a fila de saves.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!nativeAutoRetryQueued.compareAndSet(false, true)) return;
        bridgeClient.syncPendingNativeSaves(nativeAutoSaveQueue, new BridgeClient.NativeSaveQueueCallback() {
            @Override public void onComplete(int syncedCount, int conflictCount, int failedCount) {
                nativeAutoRetryQueued.set(false);
                if (conflictCount > 0) tuchoAssistant.react(TuchoState.Event.SAVE_CONFLICT);
                else if (failedCount > 0) tuchoAssistant.react(TuchoState.Event.PROBLEM);
                else if (syncedCount > 0) tuchoAssistant.react(TuchoState.Event.SAVE_SYNCED);
                if (announce) {
                    if (syncedCount == 0 && conflictCount == 0 && failedCount == 0) {
                        Toast.makeText(MainActivity.this, "Nenhum save nativo pendente na fila.", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(MainActivity.this,
                                "Saves: " + syncedCount + " sincronizado(s), " + conflictCount + " conflito(s), " + failedCount + " pendente(s).",
                                Toast.LENGTH_LONG).show();
                    }
                }
                if ("settings".equals(currentScreen)) showSettings();
                else if ("profile".equals(currentScreen)) showProfile();
            }

            @Override public void onError(String safeMessage) {
                nativeAutoRetryQueued.set(false);
                if (announce && safeMessage != null && !safeMessage.isEmpty()) {
                    Toast.makeText(MainActivity.this, safeMessage, Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void launchQrScanner(int requestCode, String mode) {
        startActivityForResult(QrScannerActivity.intent(this, mode), requestCode);
        UiMotion.applyStartTransition(this);
    }

    private String extractQrResult(Intent data) {
        if (data == null) return "";
        String value = data.getStringExtra(QrScannerActivity.EXTRA_RESULT);
        if (value == null || value.trim().isEmpty()) value = data.getStringExtra("SCAN_RESULT");
        return value == null ? "" : value.trim();
    }

    private boolean handleScannedPairUri(String raw) {
        if (raw == null || raw.trim().isEmpty()) return false;
        try {
            Uri uri = Uri.parse(raw.trim());
            if (!"brumclassics".equalsIgnoreCase(uri.getScheme()) || !"pair".equalsIgnoreCase(uri.getHost())) {
                return false;
            }
            String host = uri.getQueryParameter("host");
            String code = uri.getQueryParameter("code");
            String pin = uri.getQueryParameter("pin");
            int port = 46991;
            try { port = Integer.parseInt(uri.getQueryParameter("port")); } catch (Exception ignored) {}
            String safeHost = host == null ? "" : host.trim();
            String safeCode = code == null ? "" : code.trim();
            String safePin = pin == null ? "" : pin.trim();
            boolean shouldAutoConnect = !safeHost.isEmpty() && safeCode.matches("\\d{6}") && !safePin.isEmpty();
            showPairDialog(safeHost, uri.getQueryParameters("alt"), port,
                    safeCode, safePin, shouldAutoConnect);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private int connectionDotColor() {
        MobileSyncState.ConnectionDotState dotState = MobileSyncState.resolveConnectionDot(
                syncState, bridgeClient != null && bridgeClient.isConfigured());
        if (dotState == MobileSyncState.ConnectionDotState.GREEN) return ACCENT;
        if (dotState == MobileSyncState.ConnectionDotState.AMBER) return Color.rgb(250, 204, 21);
        return Color.rgb(239, 68, 68);
    }

    private String connectionDotDescription() {
        if (SnapshotResilienceRules.PROFILE_LOCKED_STATUS.equals(syncState)) return "Perfil bloqueado no PC";
        MobileSyncState.ConnectionDotState dotState = MobileSyncState.resolveConnectionDot(
                syncState, bridgeClient != null && bridgeClient.isConfigured());
        if (dotState == MobileSyncState.ConnectionDotState.GREEN) return "PC conectado";
        if (dotState == MobileSyncState.ConnectionDotState.AMBER) return "Reconectando ao PC";
        return "PC offline";
    }

    private View connectionDotView() {
        int color = connectionDotColor();
        FrameLayout box = new FrameLayout(this);
        box.setTag("brum_connection_dot");
        box.setContentDescription(connectionDotDescription());
        int outerPx = dp(16);
        int innerPx = dp(8);
        View halo = new View(this);
        android.graphics.drawable.GradientDrawable haloBg = new android.graphics.drawable.GradientDrawable();
        haloBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        haloBg.setColor(Color.argb(68, Color.red(color), Color.green(color), Color.blue(color)));
        halo.setBackground(haloBg);
        FrameLayout.LayoutParams haloLp = new FrameLayout.LayoutParams(outerPx, outerPx, Gravity.CENTER);
        box.addView(halo, haloLp);

        View core = new View(this);
        android.graphics.drawable.GradientDrawable coreBg = new android.graphics.drawable.GradientDrawable();
        coreBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        coreBg.setColor(color);
        core.setBackground(coreBg);
        FrameLayout.LayoutParams coreLp = new FrameLayout.LayoutParams(innerPx, innerPx, Gravity.CENTER);
        box.addView(core, coreLp);
        return box;
    }

    private void updateConnectionDots() {
        if (content == null) return;
        updateConnectionDotsInTree(content, connectionDotColor(), connectionDotDescription());
    }

    private void updateConnectionDotsInTree(View view, int color, String desc) {
        if (view == null) return;
        Object tag = view.getTag();
        if ("brum_connection_dot".equals(tag) && view instanceof FrameLayout) {
            FrameLayout box = (FrameLayout) view;
            box.setContentDescription(desc);
            if (box.getChildCount() >= 2) {
                android.graphics.drawable.GradientDrawable haloBg = new android.graphics.drawable.GradientDrawable();
                haloBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                haloBg.setColor(Color.argb(68, Color.red(color), Color.green(color), Color.blue(color)));
                box.getChildAt(0).setBackground(haloBg);

                android.graphics.drawable.GradientDrawable coreBg = new android.graphics.drawable.GradientDrawable();
                coreBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                coreBg.setColor(color);
                box.getChildAt(1).setBackground(coreBg);
            }
        } else if ("brum_connection_label".equals(tag) && view instanceof TextView) {
            TextView tv = (TextView) view;
            tv.setText(desc);
            tv.setTextColor("connected".equals(syncState) ? ACCENT : ("connecting".equals(syncState) ? Color.rgb(250, 204, 21) : MUTED));
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                updateConnectionDotsInTree(vg.getChildAt(i), color, desc);
            }
        }
    }

    private ImageButton topBarIconButton(Drawable drawable, String description, View.OnClickListener listener) {
        ImageButton btn = new ImageButton(this);
        btn.setImageDrawable(drawable);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setContentDescription(description);
        btn.setPadding(dp(8), dp(8), dp(8), dp(8));
        btn.setBackground(interactiveBackground(SURFACE, 9, LINE, 1, Color.argb(48, 157, 255, 59)));
        btn.setColorFilter(TEXT);
        btn.setFocusable(true);
        attachPressScale(btn);
        btn.setOnClickListener(listener);
        return btn;
    }

    private static final class TopBarGlyphDrawable extends Drawable {
        static final int GLYPH_PROFILE = 1;
        static final int GLYPH_QR = 2;
        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        TopBarGlyphDrawable(int kind, int color, float density) {
            this.kind = kind;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, 1.8f * density));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float w = b.width();
            float h = b.height();
            if (w <= 0 || h <= 0) return;
            float l = b.left;
            float t = b.top;
            if (kind == GLYPH_PROFILE) {
                canvas.drawCircle(l + w * 0.5f, t + h * 0.34f, Math.min(w, h) * 0.19f, paint);
                android.graphics.RectF arc = new android.graphics.RectF(
                        l + w * 0.2f, t + h * 0.56f, l + w * 0.8f, t + h * 1.02f);
                canvas.drawArc(arc, 185f, 170f, false, paint);
            } else if (kind == GLYPH_QR) {
                float pad = w * 0.16f;
                float q = w * 0.24f;
                canvas.drawRect(l + pad, t + pad, l + pad + q, t + pad + q, paint);
                canvas.drawRect(l + w - pad - q, t + pad, l + w - pad, t + pad + q, paint);
                canvas.drawRect(l + pad, t + h - pad - q, l + pad + q, t + h - pad, paint);
                canvas.drawPoint(l + w - pad - q * 0.5f, t + h - pad - q * 0.5f, paint);
                canvas.drawLine(l + w * 0.55f, t + h * 0.56f, l + w - pad, t + h - pad, paint);
            }
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private boolean hasConnectedPhysicalController() {
        InputManager manager = getSystemService(InputManager.class);
        if (manager == null) return false;
        for (int id : manager.getInputDeviceIds()) {
            InputDevice device = manager.getInputDevice(id);
            if (device == null || device.isVirtual() || (Build.VERSION.SDK_INT >= 27 && !device.isEnabled())) continue;
            if (device.supportsSource(InputDevice.SOURCE_GAMEPAD) || device.supportsSource(InputDevice.SOURCE_JOYSTICK)) {
                return true;
            }
        }
        return false;
    }

    private GamingModeCatalog.Favorites loadGamingFavorites() {
        String raw = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).getString(PREFS_GAMING_FAVORITES_KEY, "");
        return GamingModeCatalog.Favorites.parse(raw);
    }

    private void saveGamingFavorites(GamingModeCatalog.Favorites favorites) {
        getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).edit()
                .putString(PREFS_GAMING_FAVORITES_KEY, favorites == null ? "" : favorites.serialize())
                .apply();
    }

    private void toggleGamingDescriptorFavorite(String key) {
        if (key == null || key.isEmpty()) return;
        GamingModeCatalog.Favorites updated = loadGamingFavorites().toggled(key);
        saveGamingFavorites(updated);
    }

    private File resolveLocalRomFile(LocalClassic game) throws Exception {
        if (game == null || game.uri == null || game.uri.isEmpty()) {
            throw new IllegalStateException("ROM local indisponível.");
        }
        if (game.uri.startsWith("file://")) {
            String path = Uri.parse(game.uri).getPath();
            if (path != null) {
                File f = new File(path);
                if (f.isFile()) return f;
            }
        } else if (game.uri.startsWith("/")) {
            File f = new File(game.uri);
            if (f.isFile()) return f;
        }
        LocalClassic resolved = game;
        if (resolved.contentSha256 == null || resolved.contentSha256.isEmpty()) {
            if ("psp".equalsIgnoreCase(resolved.systemId)) {
                classicsRepository.preparePspSaveSyncIdentity(resolved);
            } else {
                classicsRepository.prepareSaveSyncTarget(resolved);
            }
            LocalClassic reloaded = classicsRepository.find(game.id);
            if (reloaded != null) resolved = reloaded;
        }
        String sha = resolved.contentSha256;
        if (sha == null || sha.isEmpty()) throw new IllegalStateException("Identidade SHA-256 da ROM ainda não preparada.");
        File playDir = new File(getCacheDir(), "integrated-play");
        if (!playDir.isDirectory() && !playDir.mkdirs()) throw new IllegalStateException("Falha ao criar cache temporário da ROM.");
        String ext = ClassicsRules.extension(resolved.filename);
        File target = new File(playDir, sha + (ext.isEmpty() ? "" : "." + ext));
        if (target.isFile() && (resolved.fileSize <= 0 || target.length() == resolved.fileSize)) {
            return target;
        }
        File temp = new File(playDir, sha + ".inspect.tmp");
        try (InputStream in = getContentResolver().openInputStream(Uri.parse(resolved.uri));
             FileOutputStream out = new FileOutputStream(temp)) {
            if (in == null) throw new IllegalStateException("O Android não liberou a leitura da ROM.");
            byte[] buf = new byte[512 * 1024];
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) out.write(buf, 0, n);
            }
            out.getFD().sync();
        } catch (Exception error) {
            temp.delete();
            throw error;
        }
        if (target.exists() && !target.delete()) { temp.delete(); throw new IllegalStateException("Falha ao atualizar cache da ROM."); }
        if (!temp.renameTo(target)) { temp.delete(); throw new IllegalStateException("Falha ao finalizar cópia local da ROM."); }
        return target;
    }

    private void copyDocumentTreeToTempDir(Uri treeUri, File stagingRoot) throws Exception {
        String rootId = DocumentsContract.getTreeDocumentId(treeUri);
        ArrayDeque<String[]> queue = new ArrayDeque<>();
        queue.add(new String[]{rootId, ""});
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
        };
        long totalBytes = 0L;
        int fileCount = 0;
        byte[] buf = new byte[64 * 1024];
        java.util.Set<String> visited = new java.util.HashSet<>();
        while (!queue.isEmpty()) {
            String[] node = queue.removeFirst();
            if (!visited.add(node[0])) continue;
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, node[0]);
            try (Cursor cursor = getContentResolver().query(childrenUri, projection, null, null, null)) {
                if (cursor == null) continue;
                while (cursor.moveToNext()) {
                    String docId = cursor.getString(0);
                    String name = cursor.getString(1);
                    String mime = cursor.getString(2);
                    long size = cursor.isNull(3) ? 0L : cursor.getLong(3);
                    if (name == null || name.isEmpty() || name.contains("..") || name.contains("/") || name.contains("\\")) continue;
                    String rel = node[1].isEmpty() ? name : node[1] + "/" + name;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        queue.addLast(new String[]{docId, rel});
                        continue;
                    }
                    fileCount++;
                    if (fileCount > PspTexturePackManager.MAX_FILE_COUNT) {
                        throw new IllegalStateException("Pasta excede o limite de " + PspTexturePackManager.MAX_FILE_COUNT + " arquivos.");
                    }
                    if (size > 0) totalBytes += size;
                    if (totalBytes > PspTexturePackManager.MAX_PACK_BYTES) {
                        throw new IllegalStateException("Pacote excede o limite máximo de 600 MB.");
                    }
                    File dest = new File(stagingRoot, rel);
                    if (!dest.getCanonicalPath().startsWith(stagingRoot.getCanonicalPath() + File.separator)) {
                        throw new IllegalStateException("Caminho inválido no pacote de texturas.");
                    }
                    File parent = dest.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                        throw new IllegalStateException("Falha ao criar pasta temporária de importação.");
                    }
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    try (InputStream in = getContentResolver().openInputStream(docUri);
                         FileOutputStream out = new FileOutputStream(dest)) {
                        if (in == null) continue;
                        int n;
                        long copied = 0L;
                        while ((n = in.read(buf)) >= 0) {
                            if (n > 0) {
                                copied += n;
                                if (size <= 0) totalBytes += n;
                                if (totalBytes > PspTexturePackManager.MAX_PACK_BYTES) {
                                    throw new IllegalStateException("Pacote excede o limite máximo de 600 MB.");
                                }
                                out.write(buf, 0, n);
                            }
                        }
                        if (size <= 0 && copied == 0) out.flush();
                    }
                }
            }
        }
    }

    private void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }

    private void importPspTexturePackFromTree(Uri treeUri, String discId, String discVersion, String gameId) {
        File staging = new File(getCacheDir(), "psp-tex-stage-" + UUID.randomUUID().toString());
        try {
            if (!staging.mkdirs()) throw new IllegalStateException("Não foi possível preparar pasta temporária.");
            copyDocumentTreeToTempDir(treeUri, staging);
            PspTexturePackManager mgr = PspTexturePackManager.forAppFilesDir(getFilesDir());
            PspTexturePackManager.StatusSnapshot result = mgr.importPack(staging, discId, discVersion);
            handler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(this, "Texturas HD importadas: " + result.label, Toast.LENGTH_LONG).show();
                LocalClassic classic = classicsRepository.find(gameId);
                if (classic != null) showPspTexturesDialog(classic);
            });
        } catch (Exception error) {
            handler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(this, error.getMessage() != null ? error.getMessage() : "Falha ao importar pacote de texturas.", Toast.LENGTH_LONG).show();
            });
        } finally {
            deleteRecursively(staging);
        }
    }

    private void openSettingsFrom(String returnScreen) {
        settingsReturnScreen = (returnScreen == null || returnScreen.isEmpty()) ? "home" : returnScreen;
        showSettings();
    }

    private void openClassicSettingsFrom(String returnScreen) {
        classicSettingsReturnScreen = (returnScreen == null || returnScreen.isEmpty()) ? "settings" : returnScreen;
        showClassicSettings();
    }

    private void openStatsFrom(String returnScreen) {
        statsReturnScreen = (returnScreen == null || returnScreen.isEmpty()) ? "profile" : returnScreen;
        showStats();
    }

    private interface PspWork<T> { T run() throws Exception; }
    private <T> void pspTask(Button button, TextView status, PspWork<T> work, java.util.function.Consumer<T> done,
                             java.util.function.Consumer<PspSaveSyncClient.Conflict> conflict) {
        if (pspSaveBusy || integratedLaunchPending) { status.setText("Feche o jogo e aguarde a preparação terminar antes de gerenciar saves PSP."); return; }
        pspSaveBusy = true; button.setEnabled(false); status.setText("Aguarde… Feche todos os emuladores no celular e todas as sessões PSP no PC.");
        modelExecutor.execute(() -> {
            try {
                T result = work.run();
                handler.post(() -> { pspSaveBusy = false; if (isFinishing() || isDestroyed()) return; button.setEnabled("connected".equals(syncState)); done.accept(result); });
            } catch (Exception error) {
                handler.post(() -> {
                    pspSaveBusy = false; if (isFinishing() || isDestroyed()) return; button.setEnabled("connected".equals(syncState)); status.setText(error.getMessage());
                    if (error instanceof PspSaveSyncClient.Conflict && conflict != null) conflict.accept((PspSaveSyncClient.Conflict) error);
                });
            }
        });
    }
    private void openPspSaves(LocalClassic game, Game linked, Button button, TextView status) {
        final PspSaveSyncClient client;
        try { client = bridgeClient.pspSaves(); }
        catch (java.io.IOException error) { status.setText("Não foi possível resolver a pasta privada do aplicativo."); return; }
        pspTask(button, status, () -> client.open(classicsRepository.preparePspSaveSyncIdentity(game), linked == null ? game.launcherGameId : linked.id), session -> {
            if (session.folder() != null) {
                status.setText("Pasta vinculada: " + session.folder() + ". O automático preserva divergências; escolha abaixo somente para transferência manual ou resolver conflito.");
                showDarkDialog(new AlertDialog.Builder(this).setTitle("Gerenciar save PSP · " + session.folder())
                        .setItems(new String[]{"Enviar deste celular para o PC", "Receber do PC neste celular"}, (dialog, which) ->
                                confirmPspTransfer(client, session, which == 0, button, status))
                        .setNeutralButton("Outra pasta", (dialog, which) -> showPspFolderChoices(game, client, session, button, status))
                        .setNegativeButton("Fechar", null).create());
                return;
            }
            showPspFolderChoices(game, client, session, button, status);
        }, null);
    }
    private void showPspFolderChoices(LocalClassic game, PspSaveSyncClient client, PspSaveSyncClient.Session session, Button button, TextView status) {
            java.util.LinkedHashMap<String, String> names = new java.util.LinkedHashMap<>();
            try {
                for (NativePspSaveTransfer.Folder f : session.localFolders)
                    names.put(f.name, f.name + " · celular: " + f.fileCount + " arquivos, " + f.sizeBytes + " bytes");
                for (int i = 0; i < session.pcFolders.length(); i++) {
                    org.json.JSONObject f = session.pcFolders.getJSONObject(i); String name = f.getString("name");
                    names.put(name, names.getOrDefault(name, name) + " · PC: " + f.getInt("fileCount") + " arquivos, " + f.getLong("sizeBytes") + " bytes");
                }
            } catch (Exception error) { status.setText(error.getMessage()); return; }
            List<String> folders = new ArrayList<>(names.keySet()); List<String> labels = new ArrayList<>(names.values());
            labels.add("Digitar o nome exato de outra pasta…");
            status.setText("Escolha explicitamente uma pasta para " + game.title + " · perfil " + session.profileId);
            showDarkDialog(new AlertDialog.Builder(this).setTitle("Pasta SAVEDATA · " + session.profileId)
                    .setItems(labels.toArray(new String[0]), (d, which) -> {
                        if (which < folders.size()) confirmPspBinding(game, client, session, folders.get(which), button, status);
                        else {
                            EditText input = new EditText(this); input.setSingleLine(true); input.setHint("Ex.: ULUS12345DATA");
                            showDarkDialog(new AlertDialog.Builder(this).setTitle("Nome da pasta PSP").setView(input)
                                    .setMessage("Use o nome exato. A pasta pode ainda não existir para receber um save. Nenhuma pasta será escolhida automaticamente.")
                                    .setPositiveButton("Escolher", (dialog, w) -> confirmPspBinding(game, client, session, input.getText().toString(), button, status))
                                    .setNegativeButton("Cancelar", null).create());
                        }
                    }).setNegativeButton("Cancelar", null).create());
    }
    private void confirmPspBinding(LocalClassic game, PspSaveSyncClient client, PspSaveSyncClient.Session session, String folder, Button button, TextView status) {
        showDarkDialog(new AlertDialog.Builder(this).setTitle("Associar pasta PSP?")
                .setMessage("Jogo: " + game.title + "\nPerfil: " + session.profileId + "\nPasta: " + folder + "\nPC: " + session.fingerprint +
                        "\n\nEsta associação usa a identidade verificada da ROM. Apenas esta pasta será transferida; as outras permanecem preservadas.")
                .setPositiveButton("Associar", (d, w) -> pspTask(button, status, () -> { client.bind(session, folder); return folder; }, bound -> {
                    if (getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).getBoolean("auto_save_sync", true)) {
                        status.setText("Pasta associada: " + bound + " · Save Sync automático configurado; transferência pendente.");
                        if (!client.isCurrentPairing() || !session.fingerprint.equalsIgnoreCase(bridgeClient.serverFingerprint())) {
                            status.setText("Pareamento alterado após a associação; a associação anterior foi preservada."); return;
                        }
                        try { markPendingPspSave(game.id, session.fingerprint, true); } catch (java.io.IOException error) { status.setText(error.getMessage()); }
                        handler.removeCallbacks(pspAutoRetry); handler.postDelayed(pspAutoRetry, 700);
                        return;
                    }
                    status.setText("Pasta associada: " + bound + " · Save Sync automático desativado nas configurações");
                    showDarkDialog(new AlertDialog.Builder(this).setTitle("Save PSP · " + bound)
                            .setItems(new String[]{"Enviar deste celular para o PC", "Receber do PC neste celular"}, (dialog, which) ->
                                    confirmPspTransfer(client, session, which == 0, button, status))
                            .setNegativeButton("Cancelar", null).create());
                }, null)).setNegativeButton("Cancelar", null).create());
    }
    private void confirmPspTransfer(PspSaveSyncClient client, PspSaveSyncClient.Session session, boolean send, Button button, TextView status) {
        showDarkDialog(new AlertDialog.Builder(this).setTitle(send ? "Enviar pasta ao PC?" : "Receber pasta do PC?")
                .setMessage("Pasta: " + session.folder() + "\nPerfil: " + session.profileId + "\n\n" +
                        (send ? "A pasta selecionada do PC será substituída pelo save deste celular." : "A pasta selecionada deste celular será substituída pelo save do PC.") +
                        " O conteúdo anterior será preservado em backup verificado. Feche todos os emuladores no celular e todas as sessões PSP no PC.")
                .setPositiveButton(send ? "Enviar" : "Receber", (d, w) -> performPspTransfer(client, session, send, false, button, status))
                .setNegativeButton("Cancelar", null).create());
    }
    private void performPspTransfer(PspSaveSyncClient client, PspSaveSyncClient.Session session, boolean send, boolean override, Button button, TextView status) {
        pspTask(button, status, () -> send ? client.send(session, override) : client.receive(session, override), status::setText,
                conflict -> showDarkDialog(new AlertDialog.Builder(this).setTitle("Conflito PSP · nenhuma escolha automática")
                        .setMessage(conflict.getMessage() + "\n\nPasta: " + session.folder() + "\nPerfil: " + session.profileId + "\nO conteúdo anterior será preservado em backup.")
                        .setPositiveButton(send ? "Usar este celular no PC" : "Usar PC neste celular", (d, w) ->
                                performPspTransfer(client, session, send, true, button, status))
                        .setNegativeButton("Cancelar", null).create()));
    }

    private void triggerManualSaveSync(LocalClassic game, Game linked, Button syncButton, TextView statusLabel, String conflictChoice) {
        syncButton.setEnabled(false);
        syncButton.setText("SINCRONIZANDO SAVE…");
        statusLabel.setVisibility(View.VISIBLE);
        statusLabel.setTextColor(Color.rgb(173, 180, 190));
        statusLabel.setText("Verificando save local e no PC…");
        String linkedGameId = linked != null ? linked.id : game.launcherGameId;
        modelExecutor.execute(() -> {
            try {
                IntegratedEmulatorLaunch target = classicsRepository.prepareSaveSyncTarget(game);
                bridgeClient.syncNativeSaveAsync(target, linkedGameId, conflictChoice, new BridgeClient.NativeSaveSyncCallback() {
                    @Override public void onResult(BridgeClient.NativeSaveSyncResult result) {
                        syncButton.setEnabled("connected".equals(syncState));
                        syncButton.setText("SINCRONIZAR SAVE COM PC");
                        statusLabel.setVisibility(View.VISIBLE);
                        if ("conflict".equals(result.status)) {
                            if (nativeAutoSaveQueue != null && target != null && target.canonicalGameId != null) {
                                nativeAutoSaveQueue.markConflict(target.canonicalGameId, result.message, System.currentTimeMillis());
                            }
                            statusLabel.setTextColor(Color.rgb(255, 196, 102));
                            statusLabel.setText(result.message);
                            showDarkDialog(new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("Conflito de save entre celular e PC")
                                    .setMessage("Tanto este celular quanto o computador possuem progresso diferente para este jogo. Escolha qual versão manter (a versão substituída é preservada).")
                                    .setPositiveButton("Usar save deste celular", (d, w) -> triggerManualSaveSync(game, linked, syncButton, statusLabel, "keep_phone"))
                                    .setNeutralButton("Usar save do PC", (d, w) -> triggerManualSaveSync(game, linked, syncButton, statusLabel, "use_pc"))
                                    .setNegativeButton("Cancelar", null)
                                    .create());
                        } else {
                            if (nativeAutoSaveQueue != null && target != null && target.canonicalGameId != null
                                    && ("synced".equals(result.status) || "up-to-date".equals(result.status))) {
                                nativeAutoSaveQueue.remove(target.canonicalGameId);
                            }
                            statusLabel.setTextColor("synced".equals(result.status) ? ACCENT : Color.rgb(173, 180, 190));
                            statusLabel.setText(result.message);
                        }
                    }

                    @Override public void onError(String safeMessage) {
                        syncButton.setEnabled("connected".equals(syncState));
                        syncButton.setText("SINCRONIZAR SAVE COM PC");
                        statusLabel.setVisibility(View.VISIBLE);
                        statusLabel.setTextColor(Color.rgb(255, 118, 118));
                        statusLabel.setText(safeMessage);
                    }
                });
            } catch (Exception error) {
                handler.post(() -> {
                    syncButton.setEnabled("connected".equals(syncState));
                    syncButton.setText("SINCRONIZAR SAVE COM PC");
                    statusLabel.setVisibility(View.VISIBLE);
                    statusLabel.setTextColor(Color.rgb(255, 118, 118));
                    statusLabel.setText(error.getMessage() != null ? error.getMessage() : "Falha ao preparar save local.");
                });
            }
        });
    }

    private void startIntegratedClassic(LocalClassic game) {
        startIntegratedClassic(game, 0);
    }

    private void startIntegratedClassic(LocalClassic game, int virtualPadPort) {
        if (pspSaveBusy || integratedLaunchPending) { Toast.makeText(this, "Aguarde a preparação do jogo ou a transferência de saves terminar.", Toast.LENGTH_LONG).show(); return; }
        integratedLaunchPending = true;
        Toast.makeText(this, "Iniciando jogo…", Toast.LENGTH_SHORT).show();
        modelExecutor.execute(() -> {
            try {
                if (game.id != null && game.id.startsWith("drive:") && driveCloudService != null) {
                    driveCloudService.verifyLocalCopyIntegrity(game.id.substring("drive:".length()));
                }
                IntegratedEmulatorLaunch launch = classicsRepository.prepareIntegratedLaunch(game);
                android.content.SharedPreferences prefs = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE);
                if ("psp".equalsIgnoreCase(launch.systemId) && prefs.getBoolean("auto_save_sync", true)) {
                    syncAutomaticPspSave(game, true);
                    // Persist before handing control to the native Activity, including offline or process death.
                    markPendingPspSave(game.id, true);
                }
                if (!"psp".equalsIgnoreCase(launch.systemId) && prefs.getBoolean("auto_save_sync", true) && bridgeClient.isConfigured() && "connected".equals(syncState)) {
                    try {
                        Game linked = launcherGameFor(game);
                        String linkedGameId = linked != null ? linked.id : game.launcherGameId;
                        BridgeClient.NativeSaveSyncResult pullResult = bridgeClient.syncNativeSaveBlocking(launch, linkedGameId, true, null, 2500);
                        if ("conflict".equals(pullResult.status)) {
                            handler.post(() -> Toast.makeText(this, "Conflito no Auto Save Sync — toque em Sincronizar Save para escolher.", Toast.LENGTH_LONG).show());
                        }
                    } catch (Exception ignored) {}
                }
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) { integratedLaunchPending = false; activeIntegratedCanonicalId = ""; return; }
                    try {
                        activeIntegratedCanonicalId = launch.canonicalGameId == null ? "" : launch.canonicalGameId;
                        startActivityForResult(IntegratedEmulatorActivity.intent(this, launch, virtualPadPort), REQUEST_INTEGRATED_EMULATOR);
                        UiMotion.applyStartTransition(this);
                    }
                    catch (Exception error) {
                        integratedLaunchPending = false;
                        activeIntegratedCanonicalId = "";
                        tuchoAssistant.react(TuchoState.Event.PROBLEM);
                        Toast.makeText(this, "Não foi possível abrir o jogo: " + error.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception error) {
                integratedLaunchPending = false;
                activeIntegratedCanonicalId = "";
                handler.post(() -> Toast.makeText(this, "Não foi possível iniciar: " + error.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void confirmRemoveDriveLocalCopy(String driveFileId, String title, Runnable onRemovedUi) {
        if (driveFileId == null || driveFileId.trim().isEmpty() || driveCloudService == null) return;
        showDarkDialog(new AlertDialog.Builder(this)
                .setTitle("Liberar espaço local?")
                .setMessage("Remove apenas a ROM baixada de " + title + " deste aparelho. O catálogo, metadados, saves e o arquivo no Google Drive continuam preservados.")
                .setPositiveButton("Liberar espaço", (d, w) -> modelExecutor.execute(() -> {
                    try {
                        driveCloudService.removeLocalCopy(driveFileId);
                        List<LocalClassic> nextVerified = classicsRepository.accessibleForGaming();
                        handler.post(() -> {
                            verifiedGamingClassics = nextVerified;
                            Toast.makeText(this, "Cópia local removida. Catálogo e saves preservados.", Toast.LENGTH_SHORT).show();
                            if (onRemovedUi != null) onRemovedUi.run();
                        });
                    } catch (Exception err) {
                        handler.post(() -> Toast.makeText(this, err.getMessage() == null ? "Não foi possível remover a cópia local." : err.getMessage(), Toast.LENGTH_LONG).show());
                    }
                }))
                .setNegativeButton("Cancelar", null)
                .create());
    }

    private void triggerDriveCompanionPlay(ClassicDriveCloudRules.CloudGameEntry driveTarget,
                                           Game linkedPc,
                                           TextView statusLabel) {
        if (driveTarget == null) return;
        if (bridgeClient == null || !bridgeClient.isConfigured()) {
            String msg = "Computador não pareado. Conecte este celular em Perfil para jogar via Companion.";
            if (statusLabel != null) { statusLabel.setText(msg); statusLabel.setTextColor(Color.rgb(251, 146, 60)); }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            return;
        }
        if (!"connected".equals(syncState)) {
            String msg = "Computador offline na rede local. Abra o Brum Classics Desktop para jogar via Companion.";
            if (statusLabel != null) { statusLabel.setText(msg); statusLabel.setTextColor(Color.rgb(251, 146, 60)); }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            return;
        }
        Game targetPc = linkedPc != null && linkedPc.installed
                ? linkedPc
                : GamingModeRules.launcherGameFor(driveTarget.title, driveTarget.systemHint, "", games);
        if (targetPc == null || !targetPc.installed) {
            String msg = "Este jogo não foi encontrado instalado na biblioteca do computador pareado.";
            if (statusLabel != null) { statusLabel.setText(msg); statusLabel.setTextColor(Color.rgb(251, 146, 60)); }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            return;
        }
        if (companionSwitchDialog == null) {
            companionSwitchDialog = new CompanionSwitchDialog(this, bridgeClient);
        }
        companionSwitchDialog.showForGame(targetPc, games, "connected".equals(syncState));
    }

    private void handleLanSaveSyncedEvent(org.json.JSONObject payload) {
        if (bridgeClient == null || !bridgeClient.isConfigured() || !"connected".equals(syncState)) return;
        boolean autoSaveEnabled = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE).getBoolean("auto_save_sync", true);
        String targetCanonical = payload == null ? "" : payload.optString("canonicalGameId", "").trim();
        String targetSystem = payload == null ? "" : payload.optString("systemId", "").trim().toLowerCase(Locale.ROOT);
        String targetGameId = payload == null ? "" : payload.optString("gameId", "").trim();
        boolean emulatorActive = integratedLaunchPending || launchingClassic || pspSaveBusy;
        if (!NativeSaveSync.shouldAutoPullOnLanEvent(targetCanonical, activeIntegratedCanonicalId, emulatorActive, autoSaveEnabled)) {
            if (emulatorActive) {
                syncDetail = "Sincronização em rede local (LAN) adiada: jogo ativo no aparelho.";
            }
            return;
        }
        modelExecutor.execute(() -> {
            try {
                if ("psp".equals(targetSystem) || targetCanonical.startsWith("classic:psp:")) {
                    for (LocalClassic item : classicsRepository.all()) {
                        if ("psp".equalsIgnoreCase(item.systemId) && classicsRepository.isAccessible(item)) {
                            if (targetCanonical.isEmpty() || targetCanonical.equalsIgnoreCase(item.canonicalGameId)
                                    || (!targetGameId.isEmpty() && targetGameId.equals(item.launcherGameId))) {
                                syncAutomaticPspSave(item, false);
                            }
                        }
                    }
                    return;
                }
                for (LocalClassic item : classicsRepository.all()) {
                    if ("psp".equalsIgnoreCase(item.systemId) || !classicsRepository.isAccessible(item)) continue;
                    boolean match = !targetCanonical.isEmpty()
                            ? targetCanonical.equalsIgnoreCase(item.canonicalGameId)
                            : (!targetGameId.isEmpty() && targetGameId.equals(item.launcherGameId));
                    if (!targetCanonical.isEmpty() && item.canonicalGameId.isEmpty() && !targetGameId.isEmpty()) {
                        match = targetGameId.equals(item.launcherGameId);
                    }
                    if (!match && (!targetCanonical.isEmpty() || !targetGameId.isEmpty())) continue;
                    if (NativeSaveSync.shouldAutoPullOnLanEvent(item.canonicalGameId, activeIntegratedCanonicalId,
                            integratedLaunchPending || launchingClassic || pspSaveBusy, autoSaveEnabled)) {
                        try {
                            IntegratedEmulatorLaunch target = classicsRepository.prepareSaveSyncTarget(item);
                            if (target.canonicalGameId == null || target.canonicalGameId.isEmpty()) continue;
                            if (!targetCanonical.isEmpty() && !targetCanonical.equalsIgnoreCase(target.canonicalGameId)) continue;
                            Game linked = launcherGameFor(item);
                            String linkedId = linked != null ? linked.id : item.launcherGameId;
                            BridgeClient.NativeSaveSyncResult res = bridgeClient.syncNativeSaveBlocking(target, linkedId, true, null, 8000);
                            if (res != null && "synced".equals(res.status)) {
                                handler.post(() -> {
                                    syncDetail = "Sincronização em rede local (LAN): save atualizado (" + item.title + ").";
                                    Toast.makeText(this, syncDetail, Toast.LENGTH_SHORT).show();
                                });
                            }
                        } catch (Exception ignored) {}
                    }
                }
            } catch (Exception ignored) {}
        });
    }

    private void startRetroArch(LocalClassic game, String packageName) {
        new Thread(() -> {
            try {
                classicsRepository.prepareLaunch(game);
                runOnUiThread(() -> startPreparedRetroArch(game, packageName));
            } catch (Exception error) {
                classicsRepository.cancelSession();
                runOnUiThread(() -> Toast.makeText(this, "Não foi possível preparar a ROM: " + error.getMessage(), Toast.LENGTH_LONG).show());
            }
        }, "brum-rom-identity").start();
    }

    private void startPreparedRetroArch(LocalClassic game, String packageName) {
        try {
            LocalClassic prepared = classicsRepository.find(game.id);
            if (prepared == null) throw new IllegalStateException("O jogo não está mais na biblioteca local.");
            Uri rom = Uri.parse(prepared.uri); String core = CoreRegistry.retroArchCore(prepared.systemId, prepared.filename);
            if (core == null) { classicsRepository.cancelSession(); Toast.makeText(this, "Formato ambíguo: abra esta ROM pelo Load Content do RetroArch.", Toast.LENGTH_LONG).show(); openRetroArchMenu(packageName); return; }
            Intent intent = new Intent(); intent.setComponent(new ComponentName(packageName, "com.retroarch.browser.retroactivity.RetroActivityFuture"));
            intent.putExtra("ROM", rom.toString()); intent.putExtra("LIBRETRO", "/data/user/0/" + packageName + "/cores/" + core + "_libretro_android.so");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_CLEAR_TOP); intent.setClipData(ClipData.newRawUri("ROM", rom));
            launchingClassic = true; startActivity(intent);
        } catch (Exception error) {
            launchingClassic = false;
            classicsRepository.cancelSession();
            tuchoAssistant.react(TuchoState.Event.PROBLEM);
            Toast.makeText(this, "Não foi possível abrir no RetroArch: " + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private List<String> installedRetroArchPackages() {
        String[] known = {"com.retroarch.aarch64", "com.retroarch", "com.retroarch.ra64", "com.retroarch.ra32"}; List<String> result = new ArrayList<>();
        for (String name : known) try { getPackageManager().getPackageInfo(name, 0); result.add(name); } catch (Exception ignored) {}
        return result;
    }

    private String retroArchLabel(String packageName) {
        try { return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(packageName, 0)).toString(); }
        catch (Exception ignored) { return "RetroArch · " + packageName; }
    }

    private void openRetroArchMenu() { List<String> packages = installedRetroArchPackages(); if (packages.isEmpty()) Toast.makeText(this, "RetroArch não encontrado.", Toast.LENGTH_LONG).show(); else openRetroArchMenu(packages.get(0)); }
    private void openRetroArchMenu(String packageName) { Intent intent = getPackageManager().getLaunchIntentForPackage(packageName); if (intent != null) startActivity(intent); else Toast.makeText(this, "RetroArch não pode ser aberto.", Toast.LENGTH_LONG).show(); }

    private void syncClassic(LocalClassic game, boolean announce) {
        if (game == null) return;
        String username = classicsRepository.raUsername();
        String key = classicsRepository.raKey();
        boolean hasRuntime = classicsRepository.hasRaRuntimeToken();
        final int requestedGameId = game.raGameId;
        RetroAchievementsClient.Callback cb = new RetroAchievementsClient.Callback() {
            @Override public void onSuccess(String title, List<LocalClassic.Achievement> achievements) {
                try { if (!classicsRepository.updateProgress(game.id, requestedGameId, username, title, achievements)) return; }
                catch (Exception error) { Toast.makeText(MainActivity.this, "Não foi possível salvar as conquistas.", Toast.LENGTH_LONG).show(); return; }
                LocalClassic current = classicsRepository.find(game.id);
                if (current != null && !current.launcherGameId.isEmpty() && bridgeClient.isConfigured()) bridgeClient.syncClassicAchievements(current.launcherGameId, current.raGameId, username, new BridgeClient.ClassicsCallback() {
                    public void onResult(org.json.JSONObject result) { bridgeClient.fetchSnapshot(); }
                    public void onError(String message) { Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show(); }
                });
                if (announce) Toast.makeText(MainActivity.this, achievements.size() + " conquistas atualizadas.", Toast.LENGTH_LONG).show();
                refreshCurrentScreen();
            }
            @Override public void onError(String message) { if (announce) Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show(); }
        };
        if (requestedGameId <= 0) {
            modelExecutor.execute(() -> {
                try {
                    ClassicsRepository.AutoIdentifyResult auto = classicsRepository.autoIdentifyRetroAchievementsBlocking(
                            game,
                            retroAchievements,
                            (classic, systemId, localRomFile) -> BrumCoreBridge.hashRomForRetroAchievements(
                                    localRomFile.getAbsolutePath(),
                                    RetroAchievementsConsole.idForSystem(systemId)));
                    handler.post(() -> {
                        if (auto.identified && auto.gameId > 0) {
                            if (announce) Toast.makeText(MainActivity.this, "Identificado automaticamente · RA ID #" + auto.gameId, Toast.LENGTH_SHORT).show();
                            refreshCurrentScreen();
                        } else if (announce) {
                            Toast.makeText(MainActivity.this, auto.note.isEmpty() ? "Informe ou identifique o ID oficial do jogo para atualizar conquistas." : auto.note, Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (Exception error) {
                    if (announce) handler.post(() -> Toast.makeText(MainActivity.this, "Não foi possível identificar o jogo automaticamente.", Toast.LENGTH_LONG).show());
                }
            });
        } else if (!username.isEmpty() && hasRuntime) {
            retroAchievements.fetchProgressViaRuntime(requestedGameId, username, classicsRepository.raRuntimeToken(), cb);
        } else if (!username.isEmpty() && !key.isEmpty()) {
            retroAchievements.fetch(requestedGameId, username, key, cb);
        } else if (announce) {
            Toast.makeText(this, "Configure a conta RetroAchievements nas configurações.", Toast.LENGTH_LONG).show();
        }

        LocalClassic current = classicsRepository.find(game.id);
        if (current == null || current.creditedSeconds <= current.acknowledgedSeconds || !bridgeClient.isConfigured()) return;
        try { if (!current.launcherGameId.isEmpty()) classicsRepository.bindForServer(current, bridgeClient.serverFingerprint()); }
        catch (Exception error) { Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show(); return; }
        long outgoing = current.creditedSeconds;
        bridgeClient.syncClassicTime(current.launcherGameId, current.streamId, current.filename, current.title, outgoing, current.lastPlayedAt, new BridgeClient.ClassicsCallback() {
            @Override public void onResult(org.json.JSONObject result) {
                try {
                    long accepted = result.optLong("acceptedSeconds", -1L); String resolved = result.optString("gameId", current.launcherGameId);
                    classicsRepository.acknowledge(current.id, outgoing, accepted, resolved);
                    LocalClassic updated = classicsRepository.find(current.id); if (updated != null && !updated.launcherGameId.isEmpty()) classicsRepository.bindForServer(updated, bridgeClient.serverFingerprint());
                    bridgeClient.fetchSnapshot(); if (announce) Toast.makeText(MainActivity.this, "Horas sincronizadas com o PC.", Toast.LENGTH_LONG).show(); refreshCurrentScreen();
                } catch (Exception error) { Toast.makeText(MainActivity.this, error.getMessage(), Toast.LENGTH_LONG).show(); }
            }
            @Override public void onError(String message) { if (announce) Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show(); }
        });
    }

    private String classicPlatform(LocalClassic game) {
        if (isPspClassic(game)) return "PSP";
        if ("ps2".equals(game.systemId)) return "PLAYSTATION 2";
        if ("nds".equals(game.systemId)) return "NINTENDO DS";
        if ("neogeo".equals(game.systemId)) return "NEO GEO";
        String extension = ClassicsRules.extension(game.filename).toUpperCase(Locale.ROOT);
        if ("SFC".equals(extension) || "SMC".equals(extension)) return "SUPER NINTENDO";
        if ("MD".equals(extension) || "GEN".equals(extension)) return "MEGA DRIVE";
        if ("Z64".equals(extension) || "V64".equals(extension)) return "N64";
        return extension.isEmpty() ? "CLASSICS" : extension;
    }

    private String formatClassicTime(long seconds) { return String.format(Locale.ROOT, "%d h %02d min", seconds / 3600L, (seconds % 3600L) / 60L); }

    private View localClassicArtwork(LocalClassic game, int height) {
        FrameLayout frame = new FrameLayout(this); frame.setBackground(background(Color.rgb(28, 45, 36), 5, Color.argb(95, 157, 255, 59), 1));
        TextView fallback = text(game.title, 17, TEXT, true); fallback.setGravity(Gravity.CENTER); fallback.setPadding(dp(14), dp(14), dp(14), dp(14));
        frame.addView(fallback, new FrameLayout.LayoutParams(-1, -1));
        ImageView image = new ImageView(this); image.setScaleType(ImageView.ScaleType.CENTER_CROP); image.setVisibility(View.INVISIBLE);
        frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
        final boolean[] syncLoad = {true};
        localArtwork.load(game, bitmap -> {
            if (isFinishing() || isDestroyed() || bitmap == null) return;
            image.setImageBitmap(bitmap);
            image.setVisibility(View.VISIBLE);
            if (syncLoad[0]) image.setAlpha(1f);
            else UiMotion.fadeInImage(image, 1f, 160L, this::animationsEnabled);
        });
        syncLoad[0] = false;
        return frame;
    }

    private void openBCardLibraryFrom(String returnScreen) {
        bCardLibraryReturnScreen = (returnScreen == null || returnScreen.isEmpty()) ? "home" : returnScreen;
        showBCardLibrary();
    }

    private void showBCardLibrary() {
        LinearLayout root = column();
        root.setBackgroundColor(BG);
        LinearLayout header = page();
        header.setPadding(dp(20), dp(18), dp(20), dp(13));
        header.addView(backHeader("B-CARD", () -> navigate(bCardLibraryReturnScreen)));
        header.addView(text("Escolha um jogo instalado", 25, TEXT, true), margins(-1, 21, -1, 5));
        header.addView(text("O cartão será enviado ao computador pelo canal seguro do BRUMCOMPANION.", 9, MUTED, false));
        LinearLayout categories = row();
        String[] categoryIds = {"modern", "classic"};
        String[] labels = {"JOGOS", "CLASSICS"};
        for (int i = 0; i < categoryIds.length; i++) {
            final String category = categoryIds[i];
            boolean selected = category.equals(bCardCategory);
            Button tab = filterChip(labels[i] + " · " + BCardLibrary.installed(games, category).size(), v -> {
                bCardCategory = category;
                showBCardLibrary();
            });
            tab.setSelected(selected);
            tab.setTextColor(selected ? BG : TEXT);
            tab.setBackground(interactiveBackground(selected ? ACCENT : RAISED, 20, LINE, 1, selected ? Color.argb(65, 9, 10, 12) : Color.argb(48, 157, 255, 59)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i == 0) params.rightMargin = dp(10);
            categories.addView(tab, params);
        }
        header.addView(categories, margins(-1, 16, -1, 0));
        root.addView(header);

        List<Game> installed = BCardLibrary.installed(games, bCardCategory);
        if (installed.isEmpty()) {
            LinearLayout empty = column();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(32), dp(42), dp(32), dp(42));
            empty.addView(text("classic".equals(bCardCategory) ? "NENHUM CLASSIC INSTALADO" : "NENHUM JOGO INSTALADO", 12, TEXT, true));
            TextView copy = text(repository.isSynchronizedLibrary()
                ? "Sincronize o launcher depois de instalar ou verificar um jogo."
                : "Conecte o celular ao launcher para receber a lista real de jogos instalados.", 10, MUTED, false);
            copy.setGravity(Gravity.CENTER);
            empty.addView(copy, margins(-1, 10, -1, 0));
            root.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
            setScreen("bcard-list", root);
            return;
        }

        GridView grid = new GridView(this);
        grid.setNumColumns(getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2);
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(16));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setClipToPadding(false);
        grid.setVerticalScrollBarEnabled(false);
        grid.setPadding(dp(14), dp(10), dp(14), dp(30));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return installed.size(); }
            @Override public Game getItem(int position) { return installed.get(position); }
            @Override public long getItemId(int position) { return getItem(position).id.hashCode(); }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                Game game = getItem(position);
                LinearLayout card;
                CoverView art;
                TextView plat;
                TextView ttl;
                if (convertView instanceof LinearLayout && convertView.getTag() instanceof View[]) {
                    card = (LinearLayout) convertView;
                    View[] refs = (View[]) card.getTag();
                    art = (CoverView) refs[0];
                    plat = (TextView) refs[1];
                    ttl = (TextView) refs[2];
                } else {
                    card = column();
                    card.setPadding(dp(4), dp(4), dp(4), dp(6));
                    card.setBackground(interactiveBackground(Color.TRANSPARENT, 8, Color.TRANSPARENT, 0, Color.argb(44, 157, 255, 59)));
                    attachPressScale(card);
                    attachFocusHighlight(card);
                    art = cover(game, -1, 214);
                    card.addView(art, new LinearLayout.LayoutParams(-1, dp(214)));
                    plat = text("", 7, ACCENT, true);
                    plat.setLetterSpacing(.1f);
                    card.addView(plat, margins(-1, 9, -1, 3));
                    ttl = text("", 12, TEXT, true);
                    card.addView(ttl);
                    card.addView(text("PRONTO NO COMPUTADOR", 7, MUTED, true), margins(-1, 4, -1, 0));
                    card.setTag(new View[]{art, plat, ttl});
                }
                bindCover(art, game);
                plat.setText(game.platform.toUpperCase(Locale.ROOT));
                ttl.setText(game.title);
                card.setOnClickListener(v -> { bCardReturnScreen = "bcard-list"; showBCard(game); });
                return card;
            }
        });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        setScreen("bcard-list", root);
    }

    private boolean isClassicGame(Game game) {
        return "classic".equals(game.category);
    }

    private void showBCard(Game game) {
        bCardGameId = game.id;
        bCardSendingOrLaunched = false;
        FrameLayout space = new FrameLayout(this);
        space.setBackground(background(BG, 0, Color.TRANSPARENT, 0));

        LinearLayout chrome = column();
        chrome.setPadding(dp(20), dp(18), dp(20), dp(18));
        chrome.addView(backHeader("B-CARD", () -> navigate(bCardReturnScreen)));
        TextView status = text(bridgeClient.isConfigured() ? "ARRASTE O CARTÃO PARA CIMA" : "COMPUTADOR FORA DE ALCANCE", 8, bridgeClient.isConfigured() ? ACCENT : MUTED, true);
        status.setGravity(Gravity.CENTER);
        status.setLetterSpacing(.12f);
        chrome.addView(status, margins(-1, 15, -1, 0));
        space.addView(chrome, new FrameLayout.LayoutParams(-1, -2));

        String savedBcardMode = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE)
                .getString("bcard_classics_mode", "continue-auto");
        if (!"new".equals(savedBcardMode) && !"continue-manual".equals(savedBcardMode)) {
            savedBcardMode = "continue-auto";
        }
        final String[] launchMode = { isClassicGame(game) ? savedBcardMode : "new" };
        LinearLayout card = column();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(17), dp(17), dp(17), dp(18));
        card.setBackground(background(SURFACE, 12, Color.argb(100, 157, 255, 59), 1));
        card.setElevation(dp(18));
        CoverView artwork = cover(game, -1, 330);
        card.addView(artwork, new LinearLayout.LayoutParams(-1, dp(330)));
        TextView platform = text(game.platform.toUpperCase(Locale.ROOT), 8, ACCENT, true);
        platform.setLetterSpacing(.12f);
        card.addView(platform, margins(-1, 14, -1, 5));
        card.addView(text(game.title, 20, TEXT, true));
        card.addView(text(game.playedLabel() + " · " + game.genre.toUpperCase(Locale.ROOT), 8, MUTED, false), margins(-1, 6, -1, 0));

        if (isClassicGame(game)) {
            String initialLabel = "new".equals(launchMode[0])
                    ? "NOVO JOGO"
                    : ("continue-manual".equals(launchMode[0]) ? "CONTINUAR DO SAVE MANUAL" : "CONTINUAR DO AUTOSAVE");
            TextView selectedMode = text(initialLabel, 8, ACCENT, true);
            selectedMode.setGravity(Gravity.CENTER);
            card.addView(selectedMode, margins(-1, 14, -1, 6));
            LinearLayout modes = row();
            Button fresh = filterChip("NOVO", v -> { launchMode[0] = "new"; selectedMode.setText("NOVO JOGO"); });
            Button automatic = filterChip("AUTO", v -> { launchMode[0] = "continue-auto"; selectedMode.setText("CONTINUAR DO AUTOSAVE"); });
            Button manual = filterChip("MANUAL", v -> { launchMode[0] = "continue-manual"; selectedMode.setText("CONTINUAR DO SAVE MANUAL"); });
            modes.addView(fresh, weightedMargins(0, 0, 4, 0));
            modes.addView(automatic, weightedMargins(4, 0, 4, 0));
            modes.addView(manual, weightedMargins(4, 0, 0, 0));
            card.addView(modes);
        }

        TextView gesture = text("↑  DESLIZE E SOLTE PARA JOGAR", 8, TEXT, true);
        gesture.setGravity(Gravity.CENTER);
        gesture.setLetterSpacing(.1f);
        card.addView(gesture, margins(-1, 16, -1, 0));

        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        cardParams.leftMargin = dp(35); cardParams.rightMargin = dp(35); cardParams.topMargin = dp(68); cardParams.bottomMargin = dp(34);
        space.addView(card, cardParams);

        final float[] downY = {0f};
        final boolean[] sending = {false};
        card.setOnTouchListener((view, event) -> {
            if (sending[0]) return true;
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downY[0] = event.getRawY();
                view.animate().cancel();
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float distance = Math.min(0f, event.getRawY() - downY[0]);
                view.setTranslationY(distance);
                view.setRotation(distance / dp(28));
                float progress = Math.min(1f, Math.abs(distance) / dp(180));
                view.setScaleX(1f - progress * .08f);
                view.setScaleY(1f - progress * .08f);
                status.setText(distance <= -dp(120) ? "SOLTE PARA JOGAR" : "CONTINUE ARRASTANDO");
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                if (view.getTranslationY() <= -dp(120) && bridgeClient.isConfigured()) {
                    sending[0] = true;
                    bCardSendingOrLaunched = true;
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                    status.setText("ENVIANDO B-CARD...");
                    float launchRotation = Math.min(-7f, view.getRotation() * 1.4f);
                    Runnable sendLaunch = () -> {
                        if (isFinishing() || isDestroyed()) return;
                        view.setVisibility(View.INVISIBLE);
                        status.setText("VALIDANDO NO COMPUTADOR...");
                        bridgeClient.launchBCard(game, launchMode[0], new BridgeClient.BCardCallback() {
                            @Override public void onResult(org.json.JSONObject result) {
                                status.setText("JOGO INICIADO NO COMPUTADOR");
                                status.setTextColor(ACCENT);
                                Toast.makeText(MainActivity.this, result.optString("message", "Jogo iniciado."), Toast.LENGTH_LONG).show();
                                bridgeClient.fetchSnapshot();
                            }
                            @Override public void onError(String safeMessage) {
                                sending[0] = false;
                                bCardSendingOrLaunched = false;
                                status.setText("NÃO FOI POSSÍVEL ENVIAR · TENTE NOVAMENTE");
                                status.setTextColor(Color.rgb(255, 118, 118));
                                view.setVisibility(View.VISIBLE);
                                if (animationsEnabled()) {
                                    view.setAlpha(1f);
                                    view.animate().translationY(0).rotation(0).scaleX(1f).scaleY(1f).setDuration(280).start();
                                } else {
                                    view.setTranslationY(0f);
                                    view.setRotation(0f);
                                    view.setScaleX(1f);
                                    view.setScaleY(1f);
                                    view.setAlpha(1f);
                                }
                                Toast.makeText(MainActivity.this, safeMessage, Toast.LENGTH_LONG).show();
                            }
                        });
                    };
                    if (animationsEnabled()) {
                        view.animate().translationY(-Math.max(space.getHeight(), dp(720))).rotation(launchRotation).scaleX(.72f).scaleY(.72f).alpha(0f)
                                .setDuration(430).setInterpolator(new DecelerateInterpolator()).withEndAction(sendLaunch).start();
                    } else {
                        view.setAlpha(0f);
                        sendLaunch.run();
                    }
                } else {
                    if (!bridgeClient.isConfigured()) Toast.makeText(this, "Conecte o celular ao launcher para usar o B-CARD.", Toast.LENGTH_LONG).show();
                    status.setText(bridgeClient.isConfigured() ? "ARRASTE O CARTÃO PARA CIMA" : "COMPUTADOR FORA DE ALCANCE");
                    if (animationsEnabled()) {
                        view.animate().translationY(0).rotation(0).scaleX(1f).scaleY(1f).alpha(1f).setDuration(240).start();
                    } else {
                        view.setTranslationY(0f);
                        view.setRotation(0f);
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                        view.setAlpha(1f);
                    }
                }
                return true;
            }
            return true;
        });
        setScreen("bcard", space);
    }

    private View homeGameShelf(List<Game> source, String emptyMessage) {
        if (source.isEmpty()) {
            TextView empty = text(emptyMessage, 9, MUTED, false);
            empty.setPadding(dp(14), dp(16), dp(14), dp(16));
            empty.setBackground(background(SURFACE, 4, LINE, 1));
            return empty;
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout shelf = row();
        int count = 0;
        for (Game game : source) {
            if (count++ >= 12) break;
            shelf.addView(compactGameCard(game), margins(138, 0, 13, 0));
        }
        scroll.addView(shelf);
        return scroll;
    }

    private boolean isFavorite(Game game) {
        if (repository.isSynchronizedLibrary()) return bridgeClient.favorite(game);
        return bridgeClient.favorite(game) || repository.isFavorite(game.id);
    }

    private void showLibrary() { showLibrary(false); }

    private void showLibrary(boolean focusSearch) {
        LinearLayout root = column();
        root.setBackgroundColor(BG);
        LinearLayout header = page();
        header.setPadding(dp(20), dp(18), dp(20), dp(8));
        header.addView(brandHeader("BIBLIOTECA"));
        TextView title = text("Todos os jogos", 27, TEXT, true);
        header.addView(title, margins(-1, 24, -1, 4));
        header.addView(text(games.size() + " ITENS NA BIBLIOTECA", 8, MUTED, true));

        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Pesquisar por nome...");
        search.setHintTextColor(Color.rgb(78, 84, 94));
        search.setTextColor(TEXT);
        search.setTextSize(12);
        search.setPadding(dp(15), 0, dp(15), 0);
        search.setBackground(background(SURFACE, 3, LINE, 1));
        search.setText(query);
        header.addView(search, margins(-1, 18, -1, 10, 46));

        HorizontalScrollView scopeScroll = new HorizontalScrollView(this);
        scopeScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout scopeRow = row();
        for (MobileUiRules.LibraryScope scope : MobileUiRules.LibraryScope.values()) {
            boolean activeScope = scope == libraryScope;
            Button chip = filterChip(scope.label, v -> {
                libraryScope = scope;
                showLibrary();
            });
            chip.setTextColor(activeScope ? BG : TEXT);
            chip.setBackground(interactiveBackground(activeScope ? ACCENT : RAISED, 18, activeScope ? ACCENT : LINE, 1, activeScope ? Color.argb(65, 9, 10, 12) : Color.argb(48, 157, 255, 59)));
            scopeRow.addView(chip, margins(-2, 0, 8, 0));
        }
        scopeScroll.addView(scopeRow);
        header.addView(scopeScroll, margins(-1, 0, -1, 8));

        HorizontalScrollView filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout filters = row();
        filters.addView(filterChip("PLATAFORMA · " + platformFilter, v -> chooseFilter("Plataforma", platforms(), platformFilter, value -> { platformFilter = value; showLibrary(); })));
        filters.addView(filterChip("GÊNERO · " + genreFilter, v -> chooseFilter("Gênero", genres(), genreFilter, value -> { genreFilter = value; showLibrary(); })), margins(-2, 0, 8, 0));
        filters.addView(filterChip("STATUS · " + statusFilter, v -> chooseFilter("Status", new String[]{"TODOS", "JOGANDO", "CONCLUÍDOS", "QUERO JOGAR", "ABANDONADOS"}, statusFilter, value -> { statusFilter = value; showLibrary(); })), margins(-2, 0, 8, 0));
        filters.addView(filterChip("PROGRESSO · " + progressFilter, v -> chooseFilter("Progresso", new String[]{"TODOS", "NÃO INICIADOS", "EM PROGRESSO", "100%"}, progressFilter, value -> { progressFilter = value; showLibrary(); })), margins(-2, 0, 8, 0));
        filters.addView(filterChip(favoriteOnly ? "★ FAVORITOS" : "☆ FAVORITOS", v -> { favoriteOnly = !favoriteOnly; showLibrary(); }), margins(-2, 0, 8, 0));
        filterScroll.addView(filters);
        header.addView(filterScroll);
        root.addView(header);

        FrameLayout resultsHost = new FrameLayout(this);
        root.addView(resultsHost, new LinearLayout.LayoutParams(-1, 0, 1));
        Runnable render = () -> renderLibraryResults(resultsHost);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            public void onTextChanged(CharSequence s, int st, int before, int count) {
                query = s.toString();
                if (activeLibrarySearchRunnable != null) handler.removeCallbacks(activeLibrarySearchRunnable);
                activeLibrarySearchRunnable = render;
                handler.postDelayed(activeLibrarySearchRunnable, 130L);
            }
            public void afterTextChanged(Editable e) {}
        });
        render.run();
        setScreen("library", root);
        if (focusSearch) {
            search.requestFocus();
            search.post(() -> {
                if (!search.isShown() || !search.hasFocus()) return;
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .showSoftInput(search, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });
        }
    }

    private static final class LibraryCardHolder {
        final LinearLayout card;
        final CoverView cover;
        final TextView platform;
        final TextView title;
        final TextView subtitle;
        Game boundGame;

        LibraryCardHolder(LinearLayout card, CoverView cover, TextView platform, TextView title, TextView subtitle) {
            this.card = card;
            this.cover = cover;
            this.platform = platform;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    private static final class LibraryGridHolder {
        final GridView grid;
        final LibraryGridAdapter adapter;
        final LinearLayout emptyView;

        LibraryGridHolder(GridView grid, LibraryGridAdapter adapter, LinearLayout emptyView) {
            this.grid = grid;
            this.adapter = adapter;
            this.emptyView = emptyView;
        }
    }

    private final class LibraryGridAdapter extends BaseAdapter {
        private final List<Game> items = new ArrayList<>();

        void replace(List<Game> next) {
            items.clear();
            if (next != null) items.addAll(next);
            notifyDataSetChanged();
        }

        @Override public int getCount() { return items.size(); }
        @Override public Game getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return getItem(position).id.hashCode(); }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            Game game = getItem(position);
            if (convertView != null && convertView.getTag() instanceof LibraryCardHolder) {
                LibraryCardHolder holder = (LibraryCardHolder) convertView.getTag();
                bindLibraryCardHolder(holder, game);
                return holder.card;
            }
            return libraryGameCard(game);
        }
    }

    private void renderLibraryResults(FrameLayout host) {
        List<Game> filtered = filteredGames();
        LibraryGridHolder gridHolder = host.getTag() instanceof LibraryGridHolder ? (LibraryGridHolder) host.getTag() : null;
        if (gridHolder == null) {
            host.removeAllViews();
            LinearLayout empty = column();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(32), dp(32), dp(32), dp(32));

            GridView grid = new GridView(this);
            int columns = getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2;
            grid.setNumColumns(columns);
            grid.setHorizontalSpacing(dp(12));
            grid.setVerticalSpacing(dp(14));
            grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
            grid.setClipToPadding(false);
            grid.setClipChildren(false);
            grid.setVerticalScrollBarEnabled(false);
            grid.setPadding(dp(14), dp(14), dp(14), dp(30));
            LibraryGridAdapter adapter = new LibraryGridAdapter();
            grid.setAdapter(adapter);

            host.addView(grid, new FrameLayout.LayoutParams(-1, -1));
            host.addView(empty, new FrameLayout.LayoutParams(-1, -1));
            gridHolder = new LibraryGridHolder(grid, adapter, empty);
            host.setTag(gridHolder);
        }

        if (filtered.isEmpty()) {
            gridHolder.grid.setVisibility(View.GONE);
            gridHolder.emptyView.setVisibility(View.VISIBLE);
            gridHolder.emptyView.removeAllViews();
            if (games.isEmpty()) {
                boolean paired = bridgeClient.isConfigured();
                gridHolder.emptyView.addView(text(paired ? "BIBLIOTECA SINCRONIZADA VAZIA" : "COMPUTADOR NÃO PAREADO", 13, TEXT, true));
                TextView note = text(
                        paired
                            ? "Nenhum jogo encontrado no último snapshot do PC. Sincronize com o launcher aberto."
                            : "Pareie seu celular com o Brum Classics no PC para carregar seus jogos instalados e conquistas.",
                        11, MUTED, false);
                note.setGravity(Gravity.CENTER);
                gridHolder.emptyView.addView(note, margins(-1, 9, -1, 16));
                if (paired) {
                    Button syncBtn = gamingAction("SINCRONIZAR AGORA", true, v -> bridgeClient.fetchSnapshot());
                    gridHolder.emptyView.addView(syncBtn, new LinearLayout.LayoutParams(-1, dp(44)));
                } else {
                    LinearLayout pairActions = row();
                    Button qrBtn = gamingAction("LER QR CODE", true, v -> launchQrScanner(REQUEST_QR_PAIR, "pair"));
                    Button manualBtn = gamingAction("CONECTAR MANUALMENTE", false, v -> showPairDialog("", 46991, "", ""));
                    pairActions.addView(qrBtn, weightedMargins(0, 0, 5, 0));
                    pairActions.addView(manualBtn, weightedMargins(5, 0, 0, 0));
                    qrBtn.getLayoutParams().height = dp(44);
                    manualBtn.getLayoutParams().height = dp(44);
                    gridHolder.emptyView.addView(pairActions, new LinearLayout.LayoutParams(-1, dp(44)));
                }
            } else {
                gridHolder.emptyView.addView(text("NENHUM JOGO ENCONTRADO", 11, TEXT, true));
                TextView note = text("Ajuste a pesquisa ou remova alguns filtros.", 11, MUTED, false);
                note.setGravity(Gravity.CENTER);
                gridHolder.emptyView.addView(note, margins(-1, 9, -1, 0));
            }
            return;
        }
        gridHolder.emptyView.setVisibility(View.GONE);
        gridHolder.grid.setVisibility(View.VISIBLE);
        gridHolder.adapter.replace(filtered);
    }

    private List<Game> filteredGames() {
        List<Game> result = new ArrayList<>();
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        for (Game game : games) {
            if (!normalized.isEmpty() && !game.title.toLowerCase(Locale.ROOT).contains(normalized)) continue;
            String category = isClassicGame(game) ? "classic" : "game";
            if (!MobileUiRules.matchesScope(libraryScope, category, isFavorite(game), game.installed)) continue;
            if (!"TODAS".equals(platformFilter) && !game.platform.toUpperCase().equals(platformFilter)) continue;
            if (!"TODOS".equals(genreFilter) && !game.genre.toUpperCase().equals(genreFilter)) continue;
            if (favoriteOnly && !isFavorite(game)) continue;
            if (!matchesStatus(game) || !matchesProgress(game)) continue;
            result.add(game);
        }
        return result;
    }

    private boolean matchesStatus(Game game) {
        if ("TODOS".equals(statusFilter)) return true;
        if ("JOGANDO".equals(statusFilter)) return game.status == Game.Status.PLAYING;
        if ("CONCLUÍDOS".equals(statusFilter)) return game.status == Game.Status.COMPLETED;
        if ("QUERO JOGAR".equals(statusFilter)) return bridgeClient.wantToPlay(game);
        return game.status == Game.Status.ABANDONED;
    }

    private boolean matchesProgress(Game game) {
        if ("TODOS".equals(progressFilter)) return true;
        if (!game.achievementsAvailable) return false;
        if ("NÃO INICIADOS".equals(progressFilter)) return game.progress == 0;
        if ("EM PROGRESSO".equals(progressFilter)) return game.progress > 0 && game.progress < 100;
        return game.progress == 100;
    }

    private void bindLibraryCardHolder(LibraryCardHolder holder, Game game) {
        if (holder == null || game == null) return;
        holder.boundGame = game;
        bindCover(holder.cover, game);
        holder.platform.setText(game.platform.toUpperCase(Locale.ROOT));
        holder.title.setText(game.title);
        holder.subtitle.setText(game.statusLabel() + " · " + game.progressLabel());
    }

    private View libraryGameCard(Game game) {
        LinearLayout card = column();
        card.setPadding(dp(4), dp(4), dp(4), dp(6));
        card.setBackground(interactiveBackground(Color.TRANSPARENT, 8, Color.TRANSPARENT, 0, Color.argb(44, 157, 255, 59)));
        attachPressScale(card);
        attachFocusHighlight(card);
        CoverView cover = cover(game, -1, 226);
        card.addView(cover, new LinearLayout.LayoutParams(-1, dp(226)));
        TextView platform = text(game.platform.toUpperCase(), 7, ACCENT, true);
        platform.setLetterSpacing(.1f);
        card.addView(platform, margins(-1, 10, -1, 4));
        TextView title = text(game.title, 13, TEXT, true);
        card.addView(title);
        TextView subtitle = text(game.statusLabel() + " · " + game.progressLabel(), 8, MUTED, false);
        card.addView(subtitle, margins(-1, 4, -1, 0));
        LibraryCardHolder holder = new LibraryCardHolder(card, cover, platform, title, subtitle);
        holder.boundGame = game;
        card.setTag(holder);
        card.setOnClickListener(v -> {
            if (holder.boundGame != null) showDetails(holder.boundGame);
        });
        return card;
    }

    private View compactGameCard(Game game) {
        LinearLayout card = column();
        card.setPadding(dp(4), dp(4), dp(4), dp(6));
        card.setBackground(interactiveBackground(Color.TRANSPARENT, 8, Color.TRANSPARENT, 0, Color.argb(44, 157, 255, 59)));
        attachPressScale(card);
        attachFocusHighlight(card);
        card.addView(cover(game, 132, 186));
        card.addView(text(game.title, 11, TEXT, true), margins(-1, 9, -1, 3));
        card.addView(text(game.platform.toUpperCase(), 7, MUTED, true));
        card.setOnClickListener(v -> showDetails(game));
        return card;
    }

    private void showDetails(Game game) {
        if (!"details".equals(currentScreen)) detailsReturnScreen = currentScreen;
        currentGameId = game.id;
        ScrollView scroll = scroll();
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(backHeader("DETALHES DO JOGO", () -> navigate(detailsReturnScreen)));

        CoverView cover = cover(game, 210, 294);
        LinearLayout.LayoutParams coverLp = margins(210, 26, -1, 0, 294);
        coverLp.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(cover, coverLp);
        TextView platform = eyebrow(game.platform.toUpperCase() + " · " + game.genre.toUpperCase());
        platform.setGravity(Gravity.CENTER);
        page.addView(platform, margins(-1, 22, -1, 8));
        TextView title = text(game.title, 29, TEXT, true);
        title.setGravity(Gravity.CENTER);
        page.addView(title);
        TextView status = text(game.statusLabel(), 8, ACCENT, true);
        status.setGravity(Gravity.CENTER);
        status.setLetterSpacing(.14f);
        page.addView(status, margins(-1, 8, -1, 14));

        LocalClassic localMatch = localClassicFor(game);
        org.json.JSONObject streamingStatus = experience.optJSONObject("streaming");
        boolean streamingReady = streamingStatus != null && streamingStatus.optBoolean("available", false);
        TextView detailLaunchStatus = text(
                hasConnectedPhysicalController() ? "CONTROLE FÍSICO CONECTADO" : (game.installed ? "INSTALADO NO COMPUTADOR" : "NA BIBLIOTECA"),
                9, hasConnectedPhysicalController() ? ACCENT : MUTED, true);
        detailLaunchStatus.setGravity(Gravity.CENTER);
        page.addView(detailLaunchStatus, margins(-1, 0, -1, 6));

        page.addView(gamingActionTriplet(
                "JOGAR",
                v -> {
                    if (localMatch != null && classicsRepository.isAccessible(localMatch)) {
                        launchLocalClassic(localMatch);
                        return;
                    }
                    if (!game.installed && !streamingReady) {
                        Toast.makeText(this, "Jogo não está instalado no computador pareado.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (streamingReady) {
                        detailLaunchStatus.setText("INICIANDO TRANSMISSÃO...");
                        bridgeClient.launchStream(game, "new", new BridgeClient.BCardCallback() {
                            @Override public void onResult(org.json.JSONObject result) {
                                detailLaunchStatus.setText("JOGO INICIADO · ABRINDO STREAMING");
                                detailLaunchStatus.setTextColor(ACCENT);
                                openMoonlightClient(result.optJSONObject("session"));
                                bridgeClient.fetchSnapshot();
                            }
                            @Override public void onError(String safeMessage) {
                                detailLaunchStatus.setText(safeMessage.toUpperCase(Locale.ROOT));
                                detailLaunchStatus.setTextColor(Color.rgb(255, 118, 118));
                            }
                        });
                    } else {
                        detailLaunchStatus.setText("INICIANDO NO COMPUTADOR...");
                        bridgeClient.launchBCard(game, "new", new BridgeClient.BCardCallback() {
                            @Override public void onResult(org.json.JSONObject result) {
                                detailLaunchStatus.setText("JOGO INICIADO NO COMPUTADOR");
                                detailLaunchStatus.setTextColor(ACCENT);
                                bridgeClient.fetchSnapshot();
                            }
                            @Override public void onError(String safeMessage) {
                                detailLaunchStatus.setText(safeMessage.toUpperCase(Locale.ROOT));
                                detailLaunchStatus.setTextColor(Color.rgb(255, 118, 118));
                            }
                        });
                    }
                },
                "GAMEPAD",
                v -> launchGamepadOnPC(game, null, game.title, 1, "mobile1-pc2", 1, detailLaunchStatus),
                "MULTIJOGADOR LOCAL",
                v -> showLocalMultiplayerDialog(game.title, game, localMatch, localMatch != null ? localMatch.filename : null, localMatch != null)
        ), margins(-1, 4, -1, game.installed ? 8 : 16));

        if (game.installed) {
            Button bcardBtn = gamingAction("ABRIR B-CARD", false, v -> { bCardReturnScreen = "details"; showBCard(game); });
            page.addView(bcardBtn, margins(-1, 0, -1, 16, 44));
        }

        page.addView(text(game.description, 13, Color.rgb(184, 188, 195), false));
        org.json.JSONObject detailNotes = bridgeClient.companionNotes(game);
        page.addView(sectionHeading("ANOTAÇÕES", "EDITAR", v -> showEditNotesDialog(game)), margins(-1, 30, -1, 10));
        if (!detailNotes.optString("whereStopped").isEmpty()) page.addView(noteCard("ONDE PAREI", detailNotes.optString("whereStopped")), margins(-1, 5, -1, 0));
        if (!detailNotes.optString("objectives").isEmpty()) page.addView(noteCard("OBJETIVOS", detailNotes.optString("objectives")), margins(-1, 5, -1, 0));
        if (!detailNotes.optString("tips").isEmpty()) page.addView(noteCard("DICAS", detailNotes.optString("tips")), margins(-1, 5, -1, 0));
        if (!detailNotes.optString("commands").isEmpty()) page.addView(noteCard("COMANDOS", detailNotes.optString("commands")), margins(-1, 5, -1, 0));
        if (detailNotes.optString("whereStopped").isEmpty() && detailNotes.optString("objectives").isEmpty() && detailNotes.optString("tips").isEmpty() && detailNotes.optString("commands").isEmpty())
            page.addView(text("Nenhuma anotação. Toque em EDITAR; funciona também fora da rede local.", 9, MUTED, false));
        if (game.achievementsAvailable) page.addView(progress(game.progress), margins(-1, 25, -1, 9));
        LinearLayout progressLegend = row();
        progressLegend.addView(text("PROGRESSO", 7, MUTED, true), new LinearLayout.LayoutParams(0, -2, 1));
        progressLegend.addView(text(game.progressLabel(), 8, ACCENT, true));
        page.addView(progressLegend);

        LinearLayout metrics = row();
        metrics.addView(metricCard(game.playedLabel(), "TEMPO JOGADO"), weightedMargins(0, 0, 6, 0));
        metrics.addView(metricCard(game.genre, "GÊNERO"), weightedMargins(6, 0, 0, 0));
        page.addView(metrics, margins(-1, 24, -1, 0));

        if (!game.achievements.isEmpty()) {
            int unlocked = 0; for (Game.Achievement achievement : game.achievements) if (achievement.unlocked) unlocked++;
            page.addView(sectionHeading("CONQUISTAS · " + unlocked + "/" + game.achievements.size(), "BUSCAR", v -> showAchievementBrowser(game)), margins(-1, 32, -1, 10));
            if (game.manualAchievementAllowed) page.addView(text("CATÁLOGO STEAM · PROGRESSO MANUAL · toque para marcar ou desfazer", 7, ACCENT, true), margins(-1, 0, -1, 8));
            int shown = 0;
            for (Game.Achievement achievement : game.achievements) {
                if (shown++ >= 12) break;
                LinearLayout achievementRow = row();
                achievementRow.setGravity(Gravity.CENTER_VERTICAL);
                achievementRow.setPadding(dp(13), dp(13), dp(13), dp(13));
                achievementRow.setBackground(background(SURFACE, 3, LINE, 1));
                achievementRow.addView(achievementBadge(achievement), new LinearLayout.LayoutParams(dp(46), dp(46)));
                LinearLayout achievementCopy = column();
                achievementCopy.addView(text(achievement.title, 11, achievement.unlocked ? TEXT : MUTED, true));
                if (!achievement.description.isEmpty()) achievementCopy.addView(text(achievement.description, 8, MUTED, false), margins(-1, 4, -1, 0));
                achievementRow.addView(achievementCopy, new LinearLayout.LayoutParams(0, -2, 1));
                if (achievement.points > 0) achievementRow.addView(text(achievement.points + " PTS", 7, achievement.unlocked ? ACCENT : MUTED, true));
                if (game.manualAchievementAllowed && (!achievement.unlocked || achievement.manual)) achievementRow.setOnClickListener(v -> showManualAchievementDialog(game, achievement));
                page.addView(achievementRow, margins(-1, 5, -1, 0));
            }
        } else if (game.manualAchievementAllowed) {
            page.addView(sectionHeading("CONQUISTAS", "", null), margins(-1, 32, -1, 10));
            page.addView(text("CATÁLOGO PENDENTE · abra este jogo na seção Conquistas do launcher para localizar os dados oficiais.", 9, MUTED, false));
        } else if (!game.achievementsAvailable) {
            page.addView(sectionHeading("CONQUISTAS", "", null), margins(-1, 32, -1, 10));
            page.addView(text("INDISPONÍVEL · O progresso oficial ainda não foi sincronizado.", 9, MUTED, false));
        }

        boolean favored = isFavorite(game);
        Button favorite = primaryButton(favored ? "★ REMOVER DOS FAVORITOS" : "☆ ADICIONAR AOS FAVORITOS");
        favorite.setOnClickListener(v -> {
            favorite.setEnabled(false);
            bridgeClient.saveFavorite(game, !favored, false, (state, message) -> {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                if ("conflict".equals(state)) showDarkDialog(new AlertDialog.Builder(this).setTitle("Favorito alterado nos dois dispositivos")
                    .setMessage("Escolha manter a decisão feita no celular ou recarregar a escolha do launcher.")
                    .setPositiveButton("MANTER CELULAR", (d, w) -> bridgeClient.saveFavorite(game, !favored, true, (result, detail) -> { Toast.makeText(this, detail, Toast.LENGTH_LONG).show(); showDetails(game); }))
                    .setNegativeButton("USAR LAUNCHER", (d, w) -> { bridgeClient.discardLibraryState(game.id); showDetails(game); })
                    .setNeutralButton("CANCELAR", null).create());
                else showDetails(game);
            });
        });
        page.addView(favorite, margins(-1, 24, -1, 0, 50));
        boolean wants = bridgeClient.wantToPlay(game);
        Button want = button(wants ? "✓ NA LISTA QUERO JOGAR" : "+ QUERO JOGAR ESTE JOGO");
        want.setTextSize(8); want.setLetterSpacing(.1f); want.setTextColor(wants ? Color.rgb(8, 11, 8) : ACCENT);
        want.setBackground(interactiveBackground(wants ? ACCENT : SURFACE, 3, ACCENT, 1, wants ? Color.argb(65, 9, 10, 12) : Color.argb(48, 157, 255, 59)));
        want.setOnClickListener(v -> {
            want.setEnabled(false);
            bridgeClient.saveWantToPlay(game, !wants, false, (state, message) -> {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                if ("conflict".equals(state)) showDarkDialog(new AlertDialog.Builder(this).setTitle("Lista alterada nos dois dispositivos")
                    .setMessage("Escolha manter a decisão feita no celular ou recarregar a escolha do launcher.")
                    .setPositiveButton("MANTER CELULAR", (d, w) -> bridgeClient.saveWantToPlay(game, !wants, true, (result, detail) -> { Toast.makeText(this, detail, Toast.LENGTH_LONG).show(); showDetails(game); }))
                    .setNegativeButton("USAR LAUNCHER", (d, w) -> { bridgeClient.discardLibraryState(game.id); showDetails(game); })
                    .setNeutralButton("CANCELAR", null).create());
                else showDetails(game);
            });
        });
        page.addView(want, margins(-1, 8, -1, 0, 50));
        TextView future = text("DADOS SINCRONIZADOS PELO BRUMCLASSICS OFICIAL", 7, MUTED, true);
        future.setGravity(Gravity.CENTER);
        future.setLetterSpacing(.11f);
        page.addView(future, margins(-1, 15, -1, 28));
        setScreen("details", scroll);
    }

    private void showAchievementBrowser(Game game) {
        LinearLayout root = column();
        root.setPadding(dp(18), dp(6), dp(18), dp(10));
        EditText search = pairingField("Buscar por nome ou descrição", "");
        root.addView(search, margins(-1, 0, -1, 10));
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = column();
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, dp(430)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("CONQUISTAS · " + game.title).setView(root)
            .setNegativeButton("FECHAR", null).create();
        Runnable render = () -> {
            list.removeAllViews();
            String filter = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            int found = 0;
            for (Game.Achievement item : game.achievements) {
                String searchable = (item.title + " " + item.description).toLowerCase(Locale.ROOT);
                if (!filter.isEmpty() && !searchable.contains(filter)) continue;
                found++;
                LinearLayout row = row();
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(12), dp(12), dp(12));
                row.setBackground(background(SURFACE, 3, LINE, 1));
                row.addView(achievementBadge(item), new LinearLayout.LayoutParams(dp(46), dp(46)));
                LinearLayout copy = column();
                copy.addView(text(item.title, 11, item.unlocked ? TEXT : MUTED, true));
                String detail = item.description + (item.manual ? " · REGISTRO MANUAL" : item.unlocked ? " · OFICIAL" : "");
                if (!detail.trim().isEmpty()) copy.addView(text(detail, 8, item.manual ? ACCENT : MUTED, false), margins(-1, 4, -1, 0));
                row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
                if (game.manualAchievementAllowed && (!item.unlocked || item.manual)) row.setOnClickListener(v -> { dialog.dismiss(); showManualAchievementDialog(game, item); });
                list.addView(row, margins(-1, 3, -1, 3));
            }
            if (found == 0) list.addView(text("Nenhuma conquista encontrada.", 10, MUTED, false), margins(-1, 18, -1, 18));
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            public void onTextChanged(CharSequence s, int st, int before, int count) { render.run(); }
            public void afterTextChanged(Editable e) {}
        });
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            render.run();
        });
        dialog.show();
    }

    private void showManualAchievementDialog(Game game, Game.Achievement achievement) {
        if (achievement == null) return;
        boolean unlock = !achievement.manual;
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(unlock ? "MARCAR COMO DESBLOQUEADA?" : "DESMARCAR CONQUISTA?")
            .setMessage(achievement.title + "\n\n" + achievement.description + "\n\nO progresso ficará identificado como manual.")
            .setPositiveButton(unlock ? "MARCAR" : "DESMARCAR", null)
            .setNegativeButton("CANCELAR", null).create();
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(unlock ? ACCENT : Color.rgb(255, 92, 92));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                v.setEnabled(false);
                bridgeClient.setManualAchievement(game, achievement, unlock, new BridgeClient.ClassicsCallback() {
                    public void onResult(org.json.JSONObject result) { dialog.dismiss(); Toast.makeText(MainActivity.this, unlock ? "Conquista marcada como desbloqueada." : "Conquista desmarcada.", Toast.LENGTH_LONG).show(); bridgeClient.fetchSnapshot(); }
                    public void onError(String message) { v.setEnabled(true); Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show(); }
                });
            });
        });
        dialog.show();
    }

    private ImageView achievementBadge(Game.Achievement achievement) {
        return achievementBadge(achievement.unlocked, achievement.badgeUrl);
    }

    private ImageView achievementBadge(boolean unlocked, String badgeUrl) {
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setPadding(dp(6), dp(6), dp(6), dp(6));
        image.setBackground(background(RAISED, 7, LINE, 1));
        image.setImageResource(unlocked ? android.R.drawable.btn_star_big_on : android.R.drawable.ic_lock_lock);
        image.setColorFilter(unlocked ? ACCENT : MUTED);
        image.setAlpha(unlocked ? 1f : .55f);
        String source = badgeUrl == null ? "" : badgeUrl.trim();
        if (source.isEmpty()) return image;
        Bitmap cached = gamingBadgeCache.get(source);
        if (cached != null) {
            image.clearColorFilter();
            image.setPadding(0, 0, 0, 0);
            image.setImageBitmap(cached);
            return image;
        }
        badgeExecutor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(source);
                String host = url.getHost().toLowerCase(Locale.ROOT);
                boolean knownHost = host.equals("i.retroachievements.org") || host.equals("steamstatic.com")
                    || host.endsWith(".steamstatic.com") || host.equals("akamaihd.net") || host.endsWith(".akamaihd.net");
                if (!"https".equalsIgnoreCase(url.getProtocol()) || !knownHost) return;
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(6000); connection.setReadTimeout(8000); connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "BRUMCLASSICS-Android");
                if (connection.getResponseCode() != 200 || connection.getContentLengthLong() > 2 * 1024 * 1024) return;
                byte[] buffer = new byte[8192]; int read; int total = 0;
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                try (InputStream input = connection.getInputStream()) {
                    while ((read = input.read(buffer)) != -1) { total += read; if (total > 2 * 1024 * 1024) return; output.write(buffer, 0, read); }
                }
                byte[] bytes = output.toByteArray();
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                if (options.outWidth < 1 || options.outHeight < 1 || options.outWidth > 4096 || options.outHeight > 4096) return;
                options.inJustDecodeBounds = false;
                options.inSampleSize = Math.max(1, Math.max(options.outWidth, options.outHeight) / 128);
                Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                if (bitmap != null) {
                    gamingBadgeCache.put(source, bitmap);
                    handler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        image.clearColorFilter();
                        image.setPadding(0, 0, 0, 0);
                        image.setImageBitmap(bitmap);
                        UiMotion.fadeInImage(image, 1f, 160L, this::animationsEnabled);
                    });
                }
            } catch (Exception ignored) { }
            finally { if (connection != null) connection.disconnect(); }
        });
        return image;
    }

    private void showAchievements() {
        ScrollView scroll = scroll();
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(brandHeader("CONQUISTAS"));
        page.addView(text("Todos os seus jogos", 29, TEXT, true), margins(-1, 26, -1, 5));
        page.addView(text("Pesquise um jogo para consultar o catálogo e alterar o progresso permitido.", 11, MUTED, false));
        EditText search = pairingField("Pesquisar jogo, plataforma ou loja", "");
        page.addView(search, margins(-1, 20, -1, 10, 48));

        LinearLayout sortRow = row();
        sortRow.setGravity(Gravity.CENTER_VERTICAL);
        sortRow.setPadding(dp(12), dp(8), dp(12), dp(8));
        sortRow.setBackground(background(SURFACE, 6, LINE, 1));
        Switch closestSwitch = new Switch(this);
        closestSwitch.setText("Mais perto de 100% primeiro");
        closestSwitch.setTextColor(TEXT);
        closestSwitch.setChecked(achievementsClosestFirst);
        sortRow.addView(closestSwitch, new LinearLayout.LayoutParams(-1, -2));
        page.addView(sortRow, margins(-1, 0, -1, 12));

        LinearLayout list = column();
        page.addView(list);
        Runnable render = () -> {
            list.removeAllViews();
            String filter = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            int found = 0;

            List<LocalClassic> matchingClassics = new ArrayList<>();
            for (LocalClassic c : classicsRepository.all()) {
                if (c.achievements.isEmpty() && c.raGameId <= 0) continue;
                String searchable = (c.title + " " + c.systemId + " retroachievements").toLowerCase(Locale.ROOT);
                if (!filter.isEmpty() && !searchable.contains(filter)) continue;
                matchingClassics.add(c);
            }
            List<LocalClassic> sortedClassics = MobileUiRules.sortAchievements(
                    matchingClassics,
                    achievementsClosestFirst,
                    c -> c.achievements.isEmpty() ? 0 : c.progressPercent(),
                    c -> c.title
            );
            if (!sortedClassics.isEmpty()) {
                list.addView(sectionHeading("CLASSICS NO ANDROID · RETROACHIEVEMENTS", sortedClassics.size() + " JOGOS", null),
                        margins(-1, 6, -1, 8));
                for (LocalClassic classic : sortedClassics) {
                    found++;
                    LinearLayout card = row();
                    card.setGravity(Gravity.CENTER_VERTICAL);
                    card.setPadding(dp(15), dp(15), dp(15), dp(15));
                    card.setBackground(background(SURFACE, 4, LINE, 1));
                    LinearLayout copy = column();
                    copy.addView(text(classic.title, 14, TEXT, true));
                    String detail = classic.achievements.isEmpty()
                            ? ("RA ID #" + classic.raGameId + " · TOQUE PARA CONSULTAR")
                            : (classic.unlockedCount() + "/" + classic.achievements.size() + " DESBLOQUEADAS · " + classic.progressPercent() + "%");
                    copy.addView(text(detail, 8, classic.unlockedCount() > 0 ? ACCENT : MUTED, true), margins(-1, 5, -1, 0));
                    copy.addView(text(classicPlatform(classic) + " · RETROACHIEVEMENTS", 7, MUTED, false), margins(-1, 4, -1, 0));
                    card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
                    card.addView(text("ABRIR  ›", 8, ACCENT, true));
                    card.setOnClickListener(v -> {
                        gamingOrientationLocked = true;
                        gamingDetailsReturnScreen = "achievements";
                        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                        showGamingClassicGame(classic);
                    });
                    list.addView(card, margins(-1, 4, -1, 4));
                }
            }

            List<Game> matchingPc = new ArrayList<>();
            for (Game game : games) {
                if (game.achievements.isEmpty() && !game.manualAchievementAllowed) continue;
                String searchable = (game.title + " " + game.platform + " " + game.genre).toLowerCase(Locale.ROOT);
                if (!filter.isEmpty() && !searchable.contains(filter)) continue;
                matchingPc.add(game);
            }
            List<Game> sortedPc = MobileUiRules.sortAchievements(
                    matchingPc,
                    achievementsClosestFirst,
                    g -> {
                        if (g.achievements.isEmpty()) return Math.max(0, Math.min(100, (int) Math.round(g.progress)));
                        int u = 0;
                        for (Game.Achievement a : g.achievements) if (a.unlocked) u++;
                        return Math.round((u * 100f) / g.achievements.size());
                    },
                    g -> g.title
            );
            if (!sortedPc.isEmpty()) {
                list.addView(sectionHeading("BIBLIOTECA NO COMPUTADOR", sortedPc.size() + " JOGOS", null),
                        margins(-1, sortedClassics.isEmpty() ? 6 : 16, -1, 8));
                for (Game game : sortedPc) {
                    found++;
                    int unlocked = 0;
                    for (Game.Achievement item : game.achievements) if (item.unlocked) unlocked++;
                    LinearLayout card = row();
                    card.setGravity(Gravity.CENTER_VERTICAL);
                    card.setPadding(dp(15), dp(15), dp(15), dp(15));
                    card.setBackground(background(SURFACE, 4, LINE, 1));
                    LinearLayout copy = column();
                    copy.addView(text(game.title, 14, TEXT, true));
                    String detail = game.achievements.isEmpty()
                            ? "CATÁLOGO PENDENTE NO LAUNCHER"
                            : unlocked + "/" + game.achievements.size() + " DESBLOQUEADAS · " + Math.round((unlocked * 100f) / game.achievements.size()) + "%";
                    copy.addView(text(detail, 8, game.manualAchievementAllowed ? ACCENT : MUTED, true), margins(-1, 5, -1, 0));
                    copy.addView(text(game.platform.toUpperCase(Locale.ROOT) + " · " + game.genre.toUpperCase(Locale.ROOT), 7, MUTED, false), margins(-1, 4, -1, 0));
                    card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
                    card.addView(text("ABRIR  ›", 8, ACCENT, true));
                    card.setOnClickListener(v -> showDetails(game));
                    list.addView(card, margins(-1, 4, -1, 4));
                }
            }
            if (found == 0) list.addView(text("Nenhum jogo corresponde à pesquisa.", 10, MUTED, false), margins(-1, 24, -1, 24));
        };
        closestSwitch.setOnCheckedChangeListener((btn, checked) -> {
            achievementsClosestFirst = checked;
            render.run();
        });
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            public void onTextChanged(CharSequence s, int st, int before, int count) { render.run(); }
            public void afterTextChanged(Editable e) {}
        });
        render.run();
        page.addView(space(24));
        setScreen("achievements", scroll);
    }

    private void showStats() {
        ScrollView scroll = scroll();
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(backHeader("ESTATÍSTICAS", () -> navigate(statsReturnScreen)));
        page.addView(text("Sua jornada", 29, TEXT, true), margins(-1, 26, -1, 5));
        page.addView(text("Resumo real da sua biblioteca sincronizada e dos clássicos jogados neste dispositivo.", 11, MUTED, false));

        LinearLayout first = row();
        first.addView(metricCard(String.valueOf(games.size()), "JOGOS"), weightedMargins(0, 0, 6, 0));
        first.addView(metricCard(totalHours() + " h", "HORAS JOGADAS"), weightedMargins(6, 0, 0, 0));
        page.addView(first, margins(-1, 26, -1, 0));
        LinearLayout second = row();
        second.addView(metricCard(String.valueOf(countStatus(Game.Status.COMPLETED)), "CONCLUÍDOS"), weightedMargins(0, 0, 6, 0));
        second.addView(metricCard(averageProgress() + "%", "PROGRESSO MÉDIO"), weightedMargins(6, 0, 0, 0));
        page.addView(second, margins(-1, 12, -1, 0));
        List<LocalClassic> phoneClassics = classicsRepository.all();
        long localSeconds = 0; for (LocalClassic game : phoneClassics) localSeconds += game.creditedSeconds;
        if (!phoneClassics.isEmpty()) {
            page.addView(sectionHeading("CLASSICS NO ANDROID", "ABRIR", v -> showClassics()), margins(-1, 30, -1, 12));
            LinearLayout local = row();
            local.addView(metricCard(String.valueOf(phoneClassics.size()), "ROMS LOCAIS"), weightedMargins(0, 0, 6, 0));
            local.addView(metricCard(formatClassicTime(localSeconds), "TEMPO LOCAL"), weightedMargins(6, 0, 0, 0));
            page.addView(local);
        }

        LinearLayout achievementsAccess = row();
        achievementsAccess.setGravity(Gravity.CENTER_VERTICAL);
        achievementsAccess.setPadding(dp(15), dp(14), dp(15), dp(14));
        achievementsAccess.setBackground(background(SURFACE, 6, LINE, 1));
        LinearLayout achievementsCopy = column();
        achievementsCopy.addView(text("CONQUISTAS", 13, TEXT, true));
        achievementsCopy.addView(text("Pesquisar jogos, progresso e catálogos manuais", 8, MUTED, false), margins(-1, 5, -1, 0));
        achievementsAccess.addView(achievementsCopy, new LinearLayout.LayoutParams(0, -2, 1));
        achievementsAccess.addView(text("ABRIR  ›", 8, ACCENT, true));
        achievementsAccess.setOnClickListener(v -> showAchievements());
        page.addView(achievementsAccess, margins(-1, 28, -1, 0));

        org.json.JSONObject sessionSummary = experience.optJSONObject("sessions") == null ? new org.json.JSONObject() : experience.optJSONObject("sessions").optJSONObject("summary");
        org.json.JSONObject achievementSummary = experience.optJSONObject("achievements") == null ? new org.json.JSONObject() : experience.optJSONObject("achievements");
        page.addView(sectionHeading("ESTADO AO VIVO", "", null), margins(-1, 34, -1, 14));
        LinearLayout live = row();
        int activeSessions = sessionSummary == null ? 0 : sessionSummary.optInt("active", 0);
        int completedSessions = sessionSummary == null ? 0 : sessionSummary.optInt("completed", 0);
        live.addView(metricCard(String.valueOf(activeSessions), "SESSÕES ATIVAS"), weightedMargins(0, 0, 6, 0));
        live.addView(metricCard(String.valueOf(completedSessions), "SESSÕES CONCLUÍDAS"), weightedMargins(6, 0, 0, 0));
        page.addView(live);
        org.json.JSONObject nextCompletion = achievementSummary.optJSONObject("nextCompletion");
        if (nextCompletion != null) {
            LinearLayout target = column(); target.setPadding(dp(14), dp(14), dp(14), dp(14)); target.setBackground(background(SURFACE, 4, LINE, 1));
            target.addView(eyebrow("PRÓXIMO 100%"));
            target.addView(text(nextCompletion.optString("gameTitle", "Jogo"), 14, TEXT, true), margins(-1, 7, -1, 3));
            target.addView(text(nextCompletion.optInt("percent", 0) + "% · faltam " + nextCompletion.optInt("remaining", 0) + " conquistas", 9, ACCENT, true));
            page.addView(target, margins(-1, 10, -1, 0));
        }

        page.addView(sectionHeading("DISTRIBUIÇÃO POR PLATAFORMA", "", null), margins(-1, 34, -1, 18));
        for (String platform : uniquePlatforms()) {
            int count = countPlatform(platform);
            LinearLayout legend = row();
            legend.addView(text(platform.toUpperCase(), 8, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
            legend.addView(text(count + " JOGO" + (count == 1 ? "" : "S"), 7, MUTED, true));
            page.addView(legend);
            page.addView(progress(Math.round(count * 100f / Math.max(1, games.size()))), margins(-1, 8, -1, 17));
        }
        page.addView(space(24));
        setScreen("stats", scroll);
    }

    private void showProfile() {
        ScrollView scroll = scroll();
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(brandHeader("PERFIL"));

        LinearLayout identity = row();
        identity.setGravity(Gravity.CENTER_VERTICAL);
        ImageView avatar = new ImageView(this);
        avatar.setImageResource(com.brumclassics.mobile.R.drawable.ic_launcher);
        avatar.setBackground(background(SURFACE, 40, LINE, 1));
        identity.addView(avatar, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout name = column();
        name.setPadding(dp(16), 0, 0, 0);
        String profileDisplay = !syncedProfileName.isEmpty()
                ? syncedProfileName.toUpperCase(Locale.ROOT)
                : ((Build.MODEL == null || Build.MODEL.trim().isEmpty()) ? "CONTA DO DISPOSITIVO" : Build.MODEL.trim().toUpperCase(Locale.ROOT));
        String profileSub = repository.isSynchronizedLibrary()
                ? "BIBLIOTECA SINCRONIZADA"
                : (bridgeClient.isConfigured() ? "AGUARDANDO SINCRONIZAÇÃO" : "COMPUTADOR NÃO PAREADO");
        name.addView(text(profileDisplay, 18, TEXT, true));
        name.addView(text(profileSub, 7, ACCENT, true), margins(-1, 5, -1, 0));
        identity.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(identity, margins(-1, 22, -1, 20));

        List<Game> noteConflictGames = new ArrayList<>();
        for (Game g : games) {
            if (bridgeClient.companionNotes(g).optBoolean("conflict", false)) noteConflictGames.add(g);
        }
        int saveConflicts = nativeAutoSaveQueue == null ? 0 : nativeAutoSaveQueue.conflictCount();
        int totalConflicts = saveConflicts + noteConflictGames.size();
        if (totalConflicts > 0) {
            LinearLayout conflictRow = row();
            conflictRow.setGravity(Gravity.CENTER_VERTICAL);
            conflictRow.setPadding(dp(15), dp(14), dp(15), dp(14));
            conflictRow.setBackground(background(Color.rgb(42, 30, 16), 8, Color.rgb(255, 196, 102), 1));
            LinearLayout copy = column();
            copy.addView(text("CONFLITOS DE SINCRONIZAÇÃO · " + totalConflicts, 11, Color.rgb(255, 196, 102), true));
            copy.addView(text("Saves ou anotações divergiram entre este celular e o PC. Toque para resolver.", 9, TEXT, false), margins(-1, 4, -1, 0));
            conflictRow.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
            conflictRow.addView(text("RESOLVER ›", 8, Color.rgb(255, 196, 102), true));
            conflictRow.setOnClickListener(v -> showConflictsDialog(noteConflictGames));
            page.addView(conflictRow, margins(-1, 0, -1, 14));
        }

        LinearLayout diagRow = row();
        diagRow.setGravity(Gravity.CENTER_VERTICAL);
        diagRow.setPadding(dp(15), dp(14), dp(15), dp(14));
        diagRow.setBackground(background(SURFACE, 6, LINE, 1));
        LinearLayout diagCopy = column();
        diagCopy.addView(text("DIAGNÓSTICO", 11, TEXT, true));
        MobileSyncState.Summary diagState = MobileSyncState.summarize(
                syncState, bridgeClient.isConfigured(), games.size(),
                bridgeClient.pendingChanges(), bridgeClient.lastSuccessfulSyncAt());
        diagCopy.addView(text(diagState.title + " · " + games.size() + " jogos em cache", 9, MUTED, false), margins(-1, 4, -1, 0));
        diagRow.addView(diagCopy, new LinearLayout.LayoutParams(0, -2, 1));
        diagRow.addView(text("ABRIR  ›", 8, ACCENT, true));
        diagRow.setOnClickListener(v -> {
            ScrollView diagScroll = scroll();
            LinearLayout wrap = column();
            wrap.setPadding(dp(16), dp(12), dp(16), dp(12));
            wrap.addView(diagnosticsCard());
            diagScroll.addView(wrap);
            showDarkDialog(new AlertDialog.Builder(this).setTitle("Diagnóstico de Conexão e Cache")
                    .setView(diagScroll).setPositiveButton("Fechar", null).create());
        });
        page.addView(diagRow, margins(-1, 0, -1, 18));

        page.addView(sectionHeading("CONEXÃO LOCAL SEGURA", "", null), margins(-1, 4, -1, 10));
        LinearLayout integration = column();
        integration.setPadding(dp(16), dp(16), dp(16), dp(16));
        integration.setBackground(background(SURFACE, 6, LINE, 1));
        LinearLayout connTop = row();
        connTop.setGravity(Gravity.CENTER_VERTICAL);
        connTop.addView(connectionDotView(), margins(18, 0, 10, 0, 18));
        boolean configured = bridgeClient.isConfigured();
        TextView connStatusText = text(configured ? syncDetail : "Use QR Code ou código temporário em Configurações → MÓVEL.", 11, TEXT, true);
        connStatusText.setTag("brum_connection_label");
        connTop.addView(connStatusText, new LinearLayout.LayoutParams(0, -2, 1));
        integration.addView(connTop);
        if (configured) {
            integration.addView(text(bridgeClient.endpointLabel(), 9, MUTED, false), margins(-1, 6, -1, 0));
        }
        if (repository.isSynchronizedLibrary()) {
            integration.addView(text(bridgeClient.offlineSummary(), 8, MUTED, false), margins(-1, 6, -1, 0));
        }
        LinearLayout pairBtns = row();
        Button qrBtn = gamingAction("LER QR CODE", !configured, v -> launchQrScanner(REQUEST_QR_PAIR, "pair"));
        Button syncOrManualBtn = gamingAction(configured ? "SINCRONIZAR AGORA" : "CONECTAR MANUALMENTE", configured,
                v -> { if (configured) bridgeClient.fetchSnapshot(); else showPairDialog("", 46991, "", ""); });
        pairBtns.addView(qrBtn, weightedMargins(0, 0, 5, 0));
        pairBtns.addView(syncOrManualBtn, weightedMargins(5, 0, 0, 0));
        qrBtn.getLayoutParams().height = dp(44);
        syncOrManualBtn.getLayoutParams().height = dp(44);
        integration.addView(pairBtns, margins(-1, 14, -1, 0));
        if (configured) {
            Button disconnect = button("DESCONECTAR ESTE CELULAR");
            disconnect.setTextSize(7); disconnect.setLetterSpacing(.1f); disconnect.setTextColor(MUTED);
            disconnect.setBackgroundColor(Color.TRANSPARENT);
            disconnect.setOnClickListener(v -> bridgeClient.disconnect(new BridgeClient.PairCallback() {
                public void onSuccess() { syncState = "offline"; syncDetail = "Dados locais"; showProfile(); }
                public void onError(String error) { Toast.makeText(MainActivity.this, error, Toast.LENGTH_LONG).show(); }
            }));
            integration.addView(disconnect, margins(-1, 8, -1, 0, 40));
        }
        page.addView(integration);

        page.addView(sectionHeading("CONTAS E BIBLIOTECAS VINCULADAS", "", null), margins(-1, 24, -1, 10));
        LinearLayout linkedCard = column();
        linkedCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        linkedCard.setBackground(background(SURFACE, 6, LINE, 1));
        String raUser = classicsRepository.raUsername();
        String raSummary = classicsRepository.hasRaRuntimeToken()
                ? "RetroAchievements ativo · " + raUser + " (Popups no jogo habilitados)"
                : (classicsRepository.hasRaWebApiKeyOnly()
                ? "RetroAchievements: apenas Web API Key (" + raUser + ")"
                : "RetroAchievements não conectado");
        linkedCard.addView(text(raSummary, 10, classicsRepository.hasRaRuntimeToken() ? ACCENT : TEXT, true));
        Button raBtn = gamingAction("GERENCIAR RETROACHIEVEMENTS", false, v -> showGamingRetroAccount());
        linkedCard.addView(raBtn, margins(-1, 8, -1, 10, 42));
        ClassicDriveCloudRules.ScanCheckpoint cp = driveCloudService.getCheckpoint();
        linkedCard.addView(text(cp.rootFolderId.isEmpty()
                ? "Google Drive: nenhuma pasta configurada"
                : "Google Drive: " + cp.itemsById.size() + " clássico(s) catalogados", 10, TEXT, true));
        Button driveBtn = gamingAction("GERENCIAR GOOGLE DRIVE", false, v -> showGamingDriveDialog());
        linkedCard.addView(driveBtn, margins(-1, 8, -1, 0, 42));
        page.addView(linkedCard);

        page.addView(sectionHeading("CONTEÚDO DO USUÁRIO", "", null), margins(-1, 24, -1, 10));
        page.addView(profileNavRow("BRUMCOMPANION", "Jogo ativo, anotações e desempenho", false, v -> showCompanion()), margins(-1, 0, -1, 10));
        page.addView(profileNavRow("CONQUISTAS", "Progresso dos jogos e CLASSICS", false, v -> showAchievements()), margins(-1, 0, -1, 10));
        page.addView(profileNavRow("ESTATÍSTICAS", "Tempo de jogo, sessões concluídas e próximo 100%", false, v -> openStatsFrom("profile")), margins(-1, 0, -1, 10));
        page.addView(profileNavRow("B-CARD", "Envie um jogo instalado ao computador", false, v -> openBCardLibraryFrom("profile")), margins(-1, 0, -1, 10));
        page.addView(profileNavRow("BRUMMOMENTS", "Galeria pessoal de capturas e locais offline", false, v -> openMomentsFrom("profile")), margins(-1, 0, -1, 10));
        String classicsSubtitle = classicsRepository.romFolderConfigured()
                ? classicsRepository.all().size() + " ROM(s) em " + classicsRepository.romFolderName()
                : "Autorize sua pasta local de ROMs";
        page.addView(profileNavRow("CLASSICS NO ANDROID", classicsSubtitle, false, v -> { classicsReturnScreen = "profile"; showClassics(); }), margins(-1, 0, -1, 10));
        page.addView(profileNavRow("CONFIGURAÇÕES DO APLICATIVO", "Armazenamento, vídeo, controles, saves, 19 núcleos e B-CARD", true, v -> openSettingsFrom("profile")));

        page.addView(sectionHeading("ATUALIZAÇÕES", "", null), margins(-1, 24, -1, 10));
        LinearLayout updateCard = column();
        updateCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        updateCard.setBackground(background(SURFACE, 4, LINE, 1));
        String updateHeading = mobileUpdate == null ? "BRUMCLASSICS+ " + MobileUpdateManager.CURRENT_VERSION : "NOVA VERSÃO " + mobileUpdate.version;
        updateCard.addView(eyebrow("ATUALIZAÇÃO DO APLICATIVO"));
        updateCard.addView(text(updateHeading, 14, TEXT, true), margins(-1, 8, -1, 5));
        updateCard.addView(text(mobileUpdateDetail, 9, MUTED, false));
        if ("downloading".equals(mobileUpdateState) || "ready".equals(mobileUpdateState) || "permission".equals(mobileUpdateState)) {
            updateCard.addView(progress(mobileUpdatePercent), margins(-1, 13, -1, 0));
        }
        if (mobileUpdate != null) {
            String source = "github".equals(mobileUpdate.source) ? "GITHUB OFICIAL" : "REDE LOCAL";
            updateCard.addView(text(source + " · " + formatMegabytes(mobileUpdate.size) + " · SHA-256 VERIFICADO", 7, ACCENT, true), margins(-1, 10, -1, 0));
            if (!mobileUpdate.notes.trim().isEmpty()) updateCard.addView(text(mobileUpdate.notes, 8, MUTED, false), margins(-1, 8, -1, 0));
        }
        Button updateAction = primaryButton(mobileUpdate == null ? "VERIFICAR AGORA" : "ATUALIZAR");
        updateAction.setEnabled(!"checking".equals(mobileUpdateState) && !"downloading".equals(mobileUpdateState));
        updateAction.setOnClickListener(v -> {
            if (mobileUpdate == null) updateManager.check(true); else updateManager.downloadAndInstall();
        });
        updateCard.addView(updateAction, margins(-1, 15, -1, 0, 46));
        updateCard.addView(text("O Android sempre pedirá sua confirmação antes de instalar. Biblioteca offline, capas e anotações permanecem no aparelho.", 7, MUTED, false), margins(-1, 10, -1, 0));
        page.addView(updateCard);

        page.addView(noteCard("PRIVACIDADE E SEGURANÇA",
                "Tokens do launcher, RetroAchievements e controles MURB ficam cifrados no Android Keystore. Nenhuma telemetria ou senha bruta é armazenada."),
                margins(-1, 18, -1, 10));
        page.addView(gamingAction("Licenças de terceiros", false, v -> showThirdPartyLicensesDialog()),
                margins(-1, 0, -1, 6, 44));
        page.addView(text("BRUMCLASSICS+ · " + MobileUpdateManager.DISPLAY_VERSION, 7, Color.rgb(66, 71, 80), true), margins(-1, 24, -1, 28));
        setScreen("profile", scroll);
    }

    private void showConflictsDialog(List<Game> noteConflictGames) {
        LinearLayout panel = gamingDialogPanel();
        if (nativeAutoSaveQueue != null) {
            for (NativeAutoSaveQueue.Entry entry : nativeAutoSaveQueue.allEntries()) {
                if (!entry.conflict) continue;
                LinearLayout row = column();
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                row.setBackground(background(SURFACE, 8, Color.rgb(255, 196, 102), 1));
                row.addView(text("SAVE .SRM · " + (entry.title.isEmpty() ? entry.canonicalGameId : entry.title), 12, TEXT, true));
                row.addView(text(entry.lastError.isEmpty() ? "Divergência entre save do celular e do PC." : entry.lastError,
                        10, Color.rgb(255, 196, 102), false), margins(-1, 3, -1, 8));
                LinearLayout btns = row();
                Button keepPhone = gamingAction("Usar celular", true, v -> {
                    resolveQueuedSaveConflict(entry, "keep_phone");
                });
                Button usePc = gamingAction("Usar PC", false, v -> {
                    resolveQueuedSaveConflict(entry, "use_pc");
                });
                btns.addView(keepPhone, weightedMargins(0, 0, 5, 0));
                btns.addView(usePc, weightedMargins(5, 0, 0, 0));
                keepPhone.getLayoutParams().height = dp(40);
                usePc.getLayoutParams().height = dp(40);
                row.addView(btns);
                panel.addView(row, margins(-1, 0, -1, 10));
            }
        }
        if (noteConflictGames != null) {
            for (Game g : noteConflictGames) {
                LinearLayout row = column();
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                row.setBackground(background(SURFACE, 8, LINE, 1));
                row.addView(text("ANOTAÇÕES · " + g.title, 12, TEXT, true));
                row.addView(text(bridgeClient.companionConflictSummary(g.id), 10, MUTED, false), margins(-1, 3, -1, 8));
                Button discard = gamingAction("Usar anotações do PC (descartar rascunho local)", false, v -> {
                    bridgeClient.discardCompanionDraft(g.id);
                    Toast.makeText(this, "Rascunho local descartado para " + g.title, Toast.LENGTH_SHORT).show();
                    showProfile();
                });
                row.addView(discard, new LinearLayout.LayoutParams(-1, dp(40)));
                panel.addView(row, margins(-1, 0, -1, 10));
            }
        }
        if (panel.getChildCount() == 0) {
            panel.addView(text("Nenhum conflito pendente.", 12, MUTED, false));
        }
        ScrollView scroll = scroll();
        scroll.addView(panel);
        showDarkDialog(new AlertDialog.Builder(this).setTitle("Conflitos de Sincronização").setView(scroll).setPositiveButton("Fechar", null).create());
    }

    private void resolveQueuedSaveConflict(NativeAutoSaveQueue.Entry entry, String choice) {
        if (entry == null || nativeAutoSaveQueue == null || !bridgeClient.isConfigured() || !"connected".equals(syncState)) {
            Toast.makeText(this, "Conecte-se ao PC para resolver conflitos de save.", Toast.LENGTH_SHORT).show();
            return;
        }
        File sysDir = new File(new File(getFilesDir(), "integrated-emulator"), "system");
        IntegratedEmulatorLaunch target = new IntegratedEmulatorLaunch(
                entry.canonicalGameId,
                entry.title.isEmpty() ? entry.canonicalGameId : entry.title,
                entry.canonicalGameId,
                entry.systemId,
                "",
                entry.coreId,
                entry.coreId,
                entry.coreVersion,
                "",
                0,
                null,
                "",
                new File(entry.saveFilePath),
                entry.manifestFilePath.isEmpty() ? null : new File(entry.manifestFilePath),
                sysDir
        );
        bridgeClient.syncNativeSaveAsync(target, entry.linkedGameId, choice, new BridgeClient.NativeSaveSyncCallback() {
            @Override public void onResult(BridgeClient.NativeSaveSyncResult result) {
                if ("synced".equals(result.status) || "up-to-date".equals(result.status)) {
                    nativeAutoSaveQueue.remove(entry.canonicalGameId);
                }
                Toast.makeText(MainActivity.this, result.message, Toast.LENGTH_LONG).show();
                if ("profile".equals(currentScreen)) showProfile();
                else if ("settings".equals(currentScreen)) showSettings();
            }

            @Override public void onError(String safeMessage) {
                Toast.makeText(MainActivity.this, safeMessage, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showSettings() {
        android.content.SharedPreferences prefs = getSharedPreferences("brum_mobile_prefs", MODE_PRIVATE);
        ScrollView scroll = scroll();
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(backHeader("CONFIGURAÇÕES", () -> navigate(settingsReturnScreen)));
        page.addView(text("Preferências do BRUMCLASSICS+", 24, TEXT, true), margins(-1, 18, -1, 4));
        page.addView(text("Armazenamento, gráficos, controles, saves automáticos, núcleos integrados e B-CARD.", 10, MUTED, false));

        // 1. Armazenamento e Biblioteca Local
        page.addView(sectionHeading("1 · ARMAZENAMENTO E BIBLIOTECA LOCAL", "", null), margins(-1, 24, -1, 10));
        page.addView(text(classicsRepository.romFolderConfigured()
                ? "Pasta de ROMs selecionada: " + classicsRepository.romFolderName()
                : "Nenhuma pasta de ROMs autorizada neste celular.", 11, TEXT, true));
        Button romBtn = primaryButton(classicsRepository.romFolderConfigured() ? "ALTERAR PASTA DE ROMS" : "SELECIONAR PASTA DE ROMS");
        romBtn.setOnClickListener(v -> chooseTree(REQUEST_ROM_TREE));
        page.addView(romBtn, margins(-1, 10, -1, 8, 46));
        if (classicsRepository.romFolderConfigured()) {
            Button rescanBtn = gamingAction("Verificar pasta de ROMs agora", false, v -> {
                Toast.makeText(this, "Verificando pasta de ROMs…", Toast.LENGTH_SHORT).show();
                modelExecutor.execute(() -> {
                    try {
                        classicsRepository.scan();
                        verifiedGamingClassics = classicsRepository.accessibleForGaming();
                        handler.post(() -> {
                            Toast.makeText(this, "Pasta de ROMs atualizada.", Toast.LENGTH_SHORT).show();
                            if ("settings".equals(currentScreen)) showSettings();
                        });
                    } catch (Exception error) {
                        handler.post(() -> Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show());
                    }
                });
            });
            page.addView(rescanBtn, margins(-1, 0, -1, 8, 44));
        }
        ClassicDriveCloudRules.ScanCheckpoint driveCp = driveCloudService.getCheckpoint();
        String freeSpaceText = Formatter.formatFileSize(this, driveCloudService.getAvailableFreeSpaceBytes());
        page.addView(text(driveCp.rootFolderId.isEmpty()
                ? "Google Drive · Espaço livre no aparelho: " + freeSpaceText
                : "Google Drive: " + driveCp.itemsById.size() + " catálogo(s) · Livre: " + freeSpaceText,
                10, MUTED, false), margins(-1, 4, -1, 6));
        page.addView(gamingAction("Configurar biblioteca em nuvem (Google Drive)", false, v -> showGamingDriveDialog()),
                margins(-1, 0, -1, 8, 44));
        page.addView(offlinePreferenceToggle("CAPAS OFFLINE OTIMIZADAS", "Miniaturas menores economizam dados e armazenamento", "offline_covers", bridgeClient.offlineCovers()));
        page.addView(offlinePreferenceToggle("ATIVIDADE OFFLINE", "Sessões recentes ficam disponíveis sem o computador", "offline_activity", bridgeClient.offlineActivity()));
        if (MobileUiRules.SHOW_NOTIFICATION_CENTER) {
            page.addView(offlinePreferenceToggle("NOTIFICAÇÕES OFFLINE", "Central útil, sem repetir avisos iguais", "offline_notifications", bridgeClient.offlineNotifications()));
        }

        // 2. Vídeo e Resolução
        page.addView(sectionHeading("2 · VÍDEO E RESOLUÇÃO", "", null), margins(-1, 24, -1, 10));
        GraphicsResolutionRules.Settings gfxSettings = GraphicsResolutionPack.load(this);
        page.addView(text("Perfil gráfico ativo: " + gfxSettings.profile + " · multiplicador " + gfxSettings.globalMultiplier + "x · filtro: " + gfxSettings.globalVideoFilter,
                10, MUTED, false), margins(-1, 0, -1, 8));
        page.addView(gamingAction("Configurar resolução, filtros e PSP HD", false, v -> showGamingGraphicsDialog()),
                margins(-1, 0, -1, 10, 44));
        Switch defaultFill = new Switch(this);
        defaultFill.setText("Preencher tela por padrão ao abrir jogo");
        defaultFill.setTextColor(TEXT);
        defaultFill.setChecked(prefs.getBoolean("default_fill_display", false));
        defaultFill.setOnCheckedChangeListener((button, checked) -> prefs.edit().putBoolean("default_fill_display", checked).apply());
        page.addView(defaultFill, margins(-1, 4, -1, 8));

        // 3. Controles e Interface
        page.addView(sectionHeading("3 · CONTROLES E INTERFACE", "", null), margins(-1, 24, -1, 10));
        page.addView(gamingAction("Assistente Tucho", false, v -> showTuchoPreferences()),
                margins(-1, 0, -1, 6, 44));
        page.addView(text(tuchoAssistant.modeLabel(), 10, MUTED, false), margins(-1, 0, -1, 10));
        page.addView(gamingAction("Controles conectados e Gamepad para PC (LAN)", false, v -> showGamingControllers()),
                margins(-1, 0, -1, 10, 44));
        Switch haptics = new Switch(this);
        haptics.setText("Vibração tátil nos botões virtuais");
        haptics.setTextColor(TEXT);
        haptics.setChecked(prefs.getBoolean("virtual_haptics", true));
        haptics.setOnCheckedChangeListener((button, checked) -> prefs.edit().putBoolean("virtual_haptics", checked).apply());
        page.addView(haptics, margins(-1, 4, -1, 6));

        Switch autoHide = new Switch(this);
        autoHide.setText("Ocultar controle na tela com joystick conectado");
        autoHide.setTextColor(TEXT);
        autoHide.setChecked(prefs.getBoolean("auto_hide_pad_with_controller", false));
        autoHide.setOnCheckedChangeListener((button, checked) -> prefs.edit().putBoolean("auto_hide_pad_with_controller", checked).apply());
        page.addView(autoHide, margins(-1, 4, -1, 6));

        LinearLayout animRow = row();
        animRow.setGravity(Gravity.CENTER_VERTICAL);
        animRow.setPadding(0, dp(10), 0, dp(10));
        LinearLayout animCopy = column();
        animCopy.addView(text("ANIMAÇÕES SUAVES", 11, TEXT, true));
        animCopy.addView(text("Transições de tela e abertura 3D da Pokédex Kanto", 9, MUTED, false), margins(-1, 3, -1, 0));
        animRow.addView(animCopy, new LinearLayout.LayoutParams(0, -2, 1));
        Switch smoothAnimationsSwitch = new Switch(this);
        smoothAnimationsSwitch.setChecked(prefs.getBoolean("smooth_animations", true));
        smoothAnimationsSwitch.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean("smooth_animations", checked).apply();
        });
        animRow.addView(smoothAnimationsSwitch);
        page.addView(animRow, margins(-1, 4, -1, 6));

        // 4. Emulação, Áudio e Saves
        page.addView(sectionHeading("4 · EMULAÇÃO, ÁUDIO E SAVES", "", null), margins(-1, 24, -1, 10));
        Switch autoSaveSync = new Switch(this);
        autoSaveSync.setText("Auto Save Sync com o PC (ao abrir/sair)");
        autoSaveSync.setTextColor(TEXT);
        autoSaveSync.setChecked(prefs.getBoolean("auto_save_sync", true));
        autoSaveSync.setOnCheckedChangeListener((button, checked) -> prefs.edit().putBoolean("auto_save_sync", checked).apply());
        page.addView(autoSaveSync, margins(-1, 2, -1, 8));

        int pendingSrm = nativeAutoSaveQueue == null ? 0 : nativeAutoSaveQueue.pendingCount();
        int conflictSrm = nativeAutoSaveQueue == null ? 0 : nativeAutoSaveQueue.conflictCount();
        page.addView(text("Fila offline de saves (.srm): " + pendingSrm + " pendente(s), " + conflictSrm + " conflito(s).",
                10, conflictSrm > 0 ? Color.rgb(255, 196, 102) : MUTED, true), margins(-1, 2, -1, 6));
        Button syncPendingBtn = gamingAction("Sincronizar saves pendentes", false, v -> drainNativeSaveQueueAsync(true));
        page.addView(syncPendingBtn, margins(-1, 0, -1, 8, 44));
        page.addView(gamingAction("Gerenciar conta RetroAchievements", false, v -> showGamingRetroAccount()),
                margins(-1, 0, -1, 8, 44));
        page.addView(gamingAction("RetroArch e Runtime Logs (compatibilidade)", false, v -> openClassicSettingsFrom("settings")),
                margins(-1, 0, -1, 10, 44));
        page.addView(noteCard("NÚCLEOS INTEGRADOS · BRUM CORE",
                "19 núcleos nativos integrados no aplicativo (GB/GBC, GBA, NES, SNES, Mega Drive/Sega CD/32X, N64, NDS, 3DS/Azahar, PS1, PS2, PSP/PPSSPP, GameCube, Dreamcast, Saturn, Arcade/Neo Geo)."),
                margins(-1, 2, -1, 6));

        // 5. B-CARD · Classics
        page.addView(sectionHeading("5 · B-CARD · CLASSICS", "", null), margins(-1, 24, -1, 10));
        page.addView(text("Modo padrão de inicialização para Classics ao enviar B-CARD ao computador.", 10, MUTED, false), margins(-1, 0, -1, 8));
        String currentBcard = prefs.getString("bcard_classics_mode", "continue-auto");
        LinearLayout bcardRow = row();
        String[][] bcardModes = {
                {"new", "NOVO JOGO"},
                {"continue-auto", "CONTINUAR AUTO"},
                {"continue-manual", "SAVE MANUAL"}
        };
        for (int i = 0; i < bcardModes.length; i++) {
            final String modeKey = bcardModes[i][0];
            Button modeBtn = gamingAction(bcardModes[i][1], modeKey.equals(currentBcard), v -> {
                prefs.edit().putString("bcard_classics_mode", modeKey).apply();
                showSettings();
            });
            modeBtn.setTextSize(10);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i < bcardModes.length - 1) lp.rightMargin = dp(6);
            bcardRow.addView(modeBtn, lp);
        }
        page.addView(bcardRow, margins(-1, 0, -1, 22));

        // 6. Sobre e Licenças
        page.addView(sectionHeading("6 · SOBRE E LICENÇAS", "", null), margins(-1, 10, -1, 10));
        page.addView(text("Componentes de código aberto, núcleos integrados e avisos legais incluídos neste aplicativo.", 10, MUTED, false), margins(-1, 0, -1, 10));
        page.addView(gamingAction("Licenças de terceiros", false, v -> showThirdPartyLicensesDialog()),
                margins(-1, 0, -1, 28, 44));
        setScreen("settings", scroll);
    }

    private void showThirdPartyLicensesDialog() {
        LinearLayout panel = gamingDialogPanel();
        panel.addView(text(
                "BRUMCLASSICS+ utiliza componentes de código aberto e APIs/catálogos de terceiros sob suas respectivas licenças:\n\n"
                        + "• Aplicativo móvel e BRUM Core: GNU GPL-3.0-or-later\n"
                        + "• Libretro API: MIT\n"
                        + "• rcheevos (RetroAchievements runtime): MIT\n"
                        + "• PPSSPP: GNU GPL-2.0-or-later (inclui fontes e avisos em PPSSPP-THIRD-PARTY.txt)\n"
                        + "• mGBA: Mozilla Public License 2.0 (MPL-2.0)\n"
                        + "• ZXing Core 3.5.3: Apache License 2.0\n"
                        + "• PokéAPI / Pokédex Universal: BSD-3-Clause; Pokémon e marcas pertencem à Nintendo / The Pokémon Company\n"
                        + "• Demais núcleos integrados: SkyEmu (MIT), Geolith (BSD-3-Clause), Play! (BSD-2-Clause), Gearsystem / BlastEm (GPL-3.0-or-later), bsnes-mercury (GPL-3.0), Nestopia / Beetle PCE Fast / Beetle WonderSwan / Mupen64Plus-Next / Beetle PSX / Beetle Saturn / Stella 2014 / Flycast / MAME 2016 / Dolphin (GPL-2.0-or-later).",
                11, TEXT, false), margins(-1, 0, -1, 14));

        LinkedHashMap<String, String> bundledDocs = new LinkedHashMap<>();
        bundledDocs.put("THIRD-PARTY-NOTICES.txt", "Avisos completos de terceiros");
        bundledDocs.put("GPL-3.0.txt", "Licença GPL-3.0 (BRUM Core / App)");
        bundledDocs.put("rcheevos-LICENSE.txt", "rcheevos (MIT)");
        bundledDocs.put("PokeAPI-LICENSE.txt", "PokéAPI (BSD-3-Clause)");
        bundledDocs.put("POKEDEX-NOTICES.txt", "Pokédex · Avisos e Sprites");

        Map<String, String> knownCoreTitles = new HashMap<>();
        knownCoreTitles.put("PPSSPP-THIRD-PARTY.txt", "PPSSPP · Terceiros e Fontes (GPLv2+)");
        knownCoreTitles.put("PPSSPP-LICENSE.txt", "PPSSPP · Licença principal");
        knownCoreTitles.put("mGBA-LICENSE.txt", "mGBA (MPL-2.0)");
        knownCoreTitles.put("SkyEmu-LICENSE.txt", "SkyEmu (MIT)");
        knownCoreTitles.put("Geolith-LICENSE.txt", "Geolith (BSD-3-Clause)");
        knownCoreTitles.put("Play-LICENSE.txt", "Play! (BSD-2-Clause)");

        String[] coreLicenseFiles = null;
        try {
            coreLicenseFiles = getAssets().list("core-licenses");
        } catch (Exception ignored) {}

        if (coreLicenseFiles != null && coreLicenseFiles.length > 0) {
            java.util.Arrays.sort(coreLicenseFiles, String.CASE_INSENSITIVE_ORDER);
            for (String fileName : coreLicenseFiles) {
                if (fileName == null || fileName.trim().isEmpty()) continue;
                String clean = fileName.trim();
                String label = knownCoreTitles.get(clean);
                if (label == null) {
                    String stem = clean.replace("-LICENSE.txt", "").replace(".txt", "").replace('-', ' ');
                    label = stem + " (" + clean + ")";
                }
                bundledDocs.put("core-licenses/" + clean, label);
            }
        } else {
            bundledDocs.put("core-licenses/PPSSPP-THIRD-PARTY.txt", "PPSSPP · Terceiros e Fontes (GPLv2+)");
            bundledDocs.put("core-licenses/PPSSPP-LICENSE.txt", "PPSSPP · Licença principal");
            bundledDocs.put("core-licenses/mGBA-LICENSE.txt", "mGBA (MPL-2.0)");
        }

        for (Map.Entry<String, String> doc : bundledDocs.entrySet()) {
            final String assetPath = doc.getKey();
            final String title = doc.getValue();
            Button btn = gamingAction(title, false, v -> showBundledLicenseText(title, assetPath));
            btn.setTextSize(11);
            panel.addView(btn, margins(-1, 0, -1, 8, 42));
        }

        ScrollView scroll = scroll();
        scroll.addView(panel);
        showDarkDialog(new AlertDialog.Builder(this)
                .setTitle("Licenças de terceiros")
                .setView(scroll)
                .setPositiveButton("Fechar", null)
                .create());
    }

    private void showBundledLicenseText(String title, String assetPath) {
        String content = readAssetTextSafe(assetPath);
        if (content.isEmpty()) {
            content = "Documento " + assetPath + " não empacotado nesta compilação local.\n\nConsulte THIRD-PARTY-NOTICES.md e LICENSES/ no repositório oficial.";
        }
        ScrollView scroll = scroll();
        TextView body = text(content, 11, TEXT, false);
        body.setTextIsSelectable(true);
        body.setPadding(dp(16), dp(12), dp(16), dp(12));
        scroll.addView(body);
        showDarkDialog(new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton("Voltar", null)
                .create());
    }

    private String readAssetTextSafe(String assetPath) {
        try (InputStream in = getAssets().open(assetPath)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) >= 0) {
                total += n;
                if (total > 512 * 1024) break;
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "";
        }
    }

    private void handleBackNavigation() {
        if ("loading".equals(currentScreen)) return;
        if ("details".equals(currentScreen)) {
            navigate(detailsReturnScreen);
        } else if ("settings".equals(currentScreen)) {
            navigate(settingsReturnScreen);
        } else if ("stats".equals(currentScreen)) {
            navigate(statsReturnScreen);
        } else if ("moments".equals(currentScreen)) {
            navigate(momentsReturnScreen);
        } else if ("bcard".equals(currentScreen)) {
            navigate(bCardReturnScreen);
        } else if ("bcard-list".equals(currentScreen)) {
            navigate(bCardLibraryReturnScreen);
        } else if ("classic-details".equals(currentScreen)) {
            navigate(classicDetailsReturnScreen);
        } else if ("classics".equals(currentScreen)) {
            navigate(classicsReturnScreen);
        } else if ("gaming-details".equals(currentScreen)
                || "gaming-classic-details".equals(currentScreen)
                || "gaming-unified-details".equals(currentScreen)
                || "gaming-drive-details".equals(currentScreen)) {
            navigate(gamingDetailsReturnScreen);
        } else if (currentScreen.startsWith("gaming")) {
            showHome();
        } else if ("classic-settings".equals(currentScreen)) {
            navigate(classicSettingsReturnScreen);
        } else if ("mybrumcontrol".equals(currentScreen)) {
            navigate(myBrumReturnScreen);
        } else if ("library".equals(currentScreen) && !query.trim().isEmpty()) {
            query = "";
            showLibrary();
        } else if ("library".equals(currentScreen) && (libraryScope != MobileUiRules.LibraryScope.ALL
                || !"TODAS".equals(platformFilter) || !"TODOS".equals(genreFilter)
                || !"TODOS".equals(statusFilter) || !"TODOS".equals(progressFilter) || favoriteOnly)) {
            libraryScope = MobileUiRules.LibraryScope.ALL;
            platformFilter = "TODAS";
            genreFilter = "TODOS";
            statusFilter = "TODOS";
            progressFilter = "TODOS";
            favoriteOnly = false;
            showLibrary();
        } else if (!"home".equals(currentScreen) && !"loading".equals(currentScreen)) {
            showHome();
        } else {
            long now = SystemClock.elapsedRealtime();
            if (now - lastRootBackAt <= 1800L) {
                finishAndRemoveTask();
                return;
            }
            lastRootBackAt = now;
            Toast.makeText(this, "Pressione novamente para sair", Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void onBackPressed() {
        handleBackNavigation();
    }

    private View brandHeader(String section) {
        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(this);
        mark.setImageResource(com.brumclassics.mobile.R.drawable.ic_launcher);
        bar.addView(mark, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView brand = text("BRUMCLASSICS+", 11, TEXT, true);
        brand.setLetterSpacing(.07f);
        brand.setSingleLine(true);
        brand.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) brand.getLayoutParams()).leftMargin = dp(8);

        bar.addView(connectionDotView(), margins(18, 0, 6, 0, 18));
        float density = getResources().getDisplayMetrics().density;
        bar.addView(topBarIconButton(new TopBarGlyphDrawable(TopBarGlyphDrawable.GLYPH_PROFILE, TEXT, density),
                "Perfil", v -> showProfile()), margins(36, 0, 6, 0, 36));
        bar.addView(gamingIcon(R.drawable.ic_gaming_gamepad, "Controles", v -> showGamingControllers()),
                margins(36, 0, 6, 0, 36));
        bar.addView(topBarIconButton(new TopBarGlyphDrawable(TopBarGlyphDrawable.GLYPH_QR, TEXT, density),
                "Ler QR Code", v -> launchQrScanner(REQUEST_QR_GLOBAL, "global")), margins(36, 0, 6, 0, 36));
        bar.addView(gamingIcon(R.drawable.ic_gaming_settings, "Configurações", v -> openSettingsFrom(currentScreen)),
                new LinearLayout.LayoutParams(dp(36), dp(36)));
        return bar;
    }

    private View backHeader(String label, Runnable onBack) {
        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("‹");
        back.setTextSize(28);
        back.setTextColor(ACCENT);
        back.setBackground(interactiveBackground(Color.TRANSPARENT, 8, Color.TRANSPARENT, 0, Color.argb(48, 157, 255, 59)));
        back.setPadding(0, 0, dp(13), 0);
        back.setOnClickListener(v -> onBack.run());
        bar.addView(back, new LinearLayout.LayoutParams(dp(42), dp(44)));
        TextView text = text(label, 8, MUTED, true);
        text.setLetterSpacing(.16f);
        bar.addView(text);
        return bar;
    }

    private View sectionHeading(String title, String action, View.OnClickListener listener) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = text(title, 8, MUTED, true);
        heading.setLetterSpacing(.17f);
        line.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        if (!action.isEmpty()) {
            Button button = button(action);
            button.setTextSize(7);
            button.setTextColor(ACCENT);
            button.setLetterSpacing(.1f);
            button.setBackground(interactiveBackground(Color.TRANSPARENT, 6, Color.TRANSPARENT, 0, Color.argb(48, 157, 255, 59)));
            button.setOnClickListener(listener);
            line.addView(button);
        }
        return line;
    }

    private View metricCard(String value, String label) {
        LinearLayout card = column();
        card.setPadding(dp(14), dp(15), dp(14), dp(15));
        card.setBackground(background(SURFACE, 4, LINE, 1));
        card.addView(text(value, value.length() > 12 ? 14 : 23, TEXT, true));
        TextView small = text(label, 7, MUTED, true);
        small.setLetterSpacing(.13f);
        card.addView(small, margins(-1, 7, -1, 0));
        return card;
    }

    private View noteCard(String label, String value) {
        LinearLayout card = column();
        card.setPadding(dp(13), dp(12), dp(13), dp(12));
        card.setBackground(background(SURFACE, 3, LINE, 1));
        TextView heading = text(label, 7, ACCENT, true);
        heading.setLetterSpacing(.12f);
        card.addView(heading);
        card.addView(text(value, 10, Color.rgb(202, 205, 211), false), margins(-1, 6, -1, 0));
        return card;
    }

    private LinearLayout profileNavRow(String title, String subtitle, boolean accentBorder, View.OnClickListener onClick) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(15), dp(14), dp(15), dp(14));
        row.setBackground(interactiveBackground(SURFACE, 6, accentBorder ? ACCENT : LINE, 1, Color.argb(48, 157, 255, 59)));
        attachPressScale(row);
        attachFocusHighlight(row);
        LinearLayout copy = column();
        copy.addView(text(title, 12, TEXT, true));
        copy.addView(text(subtitle, 9, MUTED, false), margins(-1, 4, -1, 0));
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(text("ABRIR  ›", 8, ACCENT, true));
        row.setOnClickListener(onClick);
        return row;
    }

    private View offlinePreferenceToggle(String title, String subtitle, String key, boolean checked) {
        LinearLayout item = row(); item.setGravity(Gravity.CENTER_VERTICAL); item.setPadding(0, dp(16), 0, dp(16));
        item.setBackground(background(Color.TRANSPARENT, 0, LINE, 1));
        LinearLayout copy = column(); copy.addView(text(title, 10, TEXT, true)); copy.addView(text(subtitle, 9, MUTED, false), margins(-1, 4, -1, 0));
        item.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        Switch toggle = new Switch(this); toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener((button, value) -> { bridgeClient.setOfflinePreference(key, value); if (value && "offline_covers".equals(key)) bridgeClient.prefetchArtwork(games); });
        item.addView(toggle); return item;
    }

    private View syncSummaryCard() {
        MobileSyncState.Summary state = MobileSyncState.summarize(syncState, bridgeClient.isConfigured(), games.size(), bridgeClient.pendingChanges(), bridgeClient.lastSuccessfulSyncAt());
        LinearLayout card = row(); card.setGravity(Gravity.TOP); card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(background(SURFACE, 5, state.healthy ? LINE : Color.argb(120, 255, 152, 44), 1));
        TextView icon = text(state.healthy ? "✓" : "!", 20, state.healthy ? ACCENT : Color.rgb(255, 152, 44), true);
        icon.setGravity(Gravity.CENTER); card.addView(icon, new LinearLayout.LayoutParams(dp(35), dp(35)));
        LinearLayout copy = column(); copy.setPadding(dp(10), 0, 0, 0); copy.addView(text(state.title, 13, TEXT, true));
        copy.addView(text(state.detail, 9, MUTED, false), margins(-1, 5, -1, 0));
        copy.addView(text(state.action.toUpperCase(Locale.ROOT), 7, state.healthy ? ACCENT : Color.rgb(255, 152, 44), true), margins(-1, 8, -1, 0));
        card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1)); return card;
    }

    private View diagnosticsCard() {
        LinearLayout card = column(); card.setPadding(dp(16), dp(16), dp(16), dp(16)); card.setBackground(background(SURFACE, 4, LINE, 1));
        MobileSyncState.Summary state = MobileSyncState.summarize(syncState, bridgeClient.isConfigured(), games.size(), bridgeClient.pendingChanges(), bridgeClient.lastSuccessfulSyncAt());
        card.addView(text(state.title, 15, TEXT, true)); card.addView(text(state.detail, 9, MUTED, false), margins(-1, 6, -1, 0));
        card.addView(text("PAREAMENTO · " + (bridgeClient.isConfigured() ? "IDENTIDADE SEGURA CONFIRMADA" : "QR CODE NECESSÁRIO"), 7, bridgeClient.isConfigured() ? ACCENT : Color.rgb(255,152,44), true), margins(-1, 14, -1, 0));
        card.addView(text("CACHE · " + games.size() + " JOGOS · " + bridgeClient.pendingChanges() + " ALTERAÇÕES PENDENTES", 7, MUTED, true), margins(-1, 8, -1, 0));
        if (bridgeClient.isConfigured()) card.addView(text("CERTIFICADO TLS · " + bridgeClient.serverFingerprint().substring(0, Math.min(12, bridgeClient.serverFingerprint().length())) + "…", 7, MUTED, true), margins(-1, 8, -1, 0));
        Button test = primaryButton("TESTAR CONEXÃO AGORA"); test.setOnClickListener(v -> bridgeClient.fetchSnapshot()); card.addView(test, margins(-1, 15, -1, 0, 46));
        return card;
    }

    private Game gameById(String id) { for (Game game : games) if (game.id.equals(id)) return game; return null; }

    private LinearLayout recentAchievementsCard() {
        List<Object[]> rows = new ArrayList<>();
        for (Game game : games) for (Game.Achievement achievement : game.achievements) if (achievement.unlocked) rows.add(new Object[]{game, achievement});
        rows.sort((left, right) -> ((Game.Achievement) right[1]).unlockedAt.compareTo(((Game.Achievement) left[1]).unlockedAt));
        if (rows.isEmpty()) return null;
        LinearLayout block = column(); block.addView(sectionHeading("CONQUISTAS RECENTES", "VER TODAS", v -> showAchievements()));
        HorizontalScrollView scroll = new HorizontalScrollView(this); scroll.setHorizontalScrollBarEnabled(false); LinearLayout list = row();
        int limit = Math.min(8, rows.size());
        for (int index = 0; index < limit; index++) {
            Game game = (Game) rows.get(index)[0]; Game.Achievement achievement = (Game.Achievement) rows.get(index)[1];
            LinearLayout item = column(); item.setPadding(dp(13), dp(12), dp(13), dp(12));
            item.setBackground(interactiveBackground(SURFACE, 4, LINE, 1, Color.argb(48, 157, 255, 59)));
            attachPressScale(item);
            attachFocusHighlight(item);
            item.setOnClickListener(v -> showDetails(game));
            item.addView(text("★  " + achievement.title, 10, TEXT, true)); item.addView(text(game.title + " · " + achievement.points + " PTS", 7, MUTED, false), margins(-1, 5, -1, 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(245), -2); lp.setMargins(0, dp(13), dp(10), 0); list.addView(item, lp);
        }
        scroll.addView(list); block.addView(scroll); return block;
    }

    private Button filterChip(String label, View.OnClickListener listener) {
        Button chip = button(label);
        chip.setTextSize(7);
        chip.setLetterSpacing(.08f);
        chip.setTextColor(TEXT);
        chip.setPadding(dp(13), 0, dp(13), 0);
        chip.setBackground(interactiveBackground(RAISED, 20, LINE, 1, Color.argb(48, 157, 255, 59)));
        attachFocusHighlight(chip);
        chip.setOnClickListener(listener);
        chip.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(38)));
        return chip;
    }

    private void chooseFilter(String title, String[] options, String selected, ValueCallback callback) {
        int checked = 0;
        for (int i = 0; i < options.length; i++) if (options[i].equals(selected)) checked = i;
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(title.toUpperCase())
            .setSingleChoiceItems(options, checked, (d, which) -> { callback.accept(options[which]); d.dismiss(); })
            .setNegativeButton("CANCELAR", null)
            .create();
        showDarkDialog(dialog);
    }

    private String[] platforms() {
        Set<String> values = new LinkedHashSet<>(); values.add("TODAS");
        for (Game game : games) values.add(game.platform.toUpperCase());
        return values.toArray(new String[0]);
    }

    private String[] genres() {
        Set<String> values = new LinkedHashSet<>(); values.add("TODOS");
        for (Game game : games) values.add(game.genre.toUpperCase());
        return values.toArray(new String[0]);
    }

    private int totalHours() { int minutes = 0; for (Game game : games) if (game.playtimeAvailable) minutes += game.minutesPlayed; return minutes / 60; }
    private int countStatus(Game.Status status) { int n = 0; for (Game game : games) if (game.status == status) n++; return n; }
    private int averageProgress() { int n = 0, available = 0; for (Game game : games) if (game.achievementsAvailable) { n += game.progress; available++; } return available == 0 ? 0 : Math.round(n / (float) available); }
    private Set<String> uniquePlatforms() { Set<String> set = new LinkedHashSet<>(); for (Game game : games) set.add(game.platform); return set; }
    private int countPlatform(String platform) { int n = 0; for (Game game : games) if (game.platform.equals(platform)) n++; return n; }
    private String formatMegabytes(long bytes) { return String.format(Locale.ROOT, "%.1f MB", bytes / (1024d * 1024d)); }

    private void bindCover(CoverView cover, Game game) {
        if (cover == null || game == null) return;
        final String expectedId = game.id;
        cover.setTag(expectedId);
        cover.setGame(game);
        if (bridgeClient != null && game.artworkPath != null && !game.artworkPath.isEmpty()) {
            cover.setArtworkRequest(() -> bridgeClient.loadArtwork(game, bmp -> {
                if (!isFinishing() && !isDestroyed() && expectedId.equals(cover.getTag())) {
                    cover.setArtworkBitmap(bmp);
                }
            }));
        } else {
            cover.setArtworkRequest(null);
        }
    }

    private CoverView cover(Game game, int width, int height) {
        CoverView cover = new CoverView(this);
        bindCover(cover, game);
        cover.setLayoutParams(new LinearLayout.LayoutParams(width < 0 ? width : dp(width), dp(height)));
        return cover;
    }

    private List<Game> startupArtworkGames() {
        List<Game> priority = new ArrayList<>();
        if (!games.isEmpty()) priority.add(games.get(0));
        for (Game game : games) {
            if (priority.size() >= 4) break;
            if (game.recent && !priority.contains(game)) priority.add(game);
        }
        return priority;
    }

    private ProgressBar progress(int value) {
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(value);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(43, 47, 54)));
        bar.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(3)));
        return bar;
    }

    private TextView eyebrow(String value) {
        TextView view = text(value, 7, ACCENT, true);
        view.setLetterSpacing(.15f);
        return view;
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans", bold ? Typeface.BOLD : Typeface.NORMAL));
        view.setLineSpacing(dp(2), 1f);
        return view;
    }

    private Button button(String value) {
        Button view = new Button(this);
        view.setText(value);
        view.setAllCaps(false);
        view.setTypeface(Typeface.create("sans", Typeface.BOLD));
        view.setStateListAnimator(null);
        view.setMinHeight(0); view.setMinWidth(0);
        attachPressScale(view);
        return view;
    }

    private Button primaryButton(String value) {
        Button view = button(value);
        view.setTextSize(8);
        view.setLetterSpacing(.12f);
        view.setTextColor(Color.rgb(8, 11, 8));
        view.setBackground(interactiveBackground(ACCENT, 3, Color.TRANSPARENT, 0, Color.argb(65, 9, 10, 12)));
        return view;
    }

    private Drawable interactiveBackground(int fill, int radiusDp, int stroke, int strokeDp, int rippleColor) {
        return UiMotion.interactiveBackground(this, fill, radiusDp, stroke, strokeDp, rippleColor);
    }

    private void attachPressScale(View view) {
        UiMotion.attachPressScale(view, this::animationsEnabled);
    }

    private void attachFocusHighlight(View view) {
        UiMotion.attachFocusHighlight(view, this, this::animationsEnabled);
    }

    private AlertDialog showDarkDialog(AlertDialog dialog) {
        return UiMotion.showStyled(dialog, this);
    }

    private LinearLayout page() {
        LinearLayout page = column();
        int widthDp = getResources().getConfiguration().screenWidthDp;
        int side = widthDp >= 700 ? 48 : 20;
        page.setPadding(dp(side), dp(18), dp(side), 0);
        configurationLayout.page(page);
        return page;
    }

    private LinearLayout row() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.HORIZONTAL); return v; }
    private LinearLayout column() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private ScrollView scroll() { ScrollView s = new ScrollView(this); s.setFillViewport(true); s.setVerticalScrollBarEnabled(false); s.setBackgroundColor(BG); return s; }
    private Space space(int height) { Space s = new Space(this); s.setLayoutParams(new LinearLayout.LayoutParams(1, dp(height))); return s; }

    private GradientDrawable background(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) drawable.setStroke(dp(strokeDp), strokeColor);
        return drawable;
    }

    private LinearLayout.LayoutParams margins(int width, int top, int right, int bottom) { return margins(width, top, right, bottom, -2); }
    private LinearLayout.LayoutParams margins(int width, int top, int right, int bottom, int height) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width < 0 ? width : dp(width), height < 0 ? height : dp(height));
        lp.setMargins(0, dp(top), right < 0 ? 0 : dp(right), dp(bottom));
        return lp;
    }
    private LinearLayout.LayoutParams weightedMargins(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return lp;
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private interface ValueCallback { void accept(String value); }

    private void handlePairingIntent(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        if (data == null) return;
        if ("murb".equalsIgnoreCase(data.getScheme())) {
            String rawUri = data.toString();
            intent.setData(null);
            MurbRemoteProtocol.PairingPayload payload = MurbRemoteProtocol.validateMurbUri(rawUri);
            if (payload != null) {
                gamingSection = "mybrumcontrol";
                connectMyBrumControl(payload);
            } else {
                gamingSection = "mybrumcontrol";
                myBrumControlError = "Link murb:// inválido ou fora da rede local.";
                openGamingMode();
            }
            return;
        }
        if (!"brumclassics".equals(data.getScheme()) || !"pair".equals(data.getHost())) return;
        String host = data.getQueryParameter("host");
        String code = data.getQueryParameter("code");
        String pin = data.getQueryParameter("pin");
        int port = 46991;
        try { port = Integer.parseInt(data.getQueryParameter("port")); } catch (Exception ignored) {}
        intent.setData(null);
        showPairDialog(host == null ? "" : host, data.getQueryParameters("alt"), port, code == null ? "" : code, pin == null ? "" : pin, false);
    }

    private void showPairDialog(String hostValue, int portValue, String codeValue, String pinValue) {
        showPairDialog(hostValue, java.util.Collections.emptyList(), portValue, codeValue, pinValue, false);
    }

    private void showPairDialog(String hostValue, List<String> alternateHosts, int portValue, String codeValue, String pinValue) {
        showPairDialog(hostValue, alternateHosts, portValue, codeValue, pinValue, false);
    }

    private void showPairDialog(String hostValue, List<String> alternateHosts, int portValue, String codeValue, String pinValue, boolean autoConnect) {
        LinearLayout form = column();
        form.setPadding(dp(22), dp(8), dp(22), 0);
        TextView note = text("O computador e o celular precisam estar na mesma rede Wi-Fi.", 10, MUTED, false);
        form.addView(note, margins(-1, 0, -1, 10));
        Button qrBtn = gamingAction("LER QR CODE", false, v -> {});
        form.addView(qrBtn, margins(-1, 0, -1, 12, 44));
        EditText host = pairingField("Endereço do computador", hostValue);
        EditText port = pairingField("Porta", String.valueOf(portValue));
        port.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        EditText code = pairingField("Código de 6 números", codeValue);
        code.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        EditText pin = pairingField("Impressão TLS do launcher", pinValue);
        form.addView(host, margins(-1, 0, -1, 9, 48));
        form.addView(port, margins(-1, 0, -1, 9, 48));
        form.addView(code, margins(-1, 0, -1, 9, 48));
        form.addView(pin, margins(-1, 0, -1, 0, 48));
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("CONECTAR AO LAUNCHER")
            .setView(form)
            .setNegativeButton("CANCELAR", null)
            .setPositiveButton("CONECTAR", null)
            .create();
        qrBtn.setOnClickListener(v -> {
            dialog.dismiss();
            launchQrScanner(REQUEST_QR_PAIR, "pair");
        });
        Runnable submitPair = () -> {
            int selectedPort;
            try { selectedPort = Integer.parseInt(port.getText().toString().trim()); }
            catch (Exception error) { port.setError("Porta inválida"); return; }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText("TESTANDO…");
            note.setText("1/3 Identidade segura · 2/3 Autorização · 3/3 Teste da biblioteca");
            bridgeClient.pair(
                host.getText().toString().trim(),
                alternateHosts,
                selectedPort,
                code.getText().toString().trim(),
                pin.getText().toString().trim(),
                new BridgeClient.PairCallback() {
                    public void onSuccess() {
                        dialog.dismiss();
                        syncState = "connecting";
                        syncDetail = "Identidade confirmada · testando biblioteca";
                        showProfile();
                    }
                    public void onError(String error) {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText("CONECTAR");
                        note.setText("O teste indicou o que precisa ser corrigido abaixo.");
                        code.setError(error);
                    }
                }
            );
        };
        dialog.setOnShowListener(ignored -> {
            UiMotion.styleDialog(dialog, this);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(MUTED);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ACCENT);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> submitPair.run());
            if (autoConnect
                && !host.getText().toString().trim().isEmpty()
                && !code.getText().toString().trim().isEmpty()
                && !pin.getText().toString().trim().isEmpty()) {
                submitPair.run();
            }
        });
        dialog.show();
    }

    private EditText pairingField(String hint, String value) {
        EditText field = new EditText(this);
        field.setSingleLine(true); field.setHint(hint); field.setText(value);
        field.setTextColor(TEXT); field.setHintTextColor(Color.rgb(78, 84, 94)); field.setTextSize(11);
        field.setPadding(dp(13), 0, dp(13), 0); field.setBackground(background(SURFACE, 3, LINE, 1));
        return field;
    }
}