package com.brumclassics.mobile.emulation;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brumclassics.mobile.BuildConfig;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * BRUM CLASSICS achievement overlay conforming to the mandatory dark charcoal & neon-green mold.
 * Non-focusable and touch-transparent over gameplay, with strict eventId deduplication.
 */
public final class BrumAchievementOverlay {
    public static final class Payload {
        public final String eventId;
        public final String achievementId;
        public final String eyebrow;
        public final String title;
        public final String description;
        public final int points;
        public final String pillText;
        public final String badgeUrl;
        public final int pokedexNationalDexNumber;
        public final boolean isShinyDiscovery;

        public Payload(String eventId, String achievementId, String title, String description, int points, String badgeUrl) {
            this(eventId, achievementId, "CONQUISTA DESBLOQUEADA", title, description, points, "", badgeUrl, 0, false);
        }

        public Payload(
                String eventId,
                String achievementId,
                String eyebrow,
                String title,
                String description,
                int points,
                String pillText,
                String badgeUrl,
                int pokedexNationalDexNumber,
                boolean isShinyDiscovery
        ) {
            BrumAchievementModel.Payload normalized = new BrumAchievementModel.Payload(eventId, achievementId, title, description, points, badgeUrl);
            this.achievementId = normalized.achievementId;
            this.eventId = normalized.eventId;
            String cleanEyebrow = eyebrow == null ? "" : eyebrow.trim();
            this.eyebrow = cleanEyebrow.isEmpty() ? "CONQUISTA DESBLOQUEADA" : cleanEyebrow;
            this.title = normalized.title;
            this.description = normalized.description;
            this.points = normalized.points;
            this.pillText = pillText == null ? "" : pillText.trim();
            this.badgeUrl = normalized.badgeUrl;
            this.pokedexNationalDexNumber = Math.max(0, pokedexNationalDexNumber);
            this.isShinyDiscovery = isShinyDiscovery;
        }

        public static String sanitizeBadgeUrl(String raw) {
            return BrumAchievementModel.sanitizeBadgeUrl(raw);
        }

        public static Payload fromBridgeEvent(JSONObject payload) {
            if (payload == null) return null;
            JSONObject ach = payload.optJSONObject("achievement");
            if (ach == null) ach = payload;
            String title = ach.optString("title", "").trim();
            if (title.isEmpty()) return null;
            String id = ach.optString("id", ach.optString("achievementId", "")).trim();
            String gameId = payload.optString("gameId", ach.optString("gameId", "")).trim();
            String eventId = ach.optString("eventId", payload.optString("eventId", "")).trim();
            if (eventId.isEmpty() && !id.isEmpty()) {
                eventId = "ra:" + gameId + ":" + id;
            }
            String desc = ach.optString("description", "").trim();
            int pts = Math.max(0, ach.optInt("points", 0));
            String badge = ach.optString("badgeUrl", ach.optString("badge", ""));
            return new Payload(eventId, id, title, desc, pts, badge);
        }

        public static Payload fromPokedexBridgeEvent(JSONObject payload) {
            if (payload == null) return null;
            JSONObject disc = payload.optJSONObject("discovery");
            if (disc == null) disc = payload;
            int dex = disc.optInt("nationalDexNumber", 0);
            if (dex < 1 || dex > 809) return null;
            boolean isShiny = disc.optBoolean("isShiny", "shiny".equalsIgnoreCase(disc.optString("category", "")));
            String formatted = disc.optString("formattedNumber", String.format(Locale.ROOT, "%03d", dex));
            String species = disc.optString("speciesName", "Pokémon #" + formatted);
            String headline = disc.optString("headline", formatted + " — " + species);
            String gameTitle = disc.optString("gameTitle", "BRUMCLASSICS+");
            String subtitle = disc.optString("subtitle", "Registrado na Pokédex Universal");
            String eventId = disc.optString("eventId", payload.optString("eventId", "pokedex-discovery:primary:" + dex + ":" + (isShiny ? "shiny" : "normal")));
            String eyebrow = isShiny ? "✦ NOVO POKÉMON SHINY DESCOBERTO!" : "NOVO POKÉMON DESCOBERTO!";
            String pill = isShiny ? "✦ SHINY" : "#" + formatted;
            return new Payload(
                    eventId,
                    "pokedex:" + dex + ":" + (isShiny ? "shiny" : "normal"),
                    eyebrow,
                    headline,
                    gameTitle + " · " + subtitle,
                    0,
                    pill,
                    "",
                    dex,
                    isShiny
            );
        }

