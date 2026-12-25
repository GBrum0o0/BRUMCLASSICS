package com.brumclassics.mobile.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brumclassics.mobile.sync.BridgeClient;

import org.json.JSONObject;

public final class CompanionTrackpadDialog {
    private static final int BG = Color.rgb(15, 17, 21);
    private static final int SURFACE = Color.rgb(24, 27, 34);
    private static final int LINE = Color.rgb(48, 53, 64);
    private static final int ACCENT = Color.rgb(157, 255, 59);
    private static final int TEXT = Color.rgb(244, 246, 248);
    private static final int MUTED = Color.rgb(138, 145, 158);
    private static final int WARN = Color.rgb(255, 184, 77);

    private final Activity host;
    private final BridgeClient bridge;
    private AlertDialog dialog;
    private TextView statusView;
    private EditText ephemeralInput;
    private Button dragButton;
    private boolean dragHeld = false;
    private boolean closed = false;

    private float lastX = 0f;
    private float lastY = 0f;
    private float startX = 0f;
    private float startY = 0f;
    private float pendingDx = 0f;
    private float pendingDy = 0f;
    private int maxPointers = 0;
    private long lastMoveSentMs = 0L;
    private boolean trackingTouch = false;

    public CompanionTrackpadDialog(Activity host, BridgeClient bridge) {
        this.host = host;
        this.bridge = bridge;
    }

