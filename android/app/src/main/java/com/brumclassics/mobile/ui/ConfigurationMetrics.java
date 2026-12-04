package com.brumclassics.mobile.ui;

/** Pure metric decisions shared by the live Android layout and host tests. */
public final class ConfigurationMetrics {
    private ConfigurationMetrics() {}
    public static int columns(int widthDp) { return widthDp >= 600 ? 3 : 2; }
    public static int pageSideDp(int widthDp) { return widthDp >= 700 ? 48 : 20; }
    public static int overlayWidth(int availablePixels, float density) {
        return Math.max(1, Math.min(Math.round(440 * density), availablePixels - Math.round(24 * density)));
    }

    // Keep the original pixel/density pair across round trips, avoiding repeated
    // rounding drift. A live edit becomes a new baseline at the previous density.
    static final class Pixels {
        private int base, last;
        private float density;
        Pixels(int pixels, float density) { base = last = pixels; this.density = density; }
        int at(int current, float previousDensity, float nextDensity) {
            if (current != last) { base = current; density = previousDensity; }
            last = Math.round(base * nextDensity / Math.max(0.01f, density));
            return last;
        }
    }
}