        public static Payload fromPokedexNotification(com.brumclassics.mobile.extensions.PokedexUniversalEngine.DiscoveryNotification note) {
            if (note == null) return null;
            boolean isShiny = note.isShiny;
            String eyebrow = isShiny ? "✦ NOVO POKÉMON SHINY DESCOBERTO!" : "NOVO POKÉMON DESCOBERTO!";
            String pill = isShiny ? "✦ SHINY" : "#" + note.formattedNumber;
            return new Payload(
                    note.eventId,
                    "pokedex:" + note.nationalDexNumber + ":" + note.category,
                    eyebrow,
                    note.headline,
                    note.gameTitle + " · " + note.subtitle,
                    0,
                    pill,
                    "",
                    note.nationalDexNumber,
                    isShiny
            );
        }
    }

    private static final int COLOR_BG_TOP = BrumAchievementModel.COLOR_BG_TOP;
    private static final int COLOR_BG_BOTTOM = BrumAchievementModel.COLOR_BG_BOTTOM;
    private static final int COLOR_NEON_GREEN = BrumAchievementModel.COLOR_ACCENT_GREEN;
    private static final int COLOR_SHINY_GOLD = BrumAchievementModel.COLOR_ACCENT_SHINY;
    private static final int COLOR_TITLE = Color.rgb(243, 245, 244);
    private static final int COLOR_MUTED = Color.rgb(133, 141, 135);
    private static final int COLOR_BORDER_GREEN = Color.argb(89, 157, 255, 59);
    private static final int COLOR_BORDER_SHINY = Color.argb(166, 255, 214, 64);

    private final Context context;
    private final FrameLayout hostContainer;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Queue<Payload> queue = new ArrayDeque<>();
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();

    private FrameLayout cardRoot;
    private GradientDrawable cardBg;
    private FrameLayout badgeBox;
    private GradientDrawable badgeBg;
    private GradientDrawable statusDotBg;
    private GradientDrawable pillBg;
    private ImageView badgeImage;
    private TextView eyebrowView;
    private TextView titleView;
    private TextView descriptionView;
    private TextView pointsView;
    private View durationBar;
    private View shimmerView;
    private String currentEventId = "";
    private boolean showing = false;
    private boolean destroyed = false;

    public BrumAchievementOverlay(Context context, FrameLayout hostContainer) {
        this.context = context; // Activity resources track per-window density.
        this.hostContainer = hostContainer;
        buildCard();
        hostContainer.addOnLayoutChangeListener(hostLayoutListener);
    }

    public static boolean markEventIfNew(String eventId) {
        return BrumAchievementModel.markEventIfNew(eventId);
    }

    public static void clearSeenEventsForTest() {
        BrumAchievementModel.clearSeenEventsForTest();
    }

    public void enqueue(Payload payload) {
        if (payload == null || destroyed) return;
        if (!markEventIfNew(payload.eventId)) return;
        postPayload(payload);
    }

    public void enqueuePreview(Payload payload) {
        if (payload == null || destroyed) return;
        postPayload(payload);
    }

    private void postPayload(Payload payload) {
        mainHandler.post(() -> {
            if (destroyed) return;
            queue.add(payload);
            if (!showing) showNext();
        });
    }

    private final View.OnLayoutChangeListener hostLayoutListener = (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
        if (right - left != oldRight - oldLeft) updateCardBounds();
    };