    public void show() {
        if (closed || dialog != null) return;

        ScrollView scroll = new ScrollView(host);
        scroll.setBackgroundColor(BG);

        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView notice = new TextView(host);
        notice.setText(CompanionTrackpadProtocol.SECURITY_NOTICE);
        notice.setTextColor(WARN);
        notice.setTextSize(12);
        notice.setPadding(dp(12), dp(10), dp(12), dp(10));
        notice.setBackground(box(SURFACE, 8, WARN));
        root.addView(notice, margins(-1, 0, -1, dp(10)));

        statusView = new TextView(host);
        statusView.setText(bridge.isRemoteInputEnabled()
                ? "Ativo no computador · deslize para mover o cursor"
                : "Desativado no PC · ative em Configurações → Móvel");
        statusView.setTextColor(bridge.isRemoteInputEnabled() ? ACCENT : MUTED);
        statusView.setTextSize(11);
        root.addView(statusView, margins(-1, 0, -1, dp(10)));

        View surface = buildTouchpadSurface();
        root.addView(surface, new LinearLayout.LayoutParams(-1, dp(200)));

        LinearLayout clicks = row();
        Button leftBtn = actionButton("ESQUERDO", true);
        leftBtn.setOnClickListener(v -> sendClick("left", "tap"));
        dragButton = actionButton("ARRASTAR", false);
        dragButton.setOnClickListener(v -> {
            dragHeld = !dragHeld;
            dragButton.setText(dragHeld ? "SOLTAR" : "ARRASTAR");
            sendClick("left", dragHeld ? "down" : "up");
        });
        Button rightBtn = actionButton("DIREITO", false);
        rightBtn.setOnClickListener(v -> sendClick("right", "tap"));
        clicks.addView(leftBtn, weighted(0, dp(6)));
        clicks.addView(dragButton, weighted(dp(4), dp(4)));
        clicks.addView(rightBtn, weighted(dp(6), 0));
        root.addView(clicks, margins(-1, dp(12), -1, 0));

        LinearLayout scrolls = row();
        Button scrollUp = actionButton("ROLAR ↑", false);
        scrollUp.setOnClickListener(v -> sendScroll(0, 120));
        Button scrollDown = actionButton("ROLAR ↓", false);
        scrollDown.setOnClickListener(v -> sendScroll(0, -120));
        scrolls.addView(scrollUp, weighted(0, dp(5)));
        scrolls.addView(scrollDown, weighted(dp(5), 0));
        root.addView(scrolls, margins(-1, dp(8), -1, 0));

        LinearLayout keyRow1 = row();
        keyRow1.addView(keyBtn("ENTER", "enter"), weighted(0, dp(4)));
        keyRow1.addView(keyBtn("ESC", "escape"), weighted(dp(4), dp(4)));
        keyRow1.addView(keyBtn("APAGAR", "backspace"), weighted(dp(4), dp(4)));
        keyRow1.addView(keyBtn("TAB", "tab"), weighted(dp(4), 0));
        root.addView(keyRow1, margins(-1, dp(10), -1, 0));

        LinearLayout keyRow2 = row();
        keyRow2.addView(keyBtn("ESPAÇO", "space"), weighted(0, dp(4)));
        keyRow2.addView(keyBtn("←", "left"), weighted(dp(4), dp(4)));
        keyRow2.addView(keyBtn("↑", "up"), weighted(dp(4), dp(4)));
        keyRow2.addView(keyBtn("↓", "down"), weighted(dp(4), dp(4)));
        keyRow2.addView(keyBtn("→", "right"), weighted(dp(4), 0));
        root.addView(keyRow2, margins(-1, dp(8), -1, 0));

        LinearLayout textBar = row();
        ephemeralInput = new EditText(host);
        ephemeralInput.setHint("Texto efêmero (máx. 256)");
        ephemeralInput.setHintTextColor(MUTED);
        ephemeralInput.setTextColor(TEXT);
        ephemeralInput.setTextSize(13);
        ephemeralInput.setSingleLine(true);
        ephemeralInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        ephemeralInput.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_SEND);
        ephemeralInput.setBackground(box(SURFACE, 6, LINE));
        ephemeralInput.setPadding(dp(10), dp(8), dp(10), dp(8));
        ephemeralInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendEphemeralText();
                return true;
            }
            return false;
        });
        Button sendTextBtn = actionButton("ENVIAR", true);
        sendTextBtn.setOnClickListener(v -> sendEphemeralText());
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0, -2, 1f);
        inputLp.setMargins(0, 0, dp(8), 0);
        textBar.addView(ephemeralInput, inputLp);
        textBar.addView(sendTextBtn, new LinearLayout.LayoutParams(-2, dp(42)));
        root.addView(textBar, margins(-1, dp(12), -1, 0));

        dialog = new AlertDialog.Builder(host)
                .setTitle("Trackpad & Teclado Remoto")
                .setView(scroll)
                .setNegativeButton("FECHAR", (d, w) -> {})
                .create();
        dialog.setOnDismissListener(d -> {
            clearEphemeralAndRelease();
            dialog = null;
        });
        UiMotion.showStyled(dialog, host);
    }

    public void pause() {
        clearEphemeralAndRelease();
    }

    public void close() {
        closed = true;
        clearEphemeralAndRelease();
        if (dialog != null) {
            try { dialog.dismiss(); } catch (Exception ignored) {}
            dialog = null;
        }
    }

    public void onRemoteInputStateChanged(boolean enabled) {
        if (statusView == null) return;
        statusView.setText(enabled
                ? "Ativo no computador · deslize para mover o cursor"
                : "Desativado no PC · ative em Configurações → Móvel");
        statusView.setTextColor(enabled ? ACCENT : MUTED);
    }

    private View buildTouchpadSurface() {
        FrameLayout surface = new FrameLayout(host);
        surface.setBackground(box(Color.rgb(22, 25, 31), 12, bridge.isRemoteInputEnabled() ? Color.argb(120, 157, 255, 59) : LINE));
        TextView hint = new TextView(host);
        hint.setText("DESLIZE PARA MOVER\n1 DEDO: CLIQUE ESQ. · 2 DEDOS: CLIQUE DIR.");
        hint.setTextColor(MUTED);
        hint.setTextSize(10);
        hint.setGravity(Gravity.CENTER);
        surface.addView(hint, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        TouchHaloOverlay haloOverlay = new TouchHaloOverlay(host);
        surface.addView(haloOverlay, new FrameLayout.LayoutParams(-1, -1));

        surface.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                trackingTouch = true;
                maxPointers = 1;
                startX = event.getX();
                startY = event.getY();
                lastX = startX;
                lastY = startY;
                pendingDx = 0f;
                pendingDy = 0f;
                haloOverlay.showAt(startX, startY);
                return true;
            }
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                maxPointers = Math.max(maxPointers, event.getPointerCount());
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE && trackingTouch) {
                float x = event.getX();
                float y = event.getY();
                pendingDx += (x - lastX) * 1.65f;
                pendingDy += (y - lastY) * 1.65f;
                lastX = x;
                lastY = y;
                haloOverlay.moveTo(x, y);
                long now = SystemClock.uptimeMillis();
                if (now - lastMoveSentMs >= 20L) {
                    flushMove(now);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.getParent().requestDisallowInterceptTouchEvent(false);
                if (!trackingTouch) return true;
                trackingTouch = false;
                haloOverlay.release();
                float dist = (float) Math.hypot(event.getX() - startX, event.getY() - startY);
                if (action == MotionEvent.ACTION_UP && dist < dp(8)) {
                    pendingDx = 0f;
                    pendingDy = 0f;
                    sendClick(maxPointers >= 2 ? "right" : "left", "tap");
                } else {
                    flushMove(SystemClock.uptimeMillis());
                }
                return true;
            }
            return false;
        });
        return surface;
    }

    private final class TouchHaloOverlay extends View {
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float touchX;
        private float touchY;
        private float alphaFactor;
        private boolean active;
        private ValueAnimator fadeAnimator;

        TouchHaloOverlay(Activity context) {
            super(context);
            haloPaint.setStyle(Paint.Style.FILL);
            dotPaint.setStyle(Paint.Style.FILL);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(dp(1));
        }

        void showAt(float x, float y) {
            cancelFade();
            touchX = x;
            touchY = y;
            active = true;
            alphaFactor = 1f;
            invalidate();
        }

        void moveTo(float x, float y) {
            touchX = x;
            touchY = y;
            if (active) invalidate();
        }

        void release() {
            if (!active) return;
            cancelFade();
            if (UiMotion.areAnimationsEnabled(host)) {
                fadeAnimator = ValueAnimator.ofFloat(1f, 0f);
                fadeAnimator.setDuration(180L);
                fadeAnimator.setInterpolator(new DecelerateInterpolator());
                fadeAnimator.addUpdateListener(anim -> {
                    alphaFactor = (float) anim.getAnimatedValue();
                    if (alphaFactor <= 0.01f) {
                        active = false;
                        alphaFactor = 0f;
                    }
                    invalidate();
                });
                fadeAnimator.start();
            } else {
                active = false;
                alphaFactor = 0f;
                invalidate();
            }
        }

        @Override protected void onDetachedFromWindow() {
            cancelFade();
            super.onDetachedFromWindow();
        }

        private void cancelFade() {
            if (fadeAnimator != null) {
                fadeAnimator.cancel();
                fadeAnimator = null;
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!active || alphaFactor <= 0f) return;
            int haloAlpha = Math.round(48 * alphaFactor);
            int ringAlpha = Math.round(160 * alphaFactor);
            int dotAlpha = Math.round(230 * alphaFactor);
            haloPaint.setColor(Color.argb(haloAlpha, 157, 255, 59));
            ringPaint.setColor(Color.argb(ringAlpha, 157, 255, 59));
            dotPaint.setColor(Color.argb(dotAlpha, 157, 255, 59));
            float outerRadius = dp(24) * (0.85f + 0.15f * alphaFactor);
            canvas.drawCircle(touchX, touchY, outerRadius, haloPaint);
            canvas.drawCircle(touchX, touchY, outerRadius, ringPaint);
            canvas.drawCircle(touchX, touchY, dp(5), dotPaint);
        }
    }

    private void flushMove(long nowMs) {
        int dx = CompanionTrackpadProtocol.clampMoveDelta(pendingDx);
        int dy = CompanionTrackpadProtocol.clampMoveDelta(pendingDy);
        if (dx == 0 && dy == 0) return;
        pendingDx -= dx;
        pendingDy -= dy;
        lastMoveSentMs = nowMs;
        try {
            JSONObject op = new JSONObject();
            op.put("op", "move");
            op.put("dx", dx);
            op.put("dy", dy);
            dispatchOp(op);
        } catch (Exception ignored) {}
    }

    private void sendClick(String button, String action) {
        try {
            JSONObject op = new JSONObject();
            op.put("op", "click");
            op.put("button", button);
            op.put("action", action);
            dispatchOp(op);
        } catch (Exception ignored) {}
    }

    private void sendScroll(int dx, int dy) {
        try {
            JSONObject op = new JSONObject();
            op.put("op", "scroll");
            op.put("dx", CompanionTrackpadProtocol.clampScrollDelta(dx));
            op.put("dy", CompanionTrackpadProtocol.clampScrollDelta(dy));
            dispatchOp(op);
        } catch (Exception ignored) {}
    }

    private void sendKey(String key) {
        if (!CompanionTrackpadProtocol.isAllowedKey(key)) return;
        try {
            JSONObject op = new JSONObject();
            op.put("op", "key");
            op.put("key", key);
            dispatchOp(op);
        } catch (Exception ignored) {}
    }

    private void sendEphemeralText() {
        if (ephemeralInput == null) return;
        String raw = ephemeralInput.getText() == null ? "" : ephemeralInput.getText().toString();
        ephemeralInput.setText("");
        String truncated = CompanionTrackpadProtocol.truncateToMaxCodepoints(raw);
        if (truncated.isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("op", "text");
            op.put("text", truncated);
            dispatchOp(op);
        } catch (Exception ignored) {}
    }

    private void clearEphemeralAndRelease() {
        if (ephemeralInput != null) {
            ephemeralInput.setText("");
        }
        if (dragHeld) {
            dragHeld = false;
            if (dragButton != null) dragButton.setText("ARRASTAR");
        }
        try {
            JSONObject op = new JSONObject();
            op.put("op", "release_all");
            bridge.sendRemoteInput(op, null);
        } catch (Exception ignored) {}
    }

    private void dispatchOp(JSONObject op) {
        bridge.sendRemoteInput(op, (ok, code) -> {
            if (statusView == null || dialog == null || !dialog.isShowing()) return;
            if (ok) {
                statusView.setText("Ativo no computador · comando enviado");
                statusView.setTextColor(ACCENT);
            } else {
                statusView.setText(CompanionTrackpadProtocol.errorMessageForCode(code));
                statusView.setTextColor(WARN);
            }
        });
    }

    private Button keyBtn(String label, String key) {
        Button b = actionButton(label, false);
        b.setOnClickListener(v -> sendKey(key));
        return b;
    }

    private Button actionButton(String label, boolean primary) {
        Button b = new Button(host);
        b.setText(label);
        b.setTextSize(10);
        b.setAllCaps(true);
        b.setTextColor(primary ? Color.rgb(10, 12, 14) : TEXT);
        b.setStateListAnimator(null);
        int ripple = primary ? Color.argb(65, 9, 10, 12) : Color.argb(48, 157, 255, 59);
        b.setBackground(UiMotion.interactiveBackground(host, primary ? ACCENT : SURFACE, 10, primary ? ACCENT : LINE, 1, ripple));
        UiMotion.attachPressScale(b, () -> UiMotion.areAnimationsEnabled(host));
        b.setPadding(dp(8), dp(6), dp(8), dp(6));
        return b;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(host);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private GradientDrawable box(int fill, int radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private LinearLayout.LayoutParams weighted(int leftPx, int rightPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lp.setMargins(leftPx, 0, rightPx, 0);
        return lp;
    }

    private LinearLayout.LayoutParams margins(int w, int top, int h, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.setMargins(0, top, 0, bottom);
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }
}
