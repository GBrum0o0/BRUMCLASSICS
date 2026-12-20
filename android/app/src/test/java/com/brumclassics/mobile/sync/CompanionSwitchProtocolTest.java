package com.brumclassics.mobile.sync;

import com.brumclassics.mobile.model.Game;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class CompanionSwitchProtocolTest {
    public static void main(String[] args) {
        String uuid = "94489c92-5741-48c4-83b8-ca0b85e726bb";
        assertState("ready", uuid, true, false, true, false);
        assertState("confirmation_required", uuid, true, false, true, false);
        assertState("checking", uuid, false, true, true, false);
        assertState("closing", uuid, false, true, true, false);
        assertState("cancel_requested", uuid, false, true, false, false);
        assertState("launching", uuid, false, true, false, false);
        assertState("verifying_launch", uuid, false, true, false, false);
        assertState("too_late", uuid, false, true, false, false);
        assertState("completed", uuid, false, false, false, true);
        assertState("already_running", "", false, false, false, true);
        assertState("manual_close_required", "", false, false, false, false);
        assertState("launch_unconfirmed", uuid, false, false, false, false);
        assertState("close_failed", uuid, false, false, false, false);
        assertState("expired", uuid, false, false, false, false);
        assertState("cancelled", uuid, false, false, false, false);
        rejected("ready", "");
        rejected("closing", "123");
        rejected("complete", uuid);
        rejected("", uuid);
        check(!CompanionSwitchProtocol.matchesOperation(uuid, ""), "A resposta perdeu o identificador da troca");
        check(!CompanionSwitchProtocol.matchesOperation(uuid, "94489c92-5741-48c4-83b8-ca0b85e726bc"), "Resposta pertence a outra troca");
        check(CompanionSwitchProtocol.matchesOperation(uuid, uuid), "Resposta não reconhecida");
        check(CompanionSwitchProtocol.requiresExplicitConfirmation(CompanionSwitchProtocol.State.CONFIRMATION_REQUIRED), "Troca de jogo ativo exige confirmação");
        check(!CompanionSwitchProtocol.requiresExplicitConfirmation(CompanionSwitchProtocol.State.READY), "Sem jogo ativo basta a ação Jogar");

        // Companion installed filter parity (iOS CompanionSwitch.swift:41-42)
        Game uninstalledPc = new Game("steam:1", "Half-Life 2", "", "PC", "FPS", Game.Status.BACKLOG, 0, 0, false, 0, 0,
                "", false, Collections.emptyList(), true, true);
        Game installedPc = new Game("steam:2", "Portal 2", "", "PC", "Puzzle", Game.Status.PLAYING, 50, 120, true, 0, 0,
                "", true, Collections.emptyList(), true, true);
        Game installedClassic = new Game("classic:1", "Chrono Trigger", "", "SNES", "RPG", Game.Status.PLAYING, 20, 60, true, 0, 0,
                "", true, Collections.emptyList(), true, true);
        List<Game> filtered = CompanionSwitchProtocol.filterSelectableGames(
                Arrays.asList(uninstalledPc, installedPc, null, installedClassic));
        check(filtered.size() == 2, "Only installed Companion games are selectable");
        check("Chrono Trigger".equals(filtered.get(0).title), "Selectable games sorted case-insensitively");
        check("Portal 2".equals(filtered.get(1).title), "Second selectable game preserved");
        check(CompanionSwitchProtocol.filterSelectableGames(null).isEmpty(), "Null list handled safely");

        System.out.println("CompanionSwitchProtocolTest: OK");
    }

    private static void assertState(String value, String id, boolean start, boolean poll, boolean cancel, boolean confirmed) {
        CompanionSwitchProtocol.State state = CompanionSwitchProtocol.parse(value, id);
        check(state.canStart == start, value + " start");
        check(state.shouldPoll == poll, value + " poll");
        check(state.canCancel == cancel, value + " cancel");
        check(state.launchConfirmed == confirmed, value + " confirmed");
    }

    private static void rejected(String value, String id) {
        try {
            CompanionSwitchProtocol.parse(value, id);
            throw new AssertionError("Resposta inválida aceita");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
