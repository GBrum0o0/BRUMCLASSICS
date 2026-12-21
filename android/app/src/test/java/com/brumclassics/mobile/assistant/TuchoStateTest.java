package com.brumclassics.mobile.assistant;

public final class TuchoStateTest {
    public static void main(String[] args) {
        TuchoState state = new TuchoState(TuchoState.Mode.ANIMATED);
        check(state.pose(50) == TuchoState.Pose.IDLE, "idle at startup");
        check(state.react(TuchoState.Event.SYNC_STARTED, 100), "first operation");
        check(state.pose(100) == TuchoState.Pose.LOADING, "real operation reaction");
        check(state.react(TuchoState.Event.ACHIEVEMENT, 200), "achievement outranks routine operation");
        check(!state.react(TuchoState.Event.UPDATED, 300), "routine event cannot replace achievement");
        check(state.pose(301) == TuchoState.Pose.CELEBRATE, "celebration remains visible");
        check(state.react(TuchoState.Event.SAVE_CONFLICT, 400), "save conflict outranks celebration");
        check(state.pose(401) == TuchoState.Pose.WORRIED, "conflict is visible");
        check(state.pose(2500) == TuchoState.Pose.IDLE, "pulse expires");
        check(state.recentEvent(2500) == TuchoState.Event.SAVE_CONFLICT, "recent warning available on request");
        check(!state.react(TuchoState.Event.SAVE_CONFLICT, 2600), "identical warning is deduplicated");
        check(state.recentEvent(60_000) == null, "stale reaction is not a current status");

        check(state.react(TuchoState.Event.INSTALLED, 60_500), "an installation can animate");
        state.clearReaction();
        check(state.pose(60_501) == TuchoState.Pose.IDLE, "lifecycle clears the running animation");
        check(state.recentEvent(60_501) == TuchoState.Event.INSTALLED, "short recent history remains available");

        state.setMode(TuchoState.Mode.QUIET);
        check(state.mode().visible, "quiet remains accessible");
        check(!state.react(TuchoState.Event.ACHIEVEMENT, 61_000), "quiet suppresses automatic animation");
        check(state.react(TuchoState.Event.TOUCHED, 61_100), "quiet responds to user interaction");
        check(state.recentEvent(61_101) == null, "taps do not replace a recent operation");
        state.setMode(TuchoState.Mode.HIDDEN);
        check(!state.mode().visible, "hidden removes surface");
        check(!state.react(TuchoState.Event.TOUCHED, 62_000), "hidden ignores animation");
        state.setMode(TuchoState.Mode.DISABLED);
        check(!state.react(TuchoState.Event.ACHIEVEMENT, 63_000), "off ignores events");
        check(state.pose(63_000) == TuchoState.Pose.IDLE, "old pose reset");
        state.setMode(TuchoState.Mode.ANIMATED);
        check(state.recentEvent(63_001) == null, "reactivation does not replay old events");
        check(TuchoState.Mode.fromStored("invalid") == TuchoState.Mode.ANIMATED, "unknown value migrates to default");
        int rows = 0;
        for (TuchoState.Pose pose : TuchoState.Pose.values()) {
            check(pose.row == rows++, "pose order agrees with shared atlas");
        }
        check(rows == 14, "fourteen atlas rows");

        TuchoState polling = new TuchoState(TuchoState.Mode.ANIMATED);
        check(polling.react(TuchoState.Event.SYNC_STARTED, 100), "first poll starts");
        check(polling.react(TuchoState.Event.SYNCED, 500), "first poll completes");
        check(!polling.react(TuchoState.Event.SYNC_STARTED, 2_000), "alternating poll events are deduplicated");
        check(!polling.react(TuchoState.Event.SYNCED, 2_100), "repeated completion suppressed");
        check(polling.react(TuchoState.Event.SYNCED, 12_500), "completion reacts after cooldown");
        System.out.println("Tucho state: all assertions passed");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
