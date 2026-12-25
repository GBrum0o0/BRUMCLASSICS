package com.brumclassics.mobile.ui;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Size;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.Binarizer;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.Result;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fullscreen embedded Camera2 + ZXing QR scanner returning scanned text via EXTRA_RESULT.
 */
public final class QrScannerActivity extends Activity {
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_RESULT = "qr_result";
    public static final String EXTRA_MANUAL_REQUESTED = "manual_requested";
    public static final int RESULT_MANUAL_ENTRY = RESULT_FIRST_USER;

    private static final int REQUEST_CAMERA_PERMISSION = 4101;
    private static final long DECODE_INTERVAL_MS = 120L;
    private static final int BG_COLOR = Color.rgb(9, 10, 12);
    private static final int SURFACE_COLOR = Color.rgb(17, 19, 23);
    private static final int TEXT_COLOR = Color.rgb(245, 246, 248);
    private static final int ACCENT_COLOR = Color.rgb(157, 255, 59);

    public static Intent intent(Context context, String mode) {
        Intent intent = new Intent(context, QrScannerActivity.class);
        intent.putExtra(EXTRA_MODE, mode == null ? "pair" : mode);
        return intent;
    }

    private String mode = "pair";
    private FrameLayout rootLayout;
    private TextureView previewView;
    private ViewfinderOverlayView viewfinderOverlay;
    private TextView torchButton;
    private LinearLayout permissionCard;
    private TextView permissionMessage;
    private Button permissionRetryButton;

    private final Object cameraLock = new Object();
    private HandlerThread cameraThread;
    private Handler cameraHandler;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private CaptureRequest.Builder previewRequestBuilder;
    private ImageReader imageReader;
    private Surface previewSurface;

    private String cameraId;
    private Size previewSize = new Size(1280, 720);
    private Size analysisSize = new Size(960, 720);
    private int sensorOrientation = 90;
    private boolean flashAvailable;
    private boolean continuousAfSupported;
    private volatile boolean torchEnabled;
    private volatile boolean cameraOpening;
    private boolean paused;

    private boolean permissionRequestedOnce;
    private final AtomicBoolean resultDelivered = new AtomicBoolean(false);
    private final QRCodeReader qrReader = new QRCodeReader();
    private final Map<DecodeHintType, Object> decodeHints = new EnumMap<>(DecodeHintType.class);
    private byte[] luminanceBuffer;
    private long lastDecodeElapsedMs;
    private long decodeFrameCounter;

