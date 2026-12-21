package com.brumclassics.mobile.assistant;

import java.util.Arrays;

public final class TuchoState {
    static final long REACTION_MILLIS = 1_500;
    private static final long DEDUP_MILLIS = 12_000;
    private static final long RECENT_MILLIS = 45_000;

    enum Mode {
        ANIMATED("Visível · Reage aos eventos do aplicativo", true),
        QUIET("Silencioso · Só reage quando você toca", true),
        HIDDEN("Oculto · Acesso pelas configurações", false),
        DISABLED("Desativado", false);

        final String label;
        final boolean visible;

        Mode(String label, boolean visible) {
            this.label = label;
            this.visible = visible;
        }

        static Mode fromStored(String value) {
            for (Mode mode : values()) if (mode.name().equals(value)) return mode;
            return ANIMATED;
        }
    }

    enum Pose {
        IDLE(0), BLINK(1), OBSERVE(2), HAPPY(3), SAD(4), SURPRISED(5), CONFUSED(6),
        THINKING(7), SLEEP(8), CELEBRATE(9), WORRIED(10), LOADING(11), WAITING(12), INTERACTING(13);

        final int row;

        Pose(int row) { this.row = row; }
    }

    public enum Event {
        SYNC_STARTED(Pose.LOADING, 1, "A biblioteca começou a sincronizar."),
        SYNCED(Pose.HAPPY, 1, "A biblioteca recebida foi atualizada."),
        DISCONNECTED(Pose.SAD, 2, "A conexão com o PC caiu."),
        UPDATED(Pose.SURPRISED, 1, "Uma atualização foi encontrada no Perfil."),
        DOWNLOADING(Pose.WAITING, 1, "O download do jogo começou."),
        DOWNLOAD_COMPLETE(Pose.HAPPY, 2, "Um jogo baixado está disponível offline."),
        INSTALLED(Pose.HAPPY, 2, "O computador concluiu a instalação de um jogo."),
        SAVE_SYNCED(Pose.HAPPY, 2, "O Save Sync enviou a fila de saves."),
        ACHIEVEMENT(Pose.CELEBRATE, 3, "Uma conquista foi desbloqueada."),
        DISCOVERY(Pose.CELEBRATE, 3, "Uma descoberta entrou na Pokédex Universal."),
        SESSION_FINISHED(Pose.HAPPY, 2, "Uma sessão de jogo foi concluída."),
        PROBLEM(Pose.WORRIED, 4, "Uma operação falhou. Confira o aviso na tela correspondente."),
        SAVE_CONFLICT(Pose.WORRIED, 5, "Há um conflito de save. Confira o Save Sync em Configurações."),
        TOUCHED(Pose.INTERACTING, 6, "");

        final Pose pose;
        final int priority;
        final String message;

        Event(Pose pose, int priority, String message) {
            this.pose = pose;
            this.priority = priority;
            this.message = message;
        }
    }

    private final long[] recentByEvent = new long[Event.values().length];
    private Mode mode;
    private Event reaction;
    private long reactionAt;
    private Event latest;
    private long latestAt;

    TuchoState(Mode mode) {
        this.mode = mode;
        Arrays.fill(recentByEvent, -DEDUP_MILLIS);
    }

    Mode mode() { return mode; }

    void setMode(Mode next) {
        if (mode == next) return;
        mode = next;
        clearReaction();
        latest = null;
        Arrays.fill(recentByEvent, -DEDUP_MILLIS);
    }

    void clearReaction() { reaction = null; }

    boolean react(Event event, long now) {
        if (!mode.visible || (mode == Mode.QUIET && event != Event.TOUCHED)) return false;
        if (event != Event.TOUCHED && now - recentByEvent[event.ordinal()] < DEDUP_MILLIS) return false;
        if (reaction != null && elapsed(now) < REACTION_MILLIS && reaction.priority > event.priority) return false;
        reaction = event;
        reactionAt = now;
        if (event != Event.TOUCHED) {
            recentByEvent[event.ordinal()] = now;
            latest = event;
            latestAt = now;
        }
        return true;
    }

    long elapsed(long now) { return Math.max(0L, now - reactionAt); }

    Pose pose(long now) {
        return reaction != null && elapsed(now) < REACTION_MILLIS ? reaction.pose : Pose.IDLE;
    }

    Event recentEvent(long now) {
        return latest != null && now - latestAt < RECENT_MILLIS ? latest : null;
    }
}
