package com.brumclassics.mobile;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;

import com.brumclassics.mobile.model.Game;
import com.brumclassics.mobile.ui.UiMotion;

import java.util.Locale;

public final class CoverView extends View {
    private static final Typeface BOLD_TYPEFACE = Typeface.create("sans", Typeface.BOLD);
    private static final DecelerateInterpolator DECEL = new DecelerateInterpolator(1.6f);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path slashPath = new Path();
    private final Rect sourceRect = new Rect();
    private final RectF targetRect = new RectF();
    private final RectF borderRect = new RectF();
    private final String[] titleLines = new String[2];

    private Game game;
    private Bitmap artworkBitmap;
    private Runnable artworkRequest;
    private boolean artworkRequested;

    private LinearGradient cachedGradient;
    private int cachedW;
    private int cachedH;
    private int cachedStartColor;
    private int cachedEndColor;
    private String cachedPlatform = "";
    private String cachedTitleKey = "";
    private int titleLineCount;
    private float titleBaseY;
    private float titleLineStep;
    private float titleTextSize;
    private float platformTextSize;
    private float cornerRadius;

    private int artworkAlpha = 255;
    private ValueAnimator artworkFadeAnimator;

    public CoverView(Context context) {
        super(context);
        initOutline();
    }

    public CoverView(Context context, AttributeSet attrs) {
        super(context, attrs);
        initOutline();
    }

