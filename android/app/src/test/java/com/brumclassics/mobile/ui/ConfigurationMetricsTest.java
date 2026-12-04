package com.brumclassics.mobile.ui;

public final class ConfigurationMetricsTest {
    public static void main(String[] args) {
        ConfigurationMetrics.Pixels size = new ConfigurationMetrics.Pixels(59, 1.5f);
        int current = 59;
        for (int cycle = 0; cycle < 100; cycle++) {
            current = size.at(current, 1.5f, 2.75f);
            equal(108, current);
            current = size.at(current, 2.75f, 1.5f);
            equal(59, current);
        }
        // A caller can change a live dimension between configuration events.
        current = size.at(90, 1.5f, 3f);
        equal(180, current);
        equal(90, size.at(current, 3f, 1.5f));
        equal(2, ConfigurationMetrics.columns(599));
        equal(3, ConfigurationMetrics.columns(600));
        equal(20, ConfigurationMetrics.pageSideDp(699));
        equal(48, ConfigurationMetrics.pageSideDp(700));
        equal(440, ConfigurationMetrics.overlayWidth(880, 1f));
        equal(176, ConfigurationMetrics.overlayWidth(200, 1f));
        equal(1, ConfigurationMetrics.overlayWidth(20, 2f));
        equal(552, ConfigurationMetrics.overlayWidth(600, 2f));
        System.out.println("ConfigurationMetricsTest: 100 density round trips, live edits, breakpoints and overlay bounds PASS");
    }
    private static void equal(int expected, int actual) {
        if (expected != actual) throw new AssertionError(expected + " != " + actual);
    }
}
