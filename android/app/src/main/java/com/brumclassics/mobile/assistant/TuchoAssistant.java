package com.brumclassics.mobile.assistant;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.brumclassics.mobile.R;
import java.util.function.BooleanSupplier;

public final class TuchoAssistant {
    private static final int FRAME_WIDTH = 26;
    private static final int FRAME_HEIGHT = 28;
    private static final int FRAMES = 6;
    private static final int FRAME_MILLIS = 135;
    private static final int BLINK_AFTER_MILLIS = 5_500;
    private static final String PREF_MODE = "mode";

    private final Activity activity;
    private final BooleanSupplier animationsEnabled;
    private final SharedPreferences preferences;
    private final TuchoState state;
    private MascotView attached;
    private boolean foreground;

    public TuchoAssistant(Activity activity, BooleanSupplier animationsEnabled) {
        this.activity = activity;
        this.animationsEnabled = animationsEnabled;
        preferences = activity.getSharedPreferences("brum_tucho", Activity.MODE_PRIVATE);
        state = new TuchoState(TuchoState.Mode.fromStored(preferences.getString(PREF_MODE, "")));
    }

    public View launcherEntry(Runnable open) {
        if (!state.mode().visible) return null;
        LinearLayout entry = new LinearLayout(activity);
        entry.setGravity(Gravity.CENTER_VERTICAL);
        entry.setPadding(dp(8), 0, dp(12), 0);
        entry.setMinimumHeight(dp(48));
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(0xff121417);
        surface.setStroke(dp(1), 0xff363a40);
        surface.setCornerRadius(dp(8));
        entry.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), surface, null));
        entry.setContentDescription("Abrir assistente Tucho");
        entry.setFocusable(true);
        entry.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        entry.setOnClickListener(view -> {
            react(TuchoState.Event.TOUCHED);
            open.run();
        });

        MascotView mascot = new MascotView();
        mascot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        entry.addView(mascot, new LinearLayout.LayoutParams(dp(40), dp(42)));
        TextView caption = new TextView(activity);
        caption.setText("Tucho");
        caption.setTextSize(13);
        caption.setTextColor(0xfff5f5f5);
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        entry.addView(caption, new LinearLayout.LayoutParams(-2, -2));
        return entry;
    }

    public void setForeground(boolean value) {
        foreground = value;
        if (!foreground) state.clearReaction();
        if (attached != null) attached.refresh();
    }

    public void react(TuchoState.Event event) {
        if (foreground && state.react(event, SystemClock.uptimeMillis()) && attached != null) attached.refresh();
    }

    public String modeLabel() { return state.mode().label; }

    public void showPreferences(Runnable changed, Runnable open) {
        TuchoState.Mode[] modes = TuchoState.Mode.values();
        String[] labels = new String[modes.length];
        for (int index = 0; index < modes.length; index++) labels[index] = modes[index].label;
        AlertDialog.Builder config = new AlertDialog.Builder(activity)
            .setTitle("Assistente Tucho")
            .setSingleChoiceItems(labels, state.mode().ordinal(), (dialog, choice) -> {
                state.setMode(modes[choice]);
                preferences.edit().putString(PREF_MODE, state.mode().name()).apply();
                dialog.dismiss();
                changed.run();
            })
            .setNegativeButton("Fechar", null);
        if (state.mode() == TuchoState.Mode.HIDDEN) {
            config.setNeutralButton("Abrir Tucho", (dialog, which) -> open.run());
        }
        config.show();
    }

    public void showActions(String connectionStatus, Runnable search, Runnable gaming,
                            Runnable connection, Runnable settings) {
        if (state.mode() == TuchoState.Mode.DISABLED) return;
        TuchoState.Event latest = state.recentEvent(SystemClock.uptimeMillis());
        String header = latest == null ? connectionStatus : connectionStatus + "\nÚltimo evento · " + latest.message;
        String[] labels = {"Pesquisar jogos", "Abrir Gaming Mode", "Ver conexão e biblioteca offline", "Preferências do Tucho"};
        Runnable[] actions = {search, gaming, connection, settings};
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), 0, dp(24), 0);
        TextView summary = new TextView(activity);
        summary.setText(header);
        summary.setPadding(0, dp(6), 0, dp(12));
        content.addView(summary);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle("Tucho")
            .setView(scroll)
            .setNegativeButton("Fechar", null)
            .create();
        for (int index = 0; index < labels.length; index++) {
            Button button = new Button(activity);
            button.setText(labels[index]);
            button.setAllCaps(false);
            Runnable action = actions[index];
            button.setOnClickListener(view -> {
                dialog.dismiss();
                action.run();
            });
            content.addView(button, new LinearLayout.LayoutParams(-1, -2));
        }
        dialog.show();
    }

    private int dp(int value) { return Math.round(activity.getResources().getDisplayMetrics().density * value); }

    private final class MascotView extends View {
        private final Paint paint = new Paint();
        private final Rect source = new Rect();
        private final Rect destination = new Rect();
        private final Runnable redraw = this::invalidate;
        private Bitmap atlas;
        private long attachedAt;

        MascotView() {
            super(activity);
            paint.setFilterBitmap(false);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = this;
            attachedAt = SystemClock.uptimeMillis();
            refresh();
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(redraw);
            if (attached == this) attached = null;
            atlas = null;
            super.onDetachedFromWindow();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            refresh();
        }

        void refresh() {
            removeCallbacks(redraw);
            if (!foreground) atlas = null;
            if (foreground && isAttachedToWindow() && getWindowVisibility() == VISIBLE) invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!foreground || !isShown() || getWindowVisibility() != VISIBLE) return;

            if (atlas == null) atlas = BitmapFactory.decodeResource(getResources(), R.drawable.brum_mascot);
            if (atlas == null) return;

            long now = SystemClock.uptimeMillis();
            TuchoState.Pose pose = state.pose(now);
            int frame = 2;
            long next = 0;
            if (pose != TuchoState.Pose.IDLE) {
                long elapsed = state.elapsed(now);
                if (animationsEnabled.getAsBoolean()) {
                    frame = Math.min(FRAMES - 1, (int) (elapsed / FRAME_MILLIS));
                    next = frame < FRAMES - 1 ? FRAME_MILLIS : TuchoState.REACTION_MILLIS - elapsed;
                } else {
                    next = TuchoState.REACTION_MILLIS - elapsed;
                }
            } else if (state.mode() == TuchoState.Mode.ANIMATED && animationsEnabled.getAsBoolean()) {
                long blinkAge = now - attachedAt - BLINK_AFTER_MILLIS;
                if (blinkAge < 0) {
                    next = -blinkAge;
                } else if (blinkAge < (long) FRAMES * FRAME_MILLIS) {
                    pose = TuchoState.Pose.BLINK;
                    frame = (int) (blinkAge / FRAME_MILLIS);
                    next = FRAME_MILLIS;
                }
            }

            int width = FRAME_WIDTH;
            int height = FRAME_HEIGHT;
            int scale = Math.min(getWidth() / FRAME_WIDTH, getHeight() / FRAME_HEIGHT);
            if (scale > 0) {
                width *= scale;
                height *= scale;
            } else {
                float downscale = Math.min((float) getWidth() / FRAME_WIDTH, (float) getHeight() / FRAME_HEIGHT);
                width = Math.round(width * downscale);
                height = Math.round(height * downscale);
            }
            int x = (getWidth() - width) / 2;
            int y = (getHeight() - height) / 2;
            source.set(frame * FRAME_WIDTH, pose.row * FRAME_HEIGHT,
                    (frame + 1) * FRAME_WIDTH, (pose.row + 1) * FRAME_HEIGHT);
            destination.set(x, y, x + width, y + height);
            canvas.drawBitmap(atlas, source, destination, paint);
            removeCallbacks(redraw);
            if (next > 0) postDelayed(redraw, next);
        }
    }
}