    public void onHostConfigurationChanged() {
        updateCardBounds();
        if (cardRoot != null) cardRoot.requestApplyInsets();
    }

    private void updateCardBounds() {
        if (destroyed || cardRoot == null) return;
        int available = hostContainer.getWidth();
        if (available <= 0) available = context.getResources().getDisplayMetrics().widthPixels;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) cardRoot.getLayoutParams();
        lp.width = com.brumclassics.mobile.ui.ConfigurationMetrics.overlayWidth(available, context.getResources().getDisplayMetrics().density);
        lp.gravity = available > dp(520) ? (Gravity.TOP | Gravity.END) : (Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.leftMargin = lp.rightMargin = dp(12);
        cardRoot.setLayoutParams(lp);
    }

    public void destroy() {
        destroyed = true;
        hostContainer.removeOnLayoutChangeListener(hostLayoutListener);
        mainHandler.removeCallbacksAndMessages(null);
        imageExecutor.shutdownNow();
        if (cardRoot != null) cardRoot.animate().cancel();
        if (badgeImage != null) badgeImage.animate().cancel();
        if (durationBar != null) durationBar.animate().cancel();
        if (shimmerView != null) shimmerView.animate().cancel();
        if (cardRoot != null && cardRoot.getParent() == hostContainer) {
            hostContainer.removeView(cardRoot);
        }
    }

    private void buildCard() {
        cardRoot = new FrameLayout(context) {
            @Override public boolean dispatchTouchEvent(MotionEvent ev) { return false; }
            @Override public boolean onTouchEvent(MotionEvent event) { return false; }
        };
        cardRoot.setFocusable(false);
        cardRoot.setFocusableInTouchMode(false);
        cardRoot.setClickable(false);
        cardRoot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        cardRoot.setVisibility(View.GONE);
        cardRoot.setClipToOutline(true);

        cardBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{COLOR_BG_TOP, COLOR_BG_BOTTOM});
        cardBg.setCornerRadius(dp(8));
        cardBg.setStroke(Math.max(1, dp(1)), COLOR_BORDER_GREEN);
        cardRoot.setBackground(cardBg);
        cardRoot.setElevation(dp(12));

