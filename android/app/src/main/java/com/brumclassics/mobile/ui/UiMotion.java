package com.brumclassics.mobile.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.provider.Settings;
import android.util.StateSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.ImageView;

import com.brumclassics.mobile.R;

import java.util.function.BooleanSupplier;

/**
 * Pure Android SDK tactile feedback, D-Pad/gamepad focus highlight, crossfade,
 * dark dialog styling, and subtle Activity transition helpers.
 */
public final class UiMotion {
    public static final int COLOR_BG = Color.rgb(9, 10, 12);
    public static final int COLOR_SURFACE = Color.rgb(17, 19, 23);
    public static final int COLOR_RAISED = Color.rgb(23, 26, 31);
    public static final int COLOR_LINE = Color.argb(28, 255, 255, 255);
    public static final int COLOR_ACCENT = Color.rgb(157, 255, 59);
    public static final int COLOR_TEXT = Color.rgb(245, 246, 248);
    public static final int COLOR_MUTED = Color.rgb(160, 168, 178);

    private static final DecelerateInterpolator DECEL = new DecelerateInterpolator(1.6f);

    private UiMotion() {}

    public static boolean areAnimationsEnabled(Context context) {
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            return false;
        }
        if (context == null) return true;
        try {
            if (Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) {
                return false;
            }
            SharedPreferences prefs = context.getSharedPreferences("brum_mobile_prefs", Context.MODE_PRIVATE);
            return prefs.getBoolean("smooth_animations", true);
        } catch (Exception ignored) {
            return true;
        }
    }

    public static Drawable interactiveBackground(Context context, int fill, int radiusDp, int stroke, int strokeDp, int rippleColor) {
        float density = context.getResources().getDisplayMetrics().density;
        float radiusPx = Math.round(radiusDp * density);
        int normalStrokePx = strokeDp > 0 ? Math.max(1, Math.round(strokeDp * density)) : 0;
        int focusStrokePx = Math.max(2, Math.round(2 * density));

        StateListDrawable states = new StateListDrawable();

        int focusedFill = fill == Color.TRANSPARENT
                ? Color.argb(28, 157, 255, 59)
                : shiftColor(fill, isAccentLike(fill) ? -0.06f : 0.08f);
        int focusedStroke = isAccentLike(fill) ? Color.WHITE : COLOR_ACCENT;
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(focusedFill);
        focused.setCornerRadius(radiusPx);
        focused.setStroke(focusStrokePx, focusedStroke);
        states.addState(new int[]{android.R.attr.state_focused}, focused);

        int pressedFill = fill == Color.TRANSPARENT
                ? Color.argb(34, 255, 255, 255)
                : shiftColor(fill, isAccentLike(fill) ? -0.14f : 0.12f);
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(pressedFill);
        pressed.setCornerRadius(radiusPx);
        if (normalStrokePx > 0) {
            pressed.setStroke(normalStrokePx, stroke == Color.TRANSPARENT ? Color.argb(80, 255, 255, 255) : stroke);
        }
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(fill);
        normal.setCornerRadius(radiusPx);
        if (normalStrokePx > 0) {
            normal.setStroke(normalStrokePx, stroke);
        }
        states.addState(StateSet.WILD_CARD, normal);

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radiusPx);

        return new RippleDrawable(ColorStateList.valueOf(rippleColor), states, mask);
    }

    public static void attachPressScale(View view, BooleanSupplier animationsEnabled) {
        if (view == null) return;
        view.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            boolean anim = animationsEnabled == null || animationsEnabled.getAsBoolean();
            if (action == MotionEvent.ACTION_DOWN) {
                if (anim) {
                    v.animate().cancel();
                    v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80L).setInterpolator(DECEL).start();
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                float restScale = v.isFocused() ? 1.04f : 1.0f;
                if (anim) {
                    v.animate().cancel();
                    v.animate().scaleX(restScale).scaleY(restScale).setDuration(120L).setInterpolator(DECEL).start();
                } else {
                    v.setScaleX(restScale);
                    v.setScaleY(restScale);
                }
            }
            return false;
        });
    }

    public static void attachFocusHighlight(View view, Context context, BooleanSupplier animationsEnabled) {
        if (view == null || context == null) return;
        view.setFocusable(true);
        final float focusedElevation = Math.round(10 * context.getResources().getDisplayMetrics().density);
        view.setOnFocusChangeListener((v, hasFocus) -> {
            boolean anim = animationsEnabled == null || animationsEnabled.getAsBoolean();
            v.setElevation(hasFocus ? focusedElevation : 0f);
            float targetScale = hasFocus ? 1.04f : 1.0f;
            if (anim) {
                v.animate().cancel();
                v.animate().scaleX(targetScale).scaleY(targetScale).setDuration(140L).setInterpolator(DECEL).start();
            } else {
                v.setScaleX(targetScale);
                v.setScaleY(targetScale);
            }
        });
    }

    public static void fadeInImage(ImageView imageView, float targetAlpha, long durationMs, BooleanSupplier animationsEnabled) {
        if (imageView == null) return;
        imageView.animate().cancel();
        if (animationsEnabled != null && animationsEnabled.getAsBoolean()) {
            imageView.setAlpha(0f);
            imageView.animate().alpha(targetAlpha).setDuration(durationMs).setInterpolator(DECEL).start();
        } else {
            imageView.setAlpha(targetAlpha);
        }
    }

    public static void styleDialog(AlertDialog dialog, Context context) {
        if (dialog == null || context == null) return;
        Window window = dialog.getWindow();
        if (window != null) {
            float density = context.getResources().getDisplayMetrics().density;
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(COLOR_RAISED);
            bg.setCornerRadius(Math.round(12 * density));
            bg.setStroke(Math.max(1, Math.round(density)), COLOR_LINE);
            window.setBackgroundDrawable(bg);
        }
        Button pos = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (pos != null) pos.setTextColor(COLOR_ACCENT);
        Button neg = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (neg != null) neg.setTextColor(COLOR_MUTED);
        Button neu = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (neu != null) neu.setTextColor(COLOR_MUTED);
    }

    public static AlertDialog showStyled(AlertDialog dialog, Context context) {
        if (dialog == null) return null;
        dialog.show();
        styleDialog(dialog, context);
        return dialog;
    }

    public static void configureActivityTransitions(Activity activity) {
        if (activity == null) return;
        if (Build.VERSION.SDK_INT >= 34) {
            boolean anim = areAnimationsEnabled(activity);
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN,
                    anim ? R.anim.brum_activity_enter : 0,
                    anim ? R.anim.brum_activity_exit : 0);
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,
                    anim ? R.anim.brum_activity_enter : 0,
                    anim ? R.anim.brum_activity_exit : 0);
        }
    }

    @SuppressWarnings("deprecation")
    public static void applyStartTransition(Activity caller) {
        if (caller == null || Build.VERSION.SDK_INT >= 34) return;
        if (areAnimationsEnabled(caller)) {
            caller.overridePendingTransition(R.anim.brum_activity_enter, R.anim.brum_activity_exit);
        } else {
            caller.overridePendingTransition(0, 0);
        }
    }

    @SuppressWarnings("deprecation")
    public static void applyFinishTransition(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT >= 34) return;
        if (areAnimationsEnabled(activity)) {
            activity.overridePendingTransition(R.anim.brum_activity_enter, R.anim.brum_activity_exit);
        } else {
            activity.overridePendingTransition(0, 0);
        }
    }

    private static boolean isAccentLike(int color) {
        return Color.alpha(color) > 180
                && Color.red(color) > 120 && Color.green(color) > 200 && Color.blue(color) < 100;
    }

    private static int shiftColor(int color, float delta) {
        int a = Color.alpha(color);
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        if (delta >= 0f) {
            r = Math.min(255, Math.round(r + (255 - r) * delta));
            g = Math.min(255, Math.round(g + (255 - g) * delta));
            b = Math.min(255, Math.round(b + (255 - b) * delta));
        } else {
            float factor = 1f + delta;
            r = Math.max(0, Math.round(r * factor));
            g = Math.max(0, Math.round(g * factor));
            b = Math.max(0, Math.round(b * factor));
        }
        return Color.argb(a, r, g, b);
    }
}