    private void initOutline() {
        paint.setFilterBitmap(true);
        paint.setDither(true);
        paint.setTypeface(BOLD_TYPEFACE);
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                int w = view.getWidth();
                int h = view.getHeight();
                if (w <= 0 || h <= 0) return;
                outline.setRoundRect(0, 0, w, h, Math.max(4f, w * .035f));
            }
        });
    }

    public void setGame(Game game) {
        boolean sameGame = this.game != null && game != null
                && this.game.id != null && this.game.id.equals(game.id);
        this.game = game;
        if (!sameGame) {
            cancelArtworkFade();
            artworkBitmap = null;
            artworkAlpha = 0;
            cachedGradient = null;
        }
        setContentDescription(game == null ? "Capa" : "Capa de " + game.title);
        rebuildCachedGeometry();
        invalidate();
    }

    public void setArtworkRequest(Runnable request) {
        artworkRequest = request;
        artworkRequested = false;
        invalidate();
    }

    public void setArtworkBitmap(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            cancelArtworkFade();
            artworkBitmap = null;
            artworkAlpha = 0;
            invalidate();
            return;
        }
        if (artworkBitmap == bitmap) {
            return;
        }
        artworkBitmap = bitmap;
        recomputeSourceRect();
        cancelArtworkFade();
        if (isAttachedToWindow() && getWidth() > 0 && getHeight() > 0 && UiMotion.areAnimationsEnabled(getContext())) {
            artworkAlpha = 0;
            artworkFadeAnimator = ValueAnimator.ofInt(0, 255);
            artworkFadeAnimator.setDuration(180L);
            artworkFadeAnimator.setInterpolator(DECEL);
            artworkFadeAnimator.addUpdateListener(anim -> {
                artworkAlpha = (int) anim.getAnimatedValue();
                invalidate();
            });
            artworkFadeAnimator.start();
        } else {
            artworkAlpha = 255;
            invalidate();
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        invalidateOutline();
        rebuildCachedGeometry();
        recomputeSourceRect();
    }

    @Override protected void onDetachedFromWindow() {
        cancelArtworkFade();
        super.onDetachedFromWindow();
    }

    private void cancelArtworkFade() {
        if (artworkFadeAnimator != null) {
            artworkFadeAnimator.cancel();
            artworkFadeAnimator = null;
        }
    }

    private void rebuildCachedGeometry() {
        int w = getWidth();
        int h = getHeight();
        if (game == null || w <= 0 || h <= 0) return;

        float fw = w;
        float fh = h;
        if (cachedW != w || cachedH != h) {
            cachedW = w;
            cachedH = h;
            cornerRadius = Math.max(4f, fw * .035f);
            targetRect.set(0f, 0f, fw, fh);
            borderRect.set(.5f, .5f, fw - .5f, fh - .5f);

            slashPath.reset();
            slashPath.moveTo(-fw * .15f, fh * .72f);
            slashPath.lineTo(fw * .88f, fh * .18f);
            slashPath.lineTo(fw * 1.15f, fh * .34f);
            slashPath.lineTo(fw * .12f, fh * .88f);
            slashPath.close();

            platformTextSize = Math.max(9f, fw * .052f);
            titleTextSize = Math.max(18f, fw * .135f);
            titleBaseY = fh * .67f;
            titleLineStep = titleTextSize * 1.03f;
            cachedGradient = null;
            cachedTitleKey = "";
        }

        if (cachedGradient == null || cachedStartColor != game.colorStart || cachedEndColor != game.colorEnd) {
            cachedStartColor = game.colorStart;
            cachedEndColor = game.colorEnd;
            cachedGradient = new LinearGradient(0f, 0f, fw, fh, cachedStartColor, cachedEndColor, Shader.TileMode.CLAMP);
        }

        cachedPlatform = game.platform == null ? "" : game.platform.toUpperCase(Locale.ROOT);
        String titleUpper = game.title == null ? "" : game.title.toUpperCase(Locale.ROOT);
        String titleKey = w + ":" + titleUpper;
        if (!titleKey.equals(cachedTitleKey)) {
            cachedTitleKey = titleKey;
            titleLineCount = 0;
            paint.setTypeface(BOLD_TYPEFACE);
            paint.setLetterSpacing(.01f);
            paint.setTextSize(titleTextSize);
            String[] words = titleUpper.split(" ");
            StringBuilder line = new StringBuilder();
            for (String word : words) {
                String candidate = line.length() == 0 ? word : line + " " + word;
                if (paint.measureText(candidate) > fw * .82f && line.length() > 0) {
                    titleLines[titleLineCount++] = line.toString();
                    line.setLength(0);
                    line.append(word);
                    if (titleLineCount == 2) break;
                } else {
                    line.setLength(0);
                    line.append(candidate);
                }
            }
            if (titleLineCount < 2 && line.length() > 0) {
                titleLines[titleLineCount++] = line.toString();
            }
        }
    }

    private void recomputeSourceRect() {
        if (artworkBitmap == null || artworkBitmap.isRecycled()) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        int bw = artworkBitmap.getWidth();
        int bh = artworkBitmap.getHeight();
        if (bw <= 0 || bh <= 0) return;
        float sourceRatio = bw / (float) bh;
        float targetRatio = w / (float) h;
        if (sourceRatio > targetRatio) {
            float sourceWidth = bh * targetRatio;
            float left = (bw - sourceWidth) / 2f;
            sourceRect.set(Math.round(left), 0, Math.round(left + sourceWidth), bh);
        } else {
            float sourceHeight = bw / targetRatio;
            float top = (bh - sourceHeight) / 2f;
            sourceRect.set(0, Math.round(top), bw, Math.round(top + sourceHeight));
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (game == null || w == 0 || h == 0) return;

        if (cachedW != w || cachedH != h || cachedGradient == null) {
            rebuildCachedGeometry();
        }
        if (!artworkRequested && artworkRequest != null) {
            artworkRequested = true;
            post(artworkRequest);
        }

        boolean hasBitmap = artworkBitmap != null && !artworkBitmap.isRecycled();
        if (!hasBitmap || artworkAlpha < 255) {
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha(255);
            paint.setShader(cachedGradient);
            canvas.drawRect(targetRect, paint);
            paint.setShader(null);

            paint.setColor(Color.argb(38, 255, 255, 255));
            canvas.drawCircle(w * .82f, h * .22f, w * .62f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, w * .008f));
            paint.setColor(Color.argb(85, 255, 255, 255));
            canvas.drawCircle(w * .78f, h * .28f, w * .42f, paint);
            canvas.drawCircle(w * .78f, h * .28f, w * .31f, paint);
            paint.setStyle(Paint.Style.FILL);

            paint.setColor(Color.argb(115, 5, 8, 10));
            canvas.drawPath(slashPath, paint);
        }

        if (hasBitmap) {
            if (sourceRect.isEmpty()) recomputeSourceRect();
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha(artworkAlpha);
            canvas.drawBitmap(artworkBitmap, sourceRect, targetRect, paint);
            paint.setAlpha(255);
        }

        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(BOLD_TYPEFACE);
        paint.setTextSize(platformTextSize);
        paint.setLetterSpacing(.12f);
        paint.setColor(Color.argb(205, 255, 255, 255));
        canvas.drawText(cachedPlatform, w * .09f, h * .11f, paint);

        if (!hasBitmap || artworkAlpha < 255) {
            int titleAlpha = hasBitmap ? (255 - artworkAlpha) : 255;
            if (titleAlpha > 0) {
                paint.setLetterSpacing(.01f);
                paint.setTextSize(titleTextSize);
                paint.setColor(Color.argb(titleAlpha, 255, 255, 255));
                float y = titleBaseY;
                for (int i = 0; i < titleLineCount; i++) {
                    canvas.drawText(titleLines[i], w * .09f, y, paint);
                    y += titleLineStep;
                }
            }
        }

        paint.setColor(Color.argb(225, 157, 255, 59));
        canvas.drawRect(w * .09f, h * .92f, w * .31f, h * .928f, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, w * .007f));
        paint.setColor(Color.argb(40, 255, 255, 255));
        canvas.drawRoundRect(borderRect, cornerRadius, cornerRadius, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