        View topHairline = new View(context);
        topHairline.setBackgroundColor(Color.argb(13, 255, 255, 255));
        cardRoot.addView(topHairline, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)), Gravity.TOP));

        shimmerView = new View(context);
        GradientDrawable shimmerBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.TRANSPARENT, Color.argb(72, 255, 214, 64), Color.TRANSPARENT}
        );
        shimmerView.setBackground(shimmerBg);
        shimmerView.setVisibility(View.GONE);
        cardRoot.addView(shimmerView, new FrameLayout.LayoutParams(dp(72), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START));

        durationBar = new View(context);
        durationBar.setBackgroundColor(COLOR_NEON_GREEN);
        durationBar.setPivotX(0f);
        cardRoot.addView(durationBar, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, Math.max(2, dp(2)), Gravity.BOTTOM));

        LinearLayout inner = new LinearLayout(context);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        inner.setPadding(dp(12), dp(10), dp(12), dp(10));
        cardRoot.addView(inner, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        badgeBox = new FrameLayout(context);
        badgeBg = new GradientDrawable();
        badgeBg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        badgeBg.setGradientRadius(dp(42));
        badgeBg.setGradientCenter(0.5f, 0.5f);
        badgeBg.setColors(new int[]{Color.rgb(38, 51, 31), Color.rgb(10, 14, 11)});
        badgeBg.setCornerRadius(dp(7));
        badgeBg.setStroke(Math.max(1, dp(1)), Color.argb(64, 157, 255, 59));
        badgeBox.setBackground(badgeBg);
        badgeBox.setClipToOutline(true);

        badgeImage = new ImageView(context);
        badgeImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        badgeImage.setImageDrawable(new CartridgeDrawable(COLOR_NEON_GREEN));
        FrameLayout.LayoutParams badgeImgLp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER);
        badgeBox.addView(badgeImage, badgeImgLp);
        inner.addView(badgeBox, new LinearLayout.LayoutParams(dp(60), dp(60)));

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textColLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textColLp.setMargins(dp(12), 0, 0, 0);

        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        View statusDot = new View(context);
        statusDotBg = new GradientDrawable();
        statusDotBg.setShape(GradientDrawable.OVAL);
        statusDotBg.setColor(COLOR_NEON_GREEN);
        statusDot.setBackground(statusDotBg);
        statusDot.setElevation(dp(2));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dotLp.setMarginEnd(dp(6));
        headerRow.addView(statusDot, dotLp);

        eyebrowView = new TextView(context);
        eyebrowView.setText("CONQUISTA DESBLOQUEADA");
        eyebrowView.setTextColor(COLOR_NEON_GREEN);
        eyebrowView.setTypeface(Typeface.DEFAULT_BOLD);
        eyebrowView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        eyebrowView.setLetterSpacing(0.08f);
        eyebrowView.setSingleLine(true);
        eyebrowView.setEllipsize(TextUtils.TruncateAt.END);
        headerRow.addView(eyebrowView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        pointsView = new TextView(context);
        pointsView.setTextColor(COLOR_NEON_GREEN);
        pointsView.setTypeface(Typeface.DEFAULT_BOLD);
        pointsView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        pillBg = new GradientDrawable();
        pillBg.setColor(Color.argb(26, 157, 255, 59));
        pillBg.setCornerRadius(dp(6));
        pillBg.setStroke(Math.max(1, dp(1)), Color.argb(64, 157, 255, 59));
        pointsView.setBackground(pillBg);
        pointsView.setPadding(dp(7), dp(2), dp(7), dp(2));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pillLp.setMarginStart(dp(8));
        headerRow.addView(pointsView, pillLp);

        textCol.addView(headerRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        titleView = new TextView(context);
        titleView.setTextColor(COLOR_TITLE);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(3);
        textCol.addView(titleView, titleLp);

        descriptionView = new TextView(context);
        descriptionView.setTextColor(COLOR_MUTED);
        descriptionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        descriptionView.setMaxLines(2);
        descriptionView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(2);
        textCol.addView(descriptionView, descLp);

        inner.addView(textCol, textColLp);

        int availableWidth = hostContainer.getWidth() > 0 ? hostContainer.getWidth() : context.getResources().getDisplayMetrics().widthPixels;
        int maxWidthPx = com.brumclassics.mobile.ui.ConfigurationMetrics.overlayWidth(availableWidth, context.getResources().getDisplayMetrics().density);
        int gravity = availableWidth > dp(520) ? (Gravity.TOP | Gravity.END) : (Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(maxWidthPx, FrameLayout.LayoutParams.WRAP_CONTENT, gravity);
        cardLp.setMargins(dp(12), dp(14), dp(12), 0);
        cardRoot.setOnApplyWindowInsetsListener((view, insets) -> {
            int topInset = 0;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                topInset = insets.getInsets(android.view.WindowInsets.Type.statusBars() | android.view.WindowInsets.Type.displayCutout()).top;
            } else {
                topInset = insets.getSystemWindowInsetTop();
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
            int desiredTop = topInset + dp(12);
            if (lp.topMargin != desiredTop) {
                lp.topMargin = desiredTop;
                view.setLayoutParams(lp);
            }
            return insets;
        });
        hostContainer.addView(cardRoot, cardLp);
    }

    private void showNext() {
        if (destroyed || showing || queue.isEmpty()) return;
        Payload next = queue.poll();
        if (next == null) return;
        showing = true;
        currentEventId = next.eventId;

        final boolean shiny = next.isShinyDiscovery;
        final int activeAccent = shiny ? COLOR_SHINY_GOLD : COLOR_NEON_GREEN;
        if (cardBg != null) {
            cardBg.setStroke(Math.max(1, dp(1)), shiny ? COLOR_BORDER_SHINY : COLOR_BORDER_GREEN);
        }
        if (badgeBg != null) {
            badgeBg.setColors(shiny
                    ? new int[]{Color.rgb(54, 44, 20), Color.rgb(14, 12, 8)}
                    : new int[]{Color.rgb(38, 51, 31), Color.rgb(10, 14, 11)});
            badgeBg.setStroke(Math.max(1, dp(1)), shiny ? Color.argb(128, 255, 214, 64) : Color.argb(64, 157, 255, 59));
        }
        if (statusDotBg != null) {
            statusDotBg.setColor(activeAccent);
        }
        if (pillBg != null) {
            pillBg.setColor(shiny ? Color.argb(38, 255, 214, 64) : Color.argb(26, 157, 255, 59));
            pillBg.setStroke(Math.max(1, dp(1)), shiny ? Color.argb(115, 255, 214, 64) : Color.argb(64, 157, 255, 59));
        }
        if (eyebrowView != null) {
            eyebrowView.setText(next.eyebrow.toUpperCase(Locale.ROOT));
            eyebrowView.setTextColor(activeAccent);
        }
        titleView.setText(next.title);
        descriptionView.setText(next.description);
        descriptionView.setVisibility(next.description.isEmpty() ? View.GONE : View.VISIBLE);
        String pill = BrumAchievementModel.formatPointsPill(next.pillText, next.points);
        if (!pill.isEmpty()) {
            pointsView.setText(pill);
            pointsView.setTextColor(activeAccent);
            pointsView.setVisibility(View.VISIBLE);
        } else {
            pointsView.setVisibility(View.GONE);
        }
        badgeImage.animate().cancel();
        badgeImage.setAlpha(1f);
        badgeImage.setTag(null); // Invalidate an in-flight sprite from the preceding popup.
        if (next.pokedexNationalDexNumber > 0) {
            int mode = shiny
                    ? com.brumclassics.mobile.extensions.PokedexSpriteRenderer.MODE_SHINY
                    : com.brumclassics.mobile.extensions.PokedexSpriteRenderer.MODE_NORMAL;
            com.brumclassics.mobile.extensions.PokedexSpriteRenderer.bind(badgeImage, next.pokedexNationalDexNumber, mode, true);
        } else {
            badgeImage.setImageDrawable(new CartridgeDrawable(activeAccent));
            if (!next.badgeUrl.isEmpty()) {
                loadBadgeAsync(next.eventId, next.badgeUrl);
            }
        }

        hostContainer.bringChildToFront(cardRoot);
        cardRoot.setVisibility(View.VISIBLE);
        boolean reduceMotion = isReducedMotion();
        cardRoot.animate().cancel();
        cardRoot.setAlpha(0f);
        cardRoot.setTranslationY(0f);
        cardRoot.setTranslationX(reduceMotion ? 0f : dp(24));
        cardRoot.setScaleX(reduceMotion ? 1f : 0.95f);
        cardRoot.setScaleY(reduceMotion ? 1f : 0.95f);
        cardRoot.animate()
            .alpha(1f)
            .translationX(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setInterpolator(new DecelerateInterpolator(1.8f))
            .setDuration(reduceMotion ? 100 : 260)
            .start();

        if (durationBar != null) {
            durationBar.animate().cancel();
            durationBar.setBackgroundColor(activeAccent);
            durationBar.setScaleX(1f);
            if (!reduceMotion) {
                durationBar.animate()
                    .scaleX(0f)
                    .setDuration(4000L)
                    .setInterpolator(new LinearInterpolator())
                    .start();
            }
        }

        if (shimmerView != null) {
            shimmerView.animate().cancel();
            if (shiny && !reduceMotion) {
                int cardW = cardRoot.getLayoutParams() != null && cardRoot.getLayoutParams().width > 0
                        ? cardRoot.getLayoutParams().width : dp(340);
                shimmerView.setVisibility(View.VISIBLE);
                shimmerView.setTranslationX(-dp(80));
                shimmerView.setAlpha(0.9f);
                shimmerView.animate()
                    .translationX(cardW + dp(40))
                    .alpha(0f)
                    .setStartDelay(160L)
                    .setDuration(720L)
                    .setInterpolator(new AccelerateDecelerateInterpolator())
                    .withEndAction(() -> {
                        if (shimmerView != null) shimmerView.setVisibility(View.GONE);
                    })
                    .start();
            } else {
                shimmerView.setVisibility(View.GONE);
            }
        }

        mainHandler.postDelayed(this::hideCurrent, 4000);
    }

    private void hideCurrent() {
        if (destroyed) return;
        boolean reduceMotion = isReducedMotion();
        cardRoot.animate().cancel();
        cardRoot.animate()
            .alpha(0f)
            .translationX(reduceMotion ? 0f : dp(24))
            .scaleX(reduceMotion ? 1f : 0.96f)
            .scaleY(reduceMotion ? 1f : 0.96f)
            .setDuration(reduceMotion ? 100 : 200)
            .withEndAction(() -> {
                cardRoot.setVisibility(View.GONE);
                cardRoot.setTranslationX(0f);
                cardRoot.setScaleX(1f);
                cardRoot.setScaleY(1f);
                showing = false;
                showNext();
            })
            .start();
    }

    private boolean isReducedMotion() {
        try {
            if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
                return true;
            }
            if (Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) {
                return true;
            }
            SharedPreferences prefs = context.getSharedPreferences("brum_mobile_prefs", Context.MODE_PRIVATE);
            return !prefs.getBoolean("smooth_animations", true);
        } catch (Exception ignored) {
            return false;
        }
    }

    private void loadBadgeAsync(String expectedEventId, String urlString) {
        imageExecutor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(urlString).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("User-Agent", BrumAchievementModel.formatUserAgent(BuildConfig.VERSION_NAME));
                if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                    try (InputStream in = conn.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                        byte[] buf = new byte[8192];
                        int total = 0;
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            total += n;
                            if (total > 2 * 1024 * 1024) return;
                            out.write(buf, 0, n);
                        }
                        byte[] bytes = out.toByteArray();
                        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (bmp != null) {
                            mainHandler.post(() -> {
                                if (!destroyed && expectedEventId.equals(currentEventId)) {
                                    badgeImage.animate().cancel();
                                    badgeImage.setImageBitmap(bmp);
                                    if (!isReducedMotion()) {
                                        badgeImage.setAlpha(0f);
                                        badgeImage.animate().alpha(1f).setDuration(160L).start();
                                    } else {
                                        badgeImage.setAlpha(1f);
                                    }
                                }
                            });
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }

    private static final class CartridgeDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path cached = new Path();
        private final Matrix matrix = new Matrix();
        private final Path basePath;

        CartridgeDrawable(int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            basePath = buildBasePath();
        }

        private static Path buildBasePath() {
            Path p = new Path();
            p.setFillType(Path.FillType.EVEN_ODD);
            p.moveTo(44, 38); p.lineTo(212, 38); p.lineTo(230, 56); p.lineTo(230, 196);
            p.lineTo(208, 218); p.lineTo(48, 218); p.lineTo(26, 196); p.lineTo(26, 56); p.close();
            p.moveTo(52, 66); p.lineTo(204, 66); p.lineTo(216, 78); p.lineTo(216, 153);
            p.lineTo(204, 165); p.lineTo(52, 165); p.lineTo(40, 153); p.lineTo(40, 78); p.close();
            p.addRect(72, 182, 184, 218, Path.Direction.CW);
            Path pins = new Path();
            for (int x : new int[]{83, 108, 133, 158}) {
                pins.addRect(x, 190, x + 16, 218, Path.Direction.CW);
            }
            p.op(pins, Path.Op.UNION);
            return p;
        }

        @Override public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            if (b.isEmpty()) return;
            matrix.reset();
            matrix.setScale(b.width() / 256f, b.height() / 256f);
            matrix.postTranslate(b.left, b.top);
            basePath.transform(matrix, cached);
            canvas.drawPath(cached, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
