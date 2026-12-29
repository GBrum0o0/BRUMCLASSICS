package com.brumclassics.mobile.extensions;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Reusable Classic Red Kanto Gen-1 anime hardware chassis drawables and widget builders for Android.
 */
public final class KantoPokedexUiHelper {
    public static final int RED_LIGHT = Color.rgb(229, 53, 58);
    public static final int RED_MID = Color.rgb(207, 24, 32);
    public static final int RED_DARK = Color.rgb(173, 16, 23);
    public static final int RED_BORDER = Color.rgb(127, 10, 16);
    public static final int SHINY_GOLD = Color.rgb(250, 204, 21);

    private KantoPokedexUiHelper() {}

    public static int dp(float density, int value) {
        return Math.round(value * density);
    }

    public static GradientDrawable kantoRedBody(int radiusPx, int borderPx) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{RED_LIGHT, RED_MID, RED_DARK}
        );
        d.setCornerRadius(radiusPx);
        d.setStroke(Math.max(1, borderPx), RED_BORDER);
        return d;
    }

    public static GradientDrawable kantoDarkLcdPanel(int radiusPx, int borderPx) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(11, 20, 22), Color.rgb(16, 29, 32)}
        );
        d.setCornerRadius(radiusPx);
        d.setStroke(Math.max(1, borderPx), Color.rgb(41, 53, 72));
        return d;
    }

    public static GradientDrawable kantoChamferedGrayBezel(int radiusPx, int borderPx) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(226, 232, 240), Color.rgb(203, 213, 225), Color.rgb(148, 163, 184)}
        );
        d.setCornerRadii(new float[]{
                radiusPx, radiusPx,
                radiusPx, radiusPx,
                radiusPx, radiusPx,
                Math.max(4, radiusPx / 3f), Math.max(4, radiusPx / 3f)
        });
        d.setStroke(Math.max(1, borderPx), Color.rgb(71, 85, 105));
        return d;
    }

    public static GradientDrawable kantoSpecimenLcd(boolean discovered, boolean isShiny, int radiusPx, int borderPx) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                discovered
                        ? new int[]{Color.rgb(19, 36, 32), Color.rgb(11, 22, 20)}
                        : new int[]{Color.rgb(191, 216, 190), Color.rgb(125, 158, 128)}
        );
        d.setCornerRadius(radiusPx);
        int strokeColor = (discovered && isShiny) ? SHINY_GOLD : Color.rgb(51, 65, 85);
        d.setStroke(Math.max(1, borderPx), strokeColor);
        return d;
    }

    public static GradientDrawable kantoOliveMiniLcd(int radiusPx, int borderPx) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(107, 161, 88), Color.rgb(77, 123, 61)}
        );
        d.setCornerRadius(radiusPx);
        d.setStroke(Math.max(1, borderPx), Color.rgb(43, 74, 33));
        return d;
    }

    public static GradientDrawable kantoIvoryButtonBg(boolean active, int radiusPx, int borderPx) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                active
                        ? new int[]{Color.rgb(254, 240, 138), SHINY_GOLD}
                        : new int[]{Color.WHITE, Color.rgb(226, 232, 240), Color.rgb(203, 213, 225)}
        );
        d.setCornerRadius(radiusPx);
        d.setStroke(Math.max(1, borderPx), active ? Color.rgb(161, 98, 7) : Color.rgb(100, 116, 139));
        return d;
    }

    public static GradientDrawable pillBg(int topColor, int bottomColor, int borderColor, int radiusPx, int borderPx) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{topColor, bottomColor}
        );
        d.setCornerRadius(radiusPx);
        d.setStroke(Math.max(1, borderPx), borderColor);
        return d;
    }

    public static View kantoOpticalBlueLens(Context ctx, int sizeDp, float density) {
        int outerPx = dp(density, sizeDp);
        FrameLayout ring = new FrameLayout(ctx);
        GradientDrawable outerBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(241, 245, 249), Color.rgb(203, 213, 225), Color.rgb(100, 116, 139)}
        );
        outerBg.setShape(GradientDrawable.OVAL);
        outerBg.setStroke(dp(density, 2), Color.rgb(71, 85, 105));
        ring.setBackground(outerBg);
        ring.setLayoutParams(new LinearLayout.LayoutParams(outerPx, outerPx));

        View glass = new View(ctx);
        int glassPx = Math.round(outerPx * 0.78f);
        GradientDrawable glassBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(224, 247, 255), Color.rgb(14, 165, 233), Color.rgb(3, 105, 161), Color.rgb(8, 47, 73)}
        );
        glassBg.setShape(GradientDrawable.OVAL);
        glass.setBackground(glassBg);
        ring.addView(glass, new FrameLayout.LayoutParams(glassPx, glassPx, Gravity.CENTER));

        View glint = new View(ctx);
        int glintPx = Math.max(4, Math.round(outerPx * 0.22f));
        GradientDrawable glintBg = new GradientDrawable();
        glintBg.setShape(GradientDrawable.OVAL);
        glintBg.setColor(Color.argb(200, 255, 255, 255));
        glint.setBackground(glintBg);
        FrameLayout.LayoutParams glintLp = new FrameLayout.LayoutParams(glintPx, Math.max(3, Math.round(glintPx * 0.65f)), Gravity.TOP | Gravity.START);
        int off = Math.round(outerPx * 0.24f);
        glintLp.setMargins(off, off, 0, 0);
        ring.addView(glint, glintLp);

        return ring;
    }

    public static LinearLayout kantoStatusLeds(Context ctx, int dotDp, float density) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int sizePx = dp(density, dotDp);
        int gapPx = dp(density, 5);
        int[][] palette = new int[][]{
                {Color.rgb(254, 202, 202), Color.rgb(239, 68, 68), Color.rgb(153, 27, 27)},
                {Color.rgb(254, 249, 195), Color.rgb(250, 204, 21), Color.rgb(161, 98, 7)},
                {Color.rgb(220, 252, 231), Color.rgb(34, 197, 94), Color.rgb(22, 101, 52)}
        };
        for (int i = 0; i < palette.length; i++) {
            View dot = new View(ctx);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, palette[i]);
            g.setShape(GradientDrawable.OVAL);
            g.setStroke(dp(density, 1), Color.rgb(40, 10, 12));
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sizePx, sizePx);
            if (i > 0) lp.leftMargin = gapPx;
            row.addView(dot, lp);
        }
        return row;
    }

    public static View kantoHingeSpine(Context ctx, float density) {
        LinearLayout spine = new LinearLayout(ctx);
        spine.setOrientation(LinearLayout.VERTICAL);
        spine.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.rgb(139, 13, 19), Color.rgb(224, 52, 57), Color.rgb(240, 90, 94), Color.rgb(182, 19, 26), Color.rgb(109, 8, 13)}
        );
        bg.setStroke(dp(density, 1), Color.rgb(107, 8, 13));
        spine.setBackground(bg);
        int padV = dp(density, 22);
        spine.setPadding(0, padV, 0, padV);
        for (int i = 0; i < 5; i++) {
            if (i > 0) {
                View spacer = new View(ctx);
                spine.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));
            }
            View knuckle = new View(ctx);
            knuckle.setBackgroundColor(Color.rgb(65, 5, 9));
            spine.addView(knuckle, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(density, 2)));
        }
        return spine;
    }

    public static View kantoLatchTriangle(Context ctx, float density) {
        View triangle = new View(ctx) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();

            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                float w = getWidth();
                float h = getHeight();
                if (w <= 0f || h <= 0f) return;
                path.reset();
                path.moveTo(0f, 0f);
                path.lineTo(w, h * 0.5f);
                path.lineTo(0f, h);
                path.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(SHINY_GOLD);
                canvas.drawPath(path, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, density));
                paint.setColor(Color.rgb(120, 53, 15));
                canvas.drawPath(path, paint);
            }
        };
        int w = dp(density, 15);
        int h = dp(density, 18);
        triangle.setLayoutParams(new LinearLayout.LayoutParams(w, h));
        return triangle;
    }

    public static LinearLayout kantoCounterBox(Context ctx, String label, String value, int valueColor, float density) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(density, 10), dp(density, 7), dp(density, 10), dp(density, 7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(12, 19, 23));
        bg.setCornerRadius(dp(density, 7));
        bg.setStroke(dp(density, 1), Color.rgb(38, 53, 66));
        box.setBackground(bg);

        TextView lbl = new TextView(ctx);
        lbl.setText(label);
        lbl.setTextSize(9);
        lbl.setTextColor(Color.rgb(147, 164, 173));
        lbl.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        box.addView(lbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(ctx);
        val.setText(value);
        val.setTextSize(12);
        val.setTextColor(valueColor);
        val.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        box.addView(val);
        return box;
    }

    public static void updateCounterValue(LinearLayout box, String value) {
        if (box != null && box.getChildCount() >= 2 && box.getChildAt(1) instanceof TextView) {
            ((TextView) box.getChildAt(1)).setText(value);
        }
    }
}
