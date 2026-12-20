package com.brumclassics.mobile.sync;

import com.brumclassics.mobile.model.Game;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class CompanionSwitchProtocol {
    public static final int VERSION = 1;
    public static final String ENDPOINT = "/v1/companion/switch-game";

    /**
     * Filters Companion PC switch candidates to installed games, matching iOS CompanionGamePicker.
     */
    public static List<Game> filterSelectableGames(List<Game> games) {
        ArrayList<Game> selectable = new ArrayList<>();
        if (games != null) {
            for (Game game : games) {
                if (game != null && game.installed) {
                    selectable.add(game);
                }
            }
        }
        selectable.sort(Comparator.comparing(game -> game.title == null ? "" : game.title, String.CASE_INSENSITIVE_ORDER));
        return selectable;
    }

    private static final Pattern OPERATION_ID =
        Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private CompanionSwitchProtocol() {}

    public enum State {
        READY(true, false, true, false),
        CONFIRMATION_REQUIRED(true, false, true, false),
        CHECKING(false, true, true, false),
        CLOSING(false, true, true, false),
        CANCEL_REQUESTED(false, true, false, false),
        LAUNCHING(false, true, false, false),
        VERIFYING_LAUNCH(false, true, false, false),
        TOO_LATE(false, true, false, false),
        COMPLETED(false, false, false, true),
        ALREADY_RUNNING(false, false, false, true),
        MANUAL_CLOSE_REQUIRED, BUSY, UNAVAILABLE, SESSION_CHANGED, EXPIRED,
        CLOSE_FAILED, LAUNCH_FAILED, LAUNCH_UNCONFIRMED, CANCELLED, UNKNOWN_OPERATION,
        INVALID_REQUEST, FAILED;

        public final boolean canStart;
        public final boolean shouldPoll;
        public final boolean canCancel;
        public final boolean launchConfirmed;

        State() { this(false, false, false, false); }

        State(boolean canStart, boolean shouldPoll, boolean canCancel, boolean launchConfirmed) {
            this.canStart = canStart;
            this.shouldPoll = shouldPoll;
            this.canCancel = canCancel;
            this.launchConfirmed = launchConfirmed;
        }
    }

    public static State parse(String value, String operationId) {
        if (value == null || !value.matches("[a-z_]+")) {
            throw new IllegalArgumentException("Estado de troca inválido.");
        }
        State state = State.valueOf(value.toUpperCase(Locale.ROOT));
        boolean hasOperation = operationId != null && !operationId.isEmpty();
        if ((state.canStart || state.shouldPoll || state == State.COMPLETED || hasOperation)
                && !validOperationId(operationId)) {
            throw new IllegalArgumentException("Identificador de troca inválido.");
        }
        return state;
    }

    public static boolean requiresExplicitConfirmation(State state) {
        return state == State.CONFIRMATION_REQUIRED;
    }

    public static boolean validOperationId(String operationId) {
        return operationId != null && OPERATION_ID.matcher(operationId).matches();
    }

    public static boolean matchesOperation(String expected, String received) {
        return validOperationId(expected) && expected.equals(received);
    }
}
