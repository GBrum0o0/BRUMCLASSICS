package com.brumclassics.mobile.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Reflows programmatic views in place: no Activity/runtime/session recreation. */
public final class ConfigurationLayout {
    private final Context context;
    private float density, textDensity;
    private final Map<View, Metrics> metrics = new WeakHashMap<>();
    private final Map<View, Boolean> pages = new WeakHashMap<>();
    private final Map<View, Integer> wideViews = new WeakHashMap<>();

    public ConfigurationLayout(Context context) {
        this.context = context;
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        density = dm.density;
        textDensity = dm.scaledDensity;
    }

    public void page(View page) { pages.put(page, true); }
    public void wideOnly(View view, int minimumDp) {
        wideViews.put(view, minimumDp);
        view.setVisibility(context.getResources().getConfiguration().screenWidthDp >= minimumDp ? View.VISIBLE : View.GONE);
    }

    public static void cancelTouches(View root) {
        if (root == null) return;
        long now = SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
        try { root.dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
    }

    public void reflow(View root) {
        if (root == null) return;
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        apply(root, density, dm.density, textDensity, dm.scaledDensity);
        density = dm.density;
        textDensity = dm.scaledDensity;
        root.requestLayout();
        root.invalidate();
    }

    private void apply(View view, float oldDensity, float nextDensity, float oldText, float nextText) {
        Metrics m = metrics.get(view);
        if (m == null) { m = new Metrics(); metrics.put(view, m); }
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp != null) {
            if (lp.width > 0) lp.width = m.px("width", lp.width, oldDensity, nextDensity);
            if (lp.height > 0) lp.height = m.px("height", lp.height, oldDensity, nextDensity);
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) lp;
                int start = margins.getMarginStart(), end = margins.getMarginEnd();
                margins.leftMargin = m.px("left", margins.leftMargin, oldDensity, nextDensity);
                margins.rightMargin = m.px("right", margins.rightMargin, oldDensity, nextDensity);
                margins.topMargin = m.px("top", margins.topMargin, oldDensity, nextDensity);
                margins.bottomMargin = m.px("bottom", margins.bottomMargin, oldDensity, nextDensity);
                if (margins.isMarginRelative()) {
                    margins.setMarginStart(m.px("start", start, oldDensity, nextDensity));
                    margins.setMarginEnd(m.px("end", end, oldDensity, nextDensity));
                }
            }
            view.setLayoutParams(lp);
        }
        view.setPadding(m.px("padLeft", view.getPaddingLeft(), oldDensity, nextDensity),
            m.px("padTop", view.getPaddingTop(), oldDensity, nextDensity),
            m.px("padRight", view.getPaddingRight(), oldDensity, nextDensity),
            m.px("padBottom", view.getPaddingBottom(), oldDensity, nextDensity));
        view.setMinimumWidth(m.px("minWidth", view.getMinimumWidth(), oldDensity, nextDensity));
        view.setMinimumHeight(m.px("minHeight", view.getMinimumHeight(), oldDensity, nextDensity));
        view.setElevation(m.px("elevation", Math.round(view.getElevation()), oldDensity, nextDensity));
        if (view.getBackground() instanceof GradientDrawable) {
            GradientDrawable bg = (GradientDrawable) view.getBackground();
            float[] corners = bg.getCornerRadii();
            if (corners == null) {
                bg.setCornerRadius(m.px("radius", Math.round(bg.getCornerRadius()), oldDensity, nextDensity));
            } else {
                for (int i = 0; i < corners.length; i++) corners[i] = m.px("radius" + i, Math.round(corners[i]), oldDensity, nextDensity);
                bg.setCornerRadii(corners);
            }
        }
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px("text", Math.round(text.getTextSize()), oldText, nextText));
            text.setCompoundDrawablePadding(m.px("compound", text.getCompoundDrawablePadding(), oldDensity, nextDensity));
        }
        if (pages.containsKey(view)) {
            int side = Math.round(ConfigurationMetrics.pageSideDp(context.getResources().getConfiguration().screenWidthDp) * nextDensity);
            view.setPadding(side, view.getPaddingTop(), side, view.getPaddingBottom());
        }
        Integer minimum = wideViews.get(view);
        if (minimum != null) view.setVisibility(context.getResources().getConfiguration().screenWidthDp >= minimum ? View.VISIBLE : View.GONE);
        if (view instanceof GridView) {
            GridView grid = (GridView) view;
            grid.setNumColumns(ConfigurationMetrics.columns(context.getResources().getConfiguration().screenWidthDp));
            grid.setHorizontalSpacing(m.px("horizontalGap", grid.getHorizontalSpacing(), oldDensity, nextDensity));
            grid.setVerticalSpacing(m.px("verticalGap", grid.getVerticalSpacing(), oldDensity, nextDensity));
        }
        if (view instanceof ScrollView || view instanceof HorizontalScrollView) {
            final int x = m.px("scrollX", view.getScrollX(), oldDensity, nextDensity);
            final int y = m.px("scrollY", view.getScrollY(), oldDensity, nextDensity);
            view.post(() -> view.scrollTo(x, y));
        } else if (view instanceof AbsListView) {
            AbsListView list = (AbsListView) view;
            int position = list.getFirstVisiblePosition();
            View first = list.getChildAt(0);
            int top = first == null ? 0 : Math.round(first.getTop() * nextDensity / Math.max(0.01f, oldDensity));
            if (position >= 0) list.post(() -> list.setSelectionFromTop(position, top));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i), oldDensity, nextDensity, oldText, nextText);
        }
    }

    private static final class Metrics {
        private final Map<String, ConfigurationMetrics.Pixels> values = new HashMap<>();
        int px(String key, int current, float previousDensity, float nextDensity) {
            ConfigurationMetrics.Pixels value = values.get(key);
            if (value == null) { value = new ConfigurationMetrics.Pixels(current, previousDensity); values.put(key, value); }
            return value.at(current, previousDensity, nextDensity);
        }
    }
}