    private final TextureView.SurfaceTextureListener surfaceListener = new TextureView.SurfaceTextureListener() {
        @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
            configureTransform(width, height);
            openCameraIfReady();
        }

        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
            configureTransform(width, height);
        }

        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
            closeCamera();
            return true;
        }

        @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
    };

    private final ImageReader.OnImageAvailableListener imageListener = reader -> {
        Image image = null;
        try {
            image = reader.acquireLatestImage();
            if (image == null || resultDelivered.get() || isFinishing() || isDestroyed()) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (now - lastDecodeElapsedMs < DECODE_INTERVAL_MS) {
                return;
            }
            lastDecodeElapsedMs = now;
            decodeImage(image);
        } catch (Exception ignored) {
        } finally {
            if (image != null) {
                image.close();
            }
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mode = normalizeMode(getIntent() != null ? getIntent().getStringExtra(EXTRA_MODE) : null);

        decodeHints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
        decodeHints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        decodeHints.put(DecodeHintType.ALSO_INVERTED, Boolean.TRUE);
        decodeHints.put(DecodeHintType.CHARACTER_SET, "UTF-8");

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        UiMotion.configureActivityTransitions(this);
        hideSystemUI();

        buildContentView();
    }

    private void buildContentView() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(BG_COLOR);

        previewView = new TextureView(this);
        final float[] tapDown = new float[2];
        previewView.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                tapDown[0] = event.getX();
                tapDown[1] = event.getY();
                return true;
            }
            if (action == MotionEvent.ACTION_UP) {
                float dx = event.getX() - tapDown[0];
                float dy = event.getY() - tapDown[1];
                if (dx * dx + dy * dy <= dp(24) * dp(24)) {
                    triggerTapFocus(event.getX(), event.getY());
                    v.performClick();
                }
                return true;
            }
            return false;
        });
        rootLayout.addView(previewView, new FrameLayout.LayoutParams(-1, -1));

        viewfinderOverlay = new ViewfinderOverlayView(this);
        rootLayout.addView(viewfinderOverlay, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(18), dp(20), dp(18), dp(12));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = new TextView(this);
        titleView.setText(titleForMode(mode));
        titleView.setTextColor(TEXT_COLOR);
        titleView.setTextSize(17);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);

        TextView hintView = new TextView(this);
        hintView.setText(hintForMode(mode));
        hintView.setTextColor(Color.rgb(198, 206, 216));
        hintView.setTextSize(12);
        hintView.setPadding(0, dp(3), 0, 0);

        titleCol.addView(titleView);
        titleCol.addView(hintView);
        topBar.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

        torchButton = new TextView(this);
        torchButton.setText("Lanterna");
        torchButton.setTextSize(12);
        torchButton.setTypeface(Typeface.DEFAULT_BOLD);
        torchButton.setPadding(dp(14), dp(9), dp(14), dp(9));
        torchButton.setVisibility(View.GONE);
        torchButton.setFocusable(true);
        UiMotion.attachPressScale(torchButton, () -> UiMotion.areAnimationsEnabled(this));
        torchButton.setOnClickListener(v -> toggleTorch());
        updateTorchButtonStyle();
        LinearLayout.LayoutParams torchLp = new LinearLayout.LayoutParams(-2, -2);
        torchLp.leftMargin = dp(10);
        topBar.addView(torchButton, torchLp);

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        rootLayout.addView(topBar, topLp);

        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setPadding(dp(20), dp(12), dp(20), dp(24));

        Button manualButton = new Button(this);
        manualButton.setText("Digitar código");
        manualButton.setAllCaps(false);
        manualButton.setTextColor(ACCENT_COLOR);
        manualButton.setTextSize(14);
        manualButton.setTypeface(Typeface.DEFAULT_BOLD);
        manualButton.setStateListAnimator(null);
        manualButton.setBackground(pillDrawable(Color.argb(230, 23, 26, 31), Color.argb(140, 157, 255, 59), dp(12), dp(1)));
        UiMotion.attachPressScale(manualButton, () -> UiMotion.areAnimationsEnabled(this));
        manualButton.setPadding(dp(20), dp(10), dp(20), dp(10));
        manualButton.setOnClickListener(v -> requestManualEntry());
        LinearLayout.LayoutParams manualLp = new LinearLayout.LayoutParams(-2, dp(46));
        manualLp.rightMargin = dp(10);
        bottomBar.addView(manualButton, manualLp);

        Button cancelButton = new Button(this);
        cancelButton.setText("Cancelar");
        cancelButton.setAllCaps(false);
        cancelButton.setTextColor(TEXT_COLOR);
        cancelButton.setTextSize(14);
        cancelButton.setTypeface(Typeface.DEFAULT_BOLD);
        cancelButton.setStateListAnimator(null);
        cancelButton.setBackground(pillDrawable(Color.argb(230, 23, 26, 31), Color.argb(120, 255, 255, 255), dp(12), dp(1)));
        UiMotion.attachPressScale(cancelButton, () -> UiMotion.areAnimationsEnabled(this));
        cancelButton.setPadding(dp(24), dp(10), dp(24), dp(10));
        cancelButton.setOnClickListener(v -> cancelScan());
        bottomBar.addView(cancelButton, new LinearLayout.LayoutParams(-2, dp(46)));

        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        rootLayout.addView(bottomBar, bottomLp);

        permissionCard = new LinearLayout(this);
        permissionCard.setOrientation(LinearLayout.VERTICAL);
        permissionCard.setGravity(Gravity.CENTER_HORIZONTAL);
        permissionCard.setPadding(dp(22), dp(20), dp(22), dp(20));
        permissionCard.setBackground(staticPillDrawable(SURFACE_COLOR, Color.rgb(46, 54, 66), dp(16), dp(1)));
        permissionCard.setVisibility(View.GONE);

        TextView permTitle = new TextView(this);
        permTitle.setText("Permissão da câmera necessária");
        permTitle.setTextColor(TEXT_COLOR);
        permTitle.setTextSize(16);
        permTitle.setTypeface(Typeface.DEFAULT_BOLD);
        permTitle.setGravity(Gravity.CENTER);
        permissionCard.addView(permTitle);

        permissionMessage = new TextView(this);
        permissionMessage.setText("Autorize o uso da câmera para ler o QR Code exibido no PC.");
        permissionMessage.setTextColor(Color.rgb(198, 206, 216));
        permissionMessage.setTextSize(13);
        permissionMessage.setGravity(Gravity.CENTER);
        permissionMessage.setPadding(0, dp(8), 0, dp(16));
        permissionCard.addView(permissionMessage);

        LinearLayout permActions = new LinearLayout(this);
        permActions.setOrientation(LinearLayout.HORIZONTAL);
        permActions.setGravity(Gravity.CENTER);

        Button permCancel = new Button(this);
        permCancel.setText("Cancelar");
        permCancel.setAllCaps(false);
        permCancel.setTextColor(TEXT_COLOR);
        permCancel.setTypeface(Typeface.DEFAULT_BOLD);
        permCancel.setStateListAnimator(null);
        permCancel.setBackground(pillDrawable(Color.rgb(29, 34, 42), Color.rgb(66, 74, 88), dp(10), dp(1)));
        UiMotion.attachPressScale(permCancel, () -> UiMotion.areAnimationsEnabled(this));
        permCancel.setPadding(dp(16), dp(8), dp(16), dp(8));
        permCancel.setOnClickListener(v -> cancelScan());

        permissionRetryButton = new Button(this);
        permissionRetryButton.setText("Permitir câmera");
        permissionRetryButton.setAllCaps(false);
        permissionRetryButton.setTextColor(Color.BLACK);
        permissionRetryButton.setTypeface(Typeface.DEFAULT_BOLD);
        permissionRetryButton.setStateListAnimator(null);
        permissionRetryButton.setBackground(pillDrawable(ACCENT_COLOR, ACCENT_COLOR, dp(10), 0));
        UiMotion.attachPressScale(permissionRetryButton, () -> UiMotion.areAnimationsEnabled(this));
        permissionRetryButton.setPadding(dp(16), dp(8), dp(16), dp(8));
        permissionRetryButton.setOnClickListener(v -> retryPermissionOrOpenSettings());

        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(-2, dp(42));
        retryLp.leftMargin = dp(10);
        permActions.addView(permCancel, new LinearLayout.LayoutParams(-2, dp(42)));
        permActions.addView(permissionRetryButton, retryLp);
        permissionCard.addView(permActions);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                Math.min(dp(340), getResources().getDisplayMetrics().widthPixels - dp(40)),
                -2,
                Gravity.CENTER
        );
        rootLayout.addView(permissionCard, cardLp);

        rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
            int topInset = 0;
            int bottomInset = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                topInset = sys.top;
                bottomInset = sys.bottom;
            } else {
                topInset = insets.getSystemWindowInsetTop();
                bottomInset = insets.getSystemWindowInsetBottom();
            }
            topBar.setPadding(dp(18), dp(16) + topInset, dp(18), dp(12));
            bottomBar.setPadding(dp(20), dp(12), dp(20), dp(20) + bottomInset);
            return insets;
        });

        setContentView(rootLayout);
    }

    @Override protected void onResume() {
        super.onResume();
        synchronized (cameraLock) { paused = false; }
        hideSystemUI();
        startBackgroundThread();

        if (permissionRetryButton != null) {
            permissionRetryButton.setOnClickListener(v -> retryPermissionOrOpenSettings());
        }
        if (!hasCameraPermission()) {
            showPermissionState(false);
            if (!permissionRequestedOnce) {
                permissionRequestedOnce = true;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA_PERMISSION);
            } else {
                showPermissionDeniedMessage();
            }
            return;
        }

        permissionCard.setVisibility(View.GONE);
        viewfinderOverlay.setVisibility(View.VISIBLE);
        viewfinderOverlay.resumeScanBeam();
        if (previewView.isAvailable()) {
            configureTransform(previewView.getWidth(), previewView.getHeight());
            openCameraIfReady();
        } else {
            previewView.setSurfaceTextureListener(surfaceListener);
        }
    }

    @Override protected void onPause() {
        synchronized (cameraLock) { paused = true; }
        if (viewfinderOverlay != null) viewfinderOverlay.pauseAnimations();
        closeCamera();
        stopBackgroundThread();
        super.onPause();
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        hideSystemUI();
        if (permissionCard != null && permissionCard.getLayoutParams() != null) {
            permissionCard.getLayoutParams().width =
                    Math.max(dp(220), Math.min(dp(340), getResources().getDisplayMetrics().widthPixels - dp(40)));
            permissionCard.requestLayout();
        }
        if (previewView != null && previewView.isAvailable()) {
            configureTransform(previewView.getWidth(), previewView.getHeight());
        }
        if (viewfinderOverlay != null) {
            viewfinderOverlay.invalidate();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_CAMERA_PERMISSION) return;
        if (grantResults != null && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            permissionCard.setVisibility(View.GONE);
            viewfinderOverlay.setVisibility(View.VISIBLE);
            viewfinderOverlay.resumeScanBeam();
            if (previewView.isAvailable()) {
                configureTransform(previewView.getWidth(), previewView.getHeight());
                openCameraIfReady();
            } else {
                previewView.setSurfaceTextureListener(surfaceListener);
            }
        } else {
            showPermissionDeniedMessage();
        }
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void showPermissionState(boolean permanentlyDenied) {
        viewfinderOverlay.setVisibility(View.GONE);
        permissionCard.setVisibility(View.VISIBLE);
        torchButton.setVisibility(View.GONE);
        if (permanentlyDenied) {
            permissionMessage.setText("O acesso à câmera foi negado. Habilite a permissão de câmera nas configurações do aplicativo ou toque em Cancelar.");
            permissionRetryButton.setText("Abrir ajustes");
        } else {
            permissionMessage.setText("Autorize o uso da câmera para ler o QR Code exibido no PC.");
            permissionRetryButton.setText("Permitir câmera");
        }
    }

    private void showPermissionDeniedMessage() {
        boolean permanentlyDenied = permissionRequestedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA);
        showPermissionState(permanentlyDenied);
        if (!permanentlyDenied) {
            permissionMessage.setText("Sem permissão de câmera não é possível ler o QR Code. Autorize a câmera ou toque em Cancelar.");
        }
    }

    private void retryPermissionOrOpenSettings() {
        if (hasCameraPermission()) {
            onResume();
            return;
        }
        if (permissionRequestedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            Intent settings = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null));
            startActivity(settings);
        } else {
            permissionRequestedOnce = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA_PERMISSION);
        }
    }

    private void startBackgroundThread() {
        synchronized (cameraLock) {
            if (cameraThread != null) return;
            cameraThread = new HandlerThread("QrScannerCamera");
            cameraThread.start();
            cameraHandler = new Handler(cameraThread.getLooper());
        }
    }

    private void stopBackgroundThread() {
        HandlerThread thread;
        synchronized (cameraLock) {
            thread = cameraThread;
            cameraThread = null;
            cameraHandler = null;
        }
        if (thread != null) {
            thread.quitSafely();
            try {
                thread.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void openCameraIfReady() {
        if (!hasCameraPermission() || !previewView.isAvailable() || resultDelivered.get() || isFinishing() || isDestroyed()) {
            return;
        }
        Handler handler;
        synchronized (cameraLock) {
            if (paused || cameraDevice != null || cameraOpening) return;
            handler = cameraHandler;
            if (handler == null) return;
            cameraOpening = true;
        }

        CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) {
            synchronized (cameraLock) { cameraOpening = false; }
            showCameraError("Câmera indisponível neste dispositivo.");
            return;
        }

        try {
            selectBackCamera(manager);
            if (cameraId == null) {
                synchronized (cameraLock) { cameraOpening = false; }
                showCameraError("Nenhuma câmera traseira disponível neste dispositivo.");
                return;
            }

            runOnUiThread(() -> {
                if (previewView.isAvailable()) {
                    configureTransform(previewView.getWidth(), previewView.getHeight());
                }
                torchButton.setVisibility(flashAvailable ? View.VISIBLE : View.GONE);
                updateTorchButtonStyle();
            });

            manager.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice device) {
                    synchronized (cameraLock) {
                        cameraOpening = false;
                        if (paused || isFinishing() || isDestroyed() || cameraHandler == null) {
                            device.close();
                            return;
                        }
                        cameraDevice = device;
                    }
                    createPreviewSession();
                }

                @Override public void onDisconnected(CameraDevice device) {
                    synchronized (cameraLock) {
                        cameraOpening = false;
                        if (cameraDevice == device) cameraDevice = null;
                    }
                    device.close();
                }

                @Override public void onError(CameraDevice device, int error) {
                    synchronized (cameraLock) {
                        cameraOpening = false;
                        if (cameraDevice == device) cameraDevice = null;
                    }
                    device.close();
                    showCameraError("Não foi possível iniciar a câmera (erro " + error + ").");
                }
            }, handler);
        } catch (CameraAccessException | RuntimeException e) {
            synchronized (cameraLock) { cameraOpening = false; }
            showCameraError("Não foi possível acessar a câmera.");
        }
    }

    private void selectBackCamera(CameraManager manager) throws CameraAccessException {
        String fallbackId = null;
        String chosenId = null;
        CameraCharacteristics chosenChars = null;

        for (String id : manager.getCameraIdList()) {
            CameraCharacteristics chars = manager.getCameraCharacteristics(id);
            Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
            if (fallbackId == null) {
                fallbackId = id;
            }
            if (facing != null && facing == CameraMetadata.LENS_FACING_BACK) {
                chosenId = id;
                chosenChars = chars;
                break;
            }
        }

        if (chosenId == null && fallbackId != null) {
            chosenId = fallbackId;
            chosenChars = manager.getCameraCharacteristics(chosenId);
        }

        cameraId = chosenId;
        if (chosenChars == null) return;

        Integer sensor = chosenChars.get(CameraCharacteristics.SENSOR_ORIENTATION);
        sensorOrientation = sensor == null ? 90 : sensor;
        Boolean flash = chosenChars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
        flashAvailable = Boolean.TRUE.equals(flash);

        continuousAfSupported = false;
        int[] afModes = chosenChars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (afModes != null) {
            for (int af : afModes) {
                if (af == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) {
                    continuousAfSupported = true;
                    break;
                }
            }
        }

        StreamConfigurationMap map = chosenChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map != null) {
            Size[] previewSizes = map.getOutputSizes(SurfaceTexture.class);
            previewSize = chooseOptimalSize(previewSizes, 1280, 720, 1920);
            Size[] yuvSizes = map.getOutputSizes(ImageFormat.YUV_420_888);
            analysisSize = chooseOptimalSize(yuvSizes, 1280, 960, 1920);
        }
    }

    private static Size chooseOptimalSize(Size[] choices, int targetW, int targetH, int maxDim) {
        if (choices == null || choices.length == 0) {
            return new Size(targetW, targetH);
        }
        Size best = null;
        long bestScore = Long.MAX_VALUE;
        for (Size s : choices) {
            int w = s.getWidth();
            int h = s.getHeight();
            if (w <= 0 || h <= 0) continue;
            if (Math.max(w, h) > maxDim || Math.min(w, h) < 360) continue;
            long dw = w - targetW;
            long dh = h - targetH;
            long score = dw * dw + dh * dh;
            if (score < bestScore) {
                bestScore = score;
                best = s;
            }
        }
        if (best != null) return best;

        Size smallest = choices[0];
        for (Size s : choices) {
            if ((long) s.getWidth() * s.getHeight() < (long) smallest.getWidth() * smallest.getHeight()) {
                smallest = s;
            }
        }
        return smallest;
    }

    @SuppressWarnings("deprecation")
    private void createPreviewSession() {
        SurfaceTexture texture = previewView.getSurfaceTexture();
        if (texture == null) return;

        Handler handler;
        CameraDevice device;
        final Surface activePreviewSurface;
        final Surface activeReaderSurface;
        synchronized (cameraLock) {
            device = cameraDevice;
            handler = cameraHandler;
            if (paused || device == null || handler == null) return;

            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            if (previewSurface != null) {
                previewSurface.release();
            }
            previewSurface = new Surface(texture);
            activePreviewSurface = previewSurface;

            if (imageReader != null) {
                imageReader.close();
            }
            imageReader = ImageReader.newInstance(analysisSize.getWidth(), analysisSize.getHeight(), ImageFormat.YUV_420_888, 2);
            imageReader.setOnImageAvailableListener(imageListener, handler);
            activeReaderSurface = imageReader.getSurface();
        }
        if (activePreviewSurface == null || activeReaderSurface == null) return;

        try {
            previewRequestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            previewRequestBuilder.addTarget(activePreviewSurface);
            previewRequestBuilder.addTarget(activeReaderSurface);
            previewRequestBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            previewRequestBuilder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO);
            if (continuousAfSupported) {
                previewRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            }
            applyTorchToBuilder(previewRequestBuilder);

            device.createCaptureSession(
                    Arrays.asList(activePreviewSurface, activeReaderSurface),
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession session) {
                            synchronized (cameraLock) {
                                if (cameraDevice == null || isFinishing() || isDestroyed()) {
                                    session.close();
                                    return;
                                }
                                captureSession = session;
                                updateRepeatingRequestLocked();
                            }
                        }

                        @Override public void onConfigureFailed(CameraCaptureSession session) {
                            showCameraError("Falha ao configurar a visualização da câmera.");
                        }
                    },
                    handler
            );
        } catch (CameraAccessException | IllegalStateException e) {
            showCameraError("Falha ao iniciar captura de QR Code.");
        }
    }

    private void updateRepeatingRequestLocked() {
        if (captureSession == null || previewRequestBuilder == null || cameraHandler == null) return;
        try {
            applyTorchToBuilder(previewRequestBuilder);
            captureSession.setRepeatingRequest(previewRequestBuilder.build(), null, cameraHandler);
        } catch (CameraAccessException | IllegalStateException ignored) {
        }
    }

    private void applyTorchToBuilder(CaptureRequest.Builder builder) {
        if (builder == null || !flashAvailable) return;
        builder.set(CaptureRequest.FLASH_MODE,
                torchEnabled ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
    }

    private void toggleTorch() {
        if (!flashAvailable) return;
        torchEnabled = !torchEnabled;
        updateTorchButtonStyle();
        synchronized (cameraLock) {
            updateRepeatingRequestLocked();
        }
    }

    private void triggerTapFocus() {
        float cx = previewView != null ? previewView.getWidth() * 0.5f : 0f;
        float cy = previewView != null ? previewView.getHeight() * 0.5f : 0f;
        triggerTapFocus(cx, cy);
    }

    private void triggerTapFocus(float tapX, float tapY) {
        synchronized (cameraLock) {
            if (captureSession == null || previewRequestBuilder == null || cameraHandler == null || paused) return;
            try {
                previewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START);
                captureSession.capture(previewRequestBuilder.build(), null, cameraHandler);
                previewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE);
                updateRepeatingRequestLocked();
            } catch (CameraAccessException | IllegalStateException ignored) {}
        }
        if (viewfinderOverlay != null && tapX > 0f && tapY > 0f) {
            viewfinderOverlay.showTapFocusRing(tapX, tapY);
        }
        if (previewView != null) {
            previewView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
    }

    private void updateTorchButtonStyle() {
        if (torchButton == null) return;
        torchButton.setText(torchEnabled ? "Lanterna: ON" : "Lanterna");
        torchButton.setTextColor(torchEnabled ? Color.BLACK : TEXT_COLOR);
        torchButton.setBackground(pillDrawable(
                torchEnabled ? ACCENT_COLOR : Color.argb(215, 22, 26, 33),
                torchEnabled ? ACCENT_COLOR : Color.argb(80, 255, 255, 255),
                dp(10),
                dp(1)
        ));
    }

    private void closeCamera() {
        torchEnabled = false;
        synchronized (cameraLock) {
            cameraOpening = false;
            if (captureSession != null) {
                try { captureSession.close(); } catch (Exception ignored) {}
                captureSession = null;
            }
            if (cameraDevice != null) {
                try { cameraDevice.close(); } catch (Exception ignored) {}
                cameraDevice = null;
            }
            if (imageReader != null) {
                try { imageReader.close(); } catch (Exception ignored) {}
                imageReader = null;
            }
            if (previewSurface != null) {
                try { previewSurface.release(); } catch (Exception ignored) {}
                previewSurface = null;
            }
            previewRequestBuilder = null;
        }
        runOnUiThread(this::updateTorchButtonStyle);
    }

    private void decodeImage(Image image) {
        Image.Plane[] planes = image.getPlanes();
        if (planes == null || planes.length == 0) return;

        Image.Plane yPlane = planes[0];
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0) return;

        int rowStride = yPlane.getRowStride();
        int pixelStride = yPlane.getPixelStride();
        ByteBuffer buffer = yPlane.getBuffer();
        int minRequired = (height - 1) * rowStride + (width - 1) * pixelStride + 1;
        if (buffer.limit() < minRequired) return;

        int needed = width * height;
        if (luminanceBuffer == null || luminanceBuffer.length != needed) {
            luminanceBuffer = new byte[needed];
        }

        if (pixelStride == 1 && rowStride == width) {
            buffer.rewind();
            buffer.get(luminanceBuffer, 0, needed);
        } else if (pixelStride == 1) {
            for (int row = 0; row < height; row++) {
                buffer.position(row * rowStride);
                buffer.get(luminanceBuffer, row * width, width);
            }
        } else {
            for (int row = 0; row < height; row++) {
                int rowOffset = row * rowStride;
                int dstOffset = row * width;
                for (int col = 0; col < width; col++) {
                    luminanceBuffer[dstOffset + col] = buffer.get(rowOffset + col * pixelStride);
                }
            }
        }

        int roiSize = Math.max(120, Math.round(Math.min(width, height) * 0.74f));
        int roiLeft = Math.max(0, (width - roiSize) / 2);
        int roiTop = Math.max(0, (height - roiSize) / 2);
        int roiW = Math.min(roiSize, width - roiLeft);
        int roiH = Math.min(roiSize, height - roiTop);

        PlanarYUVLuminanceSource centerSource = new PlanarYUVLuminanceSource(
                luminanceBuffer, width, height, roiLeft, roiTop, roiW, roiH, false);
        String decoded = tryDecodeSource(centerSource, true);
        if (decoded == null) {
            decoded = tryDecodeSource(centerSource, false);
        }
        if (decoded == null && ((decodeFrameCounter++ & 1L) == 1L)) {
            PlanarYUVLuminanceSource fullSource = new PlanarYUVLuminanceSource(
                    luminanceBuffer, width, height, 0, 0, width, height, false);
            decoded = tryDecodeSource(fullSource, true);
            if (decoded == null) {
                decoded = tryDecodeSource(fullSource, false);
            }
        }
        if (decoded != null) {
            deliverResult(decoded);
        }
    }

    private String tryDecodeSource(PlanarYUVLuminanceSource source, boolean hybrid) {
        Binarizer binarizer = hybrid ? new HybridBinarizer(source) : new GlobalHistogramBinarizer(source);
        BinaryBitmap bitmap = new BinaryBitmap(binarizer);
        try {
            Result result = qrReader.decode(bitmap, decodeHints);
            String text = result == null ? null : result.getText();
            if (text != null && !text.trim().isEmpty()) {
                return text.trim();
            }
        } catch (ReaderException ignored) {
        } finally {
            qrReader.reset();
        }
        return null;
    }

    private void deliverResult(String text) {
        if (!resultDelivered.compareAndSet(false, true)) {
            return;
        }
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (rootLayout != null) {
                int feedback = Build.VERSION.SDK_INT >= 30
                        ? HapticFeedbackConstants.CONFIRM
                        : HapticFeedbackConstants.KEYBOARD_TAP;
                rootLayout.performHapticFeedback(feedback);
            }
            Intent data = new Intent();
            data.putExtra(EXTRA_RESULT, text);
            setResult(RESULT_OK, data);
            boolean anim = UiMotion.areAnimationsEnabled(this);
            if (viewfinderOverlay != null && anim) {
                viewfinderOverlay.playConfirmationPulse(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        finish();
                        UiMotion.applyFinishTransition(this);
                    }
                });
            } else {
                finish();
                UiMotion.applyFinishTransition(this);
            }
        });
    }

    private void cancelScan() {
        setResult(RESULT_CANCELED);
        finish();
        UiMotion.applyFinishTransition(this);
    }

    private void requestManualEntry() {
        Intent data = new Intent();
        data.putExtra(EXTRA_MANUAL_REQUESTED, true);
        setResult(RESULT_MANUAL_ENTRY, data);
        finish();
        UiMotion.applyFinishTransition(this);
    }

    private void showCameraError(String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            viewfinderOverlay.setVisibility(View.GONE);
            permissionCard.setVisibility(View.VISIBLE);
            permissionMessage.setText(message);
            permissionRetryButton.setText("Tentar novamente");
            permissionRetryButton.setOnClickListener(v -> {
                permissionCard.setVisibility(View.GONE);
                viewfinderOverlay.setVisibility(View.VISIBLE);
                openCameraIfReady();
            });
        });
    }

    @SuppressWarnings("deprecation")
    private int getDisplayRotation() {
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.Display display = getDisplay();
            if (display != null) return display.getRotation();
        }
        return getWindowManager().getDefaultDisplay().getRotation();
    }

    private void configureTransform(int viewWidth, int viewHeight) {
        if (previewView == null || previewSize == null || viewWidth <= 0 || viewHeight <= 0) {
            return;
        }
        int rotation = getDisplayRotation();
        Matrix matrix = new Matrix();
        RectF viewRect = new RectF(0f, 0f, viewWidth, viewHeight);
        boolean sensorPortrait = sensorOrientation == 90 || sensorOrientation == 270;
        float texW = sensorPortrait ? previewSize.getHeight() : previewSize.getWidth();
        float texH = sensorPortrait ? previewSize.getWidth() : previewSize.getHeight();
        RectF bufferRect = new RectF(0f, 0f, texW, texH);

        float centerX = viewRect.centerX();
        float centerY = viewRect.centerY();
        bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY());
        matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL);

        if (Surface.ROTATION_90 == rotation || Surface.ROTATION_270 == rotation) {
            RectF landscapeBuffer = new RectF(0f, 0f, previewSize.getHeight(), previewSize.getWidth());
            landscapeBuffer.offset(centerX - landscapeBuffer.centerX(), centerY - landscapeBuffer.centerY());
            matrix.setRectToRect(viewRect, landscapeBuffer, Matrix.ScaleToFit.FILL);
            float scale = Math.max(
                    (float) viewHeight / Math.max(1, previewSize.getHeight()),
                    (float) viewWidth / Math.max(1, previewSize.getWidth())
            );
            matrix.postScale(scale, scale, centerX, centerY);
            matrix.postRotate(90f * (rotation - 2), centerX, centerY);
        } else {
            float scale = Math.max(viewWidth / texW, viewHeight / texH);
            matrix.postScale(scale, scale, centerX, centerY);
            if (Surface.ROTATION_180 == rotation) {
                matrix.postRotate(180f, centerX, centerY);
            }
        }
        previewView.setTransform(matrix);
    }

    @SuppressWarnings("deprecation")
    private void hideSystemUI() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            );
        }
    }

    public static String normalizeMode(String raw) {
        if (raw == null) return "pair";
        String m = raw.trim().toLowerCase(Locale.ROOT);
        if ("murb".equals(m) || "mybrum".equals(m) || "pair".equals(m) || "global".equals(m)) return m;
        return "pair";
    }

    private static String titleForMode(String mode) {
        if ("murb".equals(mode)) return "Conectar Gamepad MURB";
        if ("mybrum".equals(mode)) return "Parear MYbrumCONTROL";
        if ("global".equals(mode)) return "Ler QR Code";
        return "Parear com PC";
    }

    private static String hintForMode(String mode) {
        if ("murb".equals(mode)) return "Aponte para o QR Code murb:// da sessão no PC";
        if ("mybrum".equals(mode)) return "Aponte para o QR Code do MYbrumCONTROL no PC";
        if ("global".equals(mode)) return "Aponte para o QR Code de pareamento do PC ou MYbrumCONTROL";
        return "Aponte para o QR Code exibido no Brum Classics do PC";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private Drawable pillDrawable(int fill, int stroke, int radiusPx, int strokePx) {
        float density = Math.max(1f, getResources().getDisplayMetrics().density);
        int radiusDp = Math.max(1, Math.round(radiusPx / density));
        int strokeDp = strokePx > 0 ? Math.max(1, Math.round(strokePx / density)) : 0;
        int ripple = fill == ACCENT_COLOR ? Color.argb(65, 9, 10, 12) : Color.argb(48, 157, 255, 59);
        return UiMotion.interactiveBackground(this, fill, radiusDp, stroke, strokeDp, ripple);
    }

    private static GradientDrawable staticPillDrawable(int fill, int stroke, int radiusPx, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) d.setStroke(strokePx, stroke);
        return d;
    }

    private static final class ViewfinderOverlayView extends View {
        private final Paint scrimPaint = new Paint();
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint beamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint beamGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint focusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint confirmFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private ValueAnimator beamAnimator;
        private ValueAnimator focusAnimator;
        private ValueAnimator confirmAnimator;
        private float beamFraction = 0.5f;
        private float focusX;
        private float focusY;
        private float focusProgress = -1f;
        private float confirmProgress = 0f;
        private float lastBeamTop = -1f;
        private float lastBeamBottom = -1f;
        private LinearGradient beamGlowShader;

        ViewfinderOverlayView(Context context) {
            super(context);
            scrimPaint.setColor(Color.argb(150, 9, 10, 12));
            scrimPaint.setStyle(Paint.Style.FILL);

            borderPaint.setColor(Color.argb(90, 255, 255, 255));
            borderPaint.setStyle(Paint.Style.STROKE);

            cornerPaint.setColor(ACCENT_COLOR);
            cornerPaint.setStyle(Paint.Style.STROKE);
            cornerPaint.setStrokeCap(Paint.Cap.ROUND);

            beamPaint.setColor(ACCENT_COLOR);
            beamPaint.setStyle(Paint.Style.STROKE);
            beamPaint.setStrokeCap(Paint.Cap.ROUND);

            beamGlowPaint.setStyle(Paint.Style.FILL);

            focusPaint.setStyle(Paint.Style.STROKE);
            confirmFillPaint.setStyle(Paint.Style.FILL);
        }

        void resumeScanBeam() {
            if (getVisibility() != View.VISIBLE) return;
            if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return;
            if (!UiMotion.areAnimationsEnabled(getContext())) return;
            if (beamAnimator == null) {
                beamAnimator = ValueAnimator.ofFloat(0.06f, 0.94f);
                beamAnimator.setDuration(1850L);
                beamAnimator.setRepeatMode(ValueAnimator.REVERSE);
                beamAnimator.setRepeatCount(ValueAnimator.INFINITE);
                beamAnimator.setInterpolator(new LinearInterpolator());
                beamAnimator.addUpdateListener(anim -> {
                    beamFraction = (float) anim.getAnimatedValue();
                    invalidate();
                });
                beamAnimator.start();
            } else if (beamAnimator.isPaused()) {
                beamAnimator.resume();
            } else if (!beamAnimator.isRunning()) {
                beamAnimator.start();
            }
        }

        void pauseAnimations() {
            if (beamAnimator != null && beamAnimator.isRunning()) {
                beamAnimator.pause();
            }
            if (focusAnimator != null) {
                focusAnimator.cancel();
                focusAnimator = null;
                focusProgress = -1f;
            }
            if (confirmAnimator != null) {
                confirmAnimator.cancel();
                confirmAnimator = null;
            }
        }

        @Override protected void onDetachedFromWindow() {
            if (beamAnimator != null) {
                beamAnimator.cancel();
                beamAnimator = null;
            }
            if (focusAnimator != null) {
                focusAnimator.cancel();
                focusAnimator = null;
            }
            if (confirmAnimator != null) {
                confirmAnimator.cancel();
                confirmAnimator = null;
            }
            super.onDetachedFromWindow();
        }

        void showTapFocusRing(float x, float y) {
            focusX = x;
            focusY = y;
            if (focusAnimator != null) {
                focusAnimator.cancel();
                focusAnimator = null;
            }
            if (!UiMotion.areAnimationsEnabled(getContext())) {
                focusProgress = -1f;
                return;
            }
            focusProgress = 0f;
            focusAnimator = ValueAnimator.ofFloat(0f, 1f);
            focusAnimator.setDuration(420L);
            focusAnimator.setInterpolator(new DecelerateInterpolator(1.6f));
            focusAnimator.addUpdateListener(anim -> {
                focusProgress = (float) anim.getAnimatedValue();
                if (focusProgress >= 0.99f) {
                    focusProgress = -1f;
                }
                invalidate();
            });
            focusAnimator.start();
        }

        void playConfirmationPulse(Runnable onEnd) {
            if (beamAnimator != null) {
                beamAnimator.cancel();
                beamAnimator = null;
            }
            if (confirmAnimator != null) {
                confirmAnimator.cancel();
                confirmAnimator = null;
            }
            confirmProgress = 0f;
            confirmAnimator = ValueAnimator.ofFloat(0f, 1f);
            confirmAnimator.setDuration(180L);
            confirmAnimator.setInterpolator(new DecelerateInterpolator());
            confirmAnimator.addUpdateListener(anim -> {
                confirmProgress = (float) anim.getAnimatedValue();
                invalidate();
            });
            confirmAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    if (onEnd != null) onEnd.run();
                }
            });
            confirmAnimator.start();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;

            float d = getResources().getDisplayMetrics().density;
            float maxSquare = Math.min(w * 0.72f, h * 0.58f);
            float size = Math.max(160f * d, Math.min(280f * d, maxSquare));
            float left = (w - size) * 0.5f;
            float top = (h - size) * 0.5f;
            float right = left + size;
            float bottom = top + size;

            canvas.drawRect(0f, 0f, w, top, scrimPaint);
            canvas.drawRect(0f, bottom, w, h, scrimPaint);
            canvas.drawRect(0f, top, left, bottom, scrimPaint);
            canvas.drawRect(right, top, w, bottom, scrimPaint);

            if (confirmProgress > 0f) {
                float pulseAlpha = (1f - Math.abs(confirmProgress * 2f - 1f)) * 90f;
                confirmFillPaint.setColor(Color.argb(Math.max(18, Math.round(pulseAlpha)), 157, 255, 59));
                canvas.drawRect(left, top, right, bottom, confirmFillPaint);
            }

            borderPaint.setStrokeWidth((1.5f + confirmProgress * 1.5f) * d);
            borderPaint.setColor(confirmProgress > 0f ? ACCENT_COLOR : Color.argb(90, 255, 255, 255));
            canvas.drawRect(left, top, right, bottom, borderPaint);

            if (confirmProgress == 0f && UiMotion.areAnimationsEnabled(getContext())) {
                float beamY = top + beamFraction * size;
                float glowHalf = 14f * d;
                float glowTop = Math.max(top, beamY - glowHalf);
                float glowBottom = Math.min(bottom, beamY + glowHalf);
                if (beamGlowShader == null || Math.abs(lastBeamTop - glowTop) > 0.5f || Math.abs(lastBeamBottom - glowBottom) > 0.5f) {
                    lastBeamTop = glowTop;
                    lastBeamBottom = glowBottom;
                    beamGlowShader = new LinearGradient(
                            left, glowTop, left, glowBottom,
                            new int[]{Color.TRANSPARENT, Color.argb(72, 157, 255, 59), Color.TRANSPARENT},
                            null, Shader.TileMode.CLAMP);
                    beamGlowPaint.setShader(beamGlowShader);
                }
                canvas.drawRect(left + 6f * d, glowTop, right - 6f * d, glowBottom, beamGlowPaint);
                beamPaint.setStrokeWidth(2f * d);
                canvas.drawLine(left + 8f * d, beamY, right - 8f * d, beamY, beamPaint);
            }

            float cornerLen = Math.min(28f * d, size * 0.18f);
            cornerPaint.setStrokeWidth((4f + confirmProgress * 2.5f) * d);

            // Top-left
            canvas.drawLine(left, top + cornerLen, left, top, cornerPaint);
            canvas.drawLine(left, top, left + cornerLen, top, cornerPaint);
            // Top-right
            canvas.drawLine(right - cornerLen, top, right, top, cornerPaint);
            canvas.drawLine(right, top, right, top + cornerLen, cornerPaint);
            // Bottom-left
            canvas.drawLine(left, bottom - cornerLen, left, bottom, cornerPaint);
            canvas.drawLine(left, bottom, left + cornerLen, bottom, cornerPaint);
            // Bottom-right
            canvas.drawLine(right - cornerLen, bottom, right, bottom, cornerPaint);
            canvas.drawLine(right, bottom - cornerLen, right, bottom, cornerPaint);

            if (focusProgress >= 0f && focusProgress < 1f) {
                float radius = (34f - 14f * focusProgress) * d;
                int alpha = Math.round(230 * (1f - focusProgress));
                focusPaint.setStrokeWidth(2f * d);
                focusPaint.setColor(Color.argb(alpha, 157, 255, 59));
                canvas.drawCircle(focusX, focusY, radius, focusPaint);
                focusPaint.setStrokeWidth(1.2f * d);
                focusPaint.setColor(Color.argb(Math.round(alpha * 0.6f), 255, 255, 255));
                canvas.drawCircle(focusX, focusY, radius * 0.45f, focusPaint);
            }
        }
    }
}
