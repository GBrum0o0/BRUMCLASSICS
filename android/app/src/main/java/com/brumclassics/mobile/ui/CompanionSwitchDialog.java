package com.brumclassics.mobile.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.brumclassics.mobile.model.Game;
import com.brumclassics.mobile.sync.BridgeClient;
import com.brumclassics.mobile.sync.CompanionSwitchProtocol;
import com.brumclassics.mobile.sync.CompanionSwitchProtocol.State;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class CompanionSwitchDialog {
    private static final long POLL_DELAY_MS = 1000L;
    private static final long OBSERVE_FOR_MS = 160_000L;
    private static final int BG = Color.rgb(9, 10, 12);
    private static final int SURFACE = Color.rgb(17, 19, 23);
    private static final int RAISED = Color.rgb(23, 26, 31);
    private static final int LINE = Color.argb(28, 255, 255, 255);
    private static final int ACCENT = Color.rgb(157, 255, 59);
    private static final int TEXT = Color.rgb(245, 246, 248);
    private static final int MUTED = Color.rgb(117, 123, 134);

    private enum Action { PREPARE, START, CANCEL, STATUS }
    private enum Scope { ALL, PC, CLASSICS }

    private final Activity host;
    private final BridgeClient bridge;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = () -> send(Action.STATUS, false);
    private AlertDialog dialog;
    private BridgeClient.CompanionSwitchSession session;
    private Game selected;
    private String operationId = "";
    private State state;
    private long pollUntil;
    private boolean requesting, suspended, closed;

    public CompanionSwitchDialog(Activity host, BridgeClient bridge) {
        this.host = host;
        this.bridge = bridge;
    }

    public void show(List<Game> games) {
        show(games, true);
    }

    public void show(List<Game> games, boolean pcOnline) {
        showInternal(null, games, pcOnline);
    }

    public void showForGame(Game target, List<Game> games, boolean pcOnline) {
        showInternal(target, games, pcOnline);
    }

    private void showInternal(Game preselected, List<Game> games, boolean pcOnline) {
        if (closed || dialog != null) return;
        if (requesting && selected != null) {
            showProgress("Aguardando resposta do computador…");
            return;
        }
        if (session != null && !operationId.isEmpty()) {
            showProgress("Consultando o computador…");
            send(Action.STATUS, false);
            return;
        }

        if (!bridge.isConfigured() || !pcOnline) {
            showMessage(bridge.isConfigured()
                    ? "Computador desconectado. Conecte este celular ao Brum Classics na mesma rede local para iniciar ou trocar jogos."
                    : "Conecte este celular ao computador em Perfil antes de iniciar jogos pelo Companion.");
            if (bridge.isConfigured()) bridge.fetchSnapshot();
            return;
        }

        BridgeClient.CompanionSwitchSession pairedSession = bridge.companionSwitchSession();
        if (pairedSession == null) {
            showMessage("Sincronize a biblioteca do computador. Se a troca continuar indisponível, atualize o Brum Classics no PC.");
            bridge.fetchSnapshot();
            return;
        }
        if (preselected != null) {
            if (!preselected.installed) {
                showMessage("Este jogo não foi encontrado instalado na biblioteca do computador pareado.");
                return;
            }
            session = pairedSession;
            selected = preselected;
            state = null;
            showProgress("Verificando disponibilidade no computador…");
            send(Action.PREPARE, false);
            return;
        }
        List<Game> choices = CompanionSwitchProtocol.filterSelectableGames(games);
        if (choices.isEmpty()) {
            boolean hasAnyGames = games != null && !games.isEmpty();
            showMessage(hasAnyGames
                    ? "Nenhum jogo instalado no computador para iniciar pelo Companion. Instale um jogo no PC e sincronize a biblioteca."
                    : "Nenhum jogo instalado recebido do computador. Sincronize a biblioteca e tente novamente.");
            bridge.fetchSnapshot();
            return;
        }

        LinearLayout content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(BG);
        int inset = dp(14);
        content.setPadding(inset, dp(10), inset, dp(8));

        EditText search = new EditText(host);
        search.setSingleLine(true);
        search.setHint("Buscar jogo instalado no PC...");
        search.setHintTextColor(MUTED);
        search.setTextColor(TEXT);
        search.setTextSize(13);
        search.setPadding(dp(12), dp(10), dp(12), dp(10));
        search.setBackground(box(SURFACE, 10, LINE));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, -2);
        searchLp.setMargins(0, 0, 0, dp(10));
        content.addView(search, searchLp);

        final Scope[] activeScope = {Scope.ALL};
        HorizontalScrollView chipScroll = new HorizontalScrollView(host);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(host);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chipScroll.addView(chips);
        Button[] scopeButtons = new Button[3];
        Scope[] scopeOrder = {Scope.ALL, Scope.PC, Scope.CLASSICS};
        String[] scopeLabels = {"TODOS", "JOGOS DE PC", "CLASSICS"};

        ListView list = new ListView(host);
        list.setDividerHeight(dp(6));
        list.setDivider(null);
        list.setBackgroundColor(BG);
        int height = host.getResources().getDisplayMetrics().heightPixels;
        content.addView(chipScroll, new LinearLayout.LayoutParams(-1, -2));
        ((LinearLayout.LayoutParams) chipScroll.getLayoutParams()).setMargins(0, 0, 0, dp(10));
        content.addView(list, new LinearLayout.LayoutParams(-1, Math.max(dp(240), height * 45 / 100)));
        TextView empty = new TextView(host);
        empty.setText("Nenhum jogo encontrado.");
        empty.setTextColor(MUTED);
        empty.setPadding(dp(8), dp(16), dp(8), dp(16));
        content.addView(empty);
        list.setEmptyView(empty);

        ArrayAdapter<GameChoice> rows = new ArrayAdapter<GameChoice>(host, 0) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                GameChoice item = getItem(position);
                LinearLayout row;
                ChoiceViewHolder holder;
                if (convertView instanceof LinearLayout && convertView.getTag() instanceof ChoiceViewHolder) {
                    row = (LinearLayout) convertView;
                    holder = (ChoiceViewHolder) row.getTag();
                } else {
                    row = new LinearLayout(host);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(12), dp(10), dp(12), dp(10));
                    row.setBackground(interactiveBox(SURFACE, 10, LINE));
                    UiMotion.attachPressScale(row, () -> UiMotion.areAnimationsEnabled(host));

                    LinearLayout info = new LinearLayout(host);
                    info.setOrientation(LinearLayout.VERTICAL);
                    TextView title = new TextView(host);
                    title.setTextColor(TEXT);
                    title.setTextSize(13);
                    title.setTypeface(Typeface.create("sans", Typeface.BOLD));
                    title.setMaxLines(1);
                    title.setEllipsize(TextUtils.TruncateAt.END);
                    info.addView(title);

                    TextView sub = new TextView(host);
                    sub.setTextSize(10);
                    info.addView(sub);
                    row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

                    TextView playPill = new TextView(host);
                    playPill.setText("▶");
                    playPill.setTextColor(ACCENT);
                    playPill.setTextSize(11);
                    playPill.setPadding(dp(10), dp(6), dp(10), dp(6));
                    playPill.setBackground(box(RAISED, 14, Color.TRANSPARENT));
                    row.addView(playPill);

                    holder = new ChoiceViewHolder(title, sub, playPill);
                    row.setTag(holder);
                }
                if (item == null) return row;

                holder.title.setText(item.game.title);
                boolean isClassic = "classic".equals(item.game.category);
                holder.sub.setText((isClassic ? "CLASSICS" : "PC") + " · " + item.game.platform.toUpperCase(Locale.ROOT));
                holder.sub.setTextColor(isClassic ? ACCENT : MUTED);
                return row;
            }
        };
        list.setAdapter(rows);

        Runnable applyFilter = () -> updateChoices(rows, choices, search.getText().toString(), activeScope[0]);
        Runnable refreshChips = () -> {
            for (int i = 0; i < scopeButtons.length; i++) {
                boolean selected = (activeScope[0] == scopeOrder[i]);
                Button cb = scopeButtons[i];
                cb.setTextColor(selected ? BG : TEXT);
                cb.setBackground(interactiveBox(selected ? ACCENT : SURFACE, 16, selected ? ACCENT : LINE));
            }
        };
        for (int i = 0; i < scopeOrder.length; i++) {
            final int idx = i;
            Button chip = new Button(host);
            chip.setText(scopeLabels[i]);
            chip.setTextSize(10);
            chip.setAllCaps(true);
            chip.setTypeface(Typeface.create("sans", Typeface.BOLD));
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setMinHeight(0); chip.setMinimumHeight(0);
            chip.setStateListAnimator(null);
            UiMotion.attachPressScale(chip, () -> UiMotion.areAnimationsEnabled(host));
            chip.setOnClickListener(v -> {
                activeScope[0] = scopeOrder[idx];
                refreshChips.run();
                applyFilter.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(0, 0, dp(8), 0);
            chips.addView(chip, lp);
            scopeButtons[i] = chip;
        }
        refreshChips.run();
        applyFilter.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                applyFilter.run();
            }
            @Override public void afterTextChanged(Editable value) {}
        });

        AlertDialog picker = new AlertDialog.Builder(host).setTitle("Biblioteca do computador")
            .setView(content).setNegativeButton("VOLTAR", null).create();
        present(picker);
        picker.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        list.setOnItemClickListener((parent, view, position, id) -> {
            GameChoice choice = rows.getItem(position);
            if (choice == null) return;
            picker.dismiss();
            session = pairedSession;
            selected = choice.game;
            state = null;
            showProgress("Verificando disponibilidade no computador…");
            send(Action.PREPARE, false);
        });
    }

    private static void updateChoices(ArrayAdapter<GameChoice> rows, List<Game> games, String query, Scope scope) {
        String filter = query.trim().toLowerCase(Locale.ROOT);
        List<GameChoice> visible = new ArrayList<>();
        for (Game game : games) {
            boolean isClassic = "classic".equals(game.category);
            if (scope == Scope.PC && isClassic) continue;
            if (scope == Scope.CLASSICS && !isClassic) continue;
            if (game.title.toLowerCase(Locale.ROOT).contains(filter)) visible.add(new GameChoice(game));
        }
        rows.setNotifyOnChange(false);
        rows.clear();
        rows.addAll(visible);
        rows.notifyDataSetChanged();
    }

    private Drawable interactiveBox(int fill, int radiusDp, int strokeColor) {
        int ripple = fill == ACCENT ? Color.argb(65, 9, 10, 12) : Color.argb(48, 157, 255, 59);
        return UiMotion.interactiveBackground(host, fill, radiusDp, strokeColor, 1, ripple);
    }

    private GradientDrawable box(int fill, int radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private int dp(int value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }

    private static final class ChoiceViewHolder {
        final TextView title;
        final TextView sub;
        final TextView playPill;

        ChoiceViewHolder(TextView title, TextView sub, TextView playPill) {
            this.title = title;
            this.sub = sub;
            this.playPill = playPill;
        }
    }

    private static final class GameChoice {
        final Game game;
        GameChoice(Game game) { this.game = game; }
        @Override public String toString() {
            return game.title + "  ·  " + ("classic".equals(game.category) ? "CLASSICS" : game.platform);
        }
    }

    private void showMessage(String message) {
        present(new AlertDialog.Builder(host).setTitle("Jogar no computador").setMessage(message)
            .setNegativeButton("VOLTAR", null).create());
    }

    private void showProgress(String message) {
        AlertDialog progress = new AlertDialog.Builder(host).setTitle(selected.title).setMessage(message)
            .setNegativeButton("VOLTAR", null).setNeutralButton("MINIMIZAR", null)
            .setPositiveButton("JOGAR", null).create();
        progress.setCancelable(false);
        present(progress);
        button(AlertDialog.BUTTON_POSITIVE, null, null);
        button(AlertDialog.BUTTON_NEGATIVE, null, null);
    }

    private void present(AlertDialog next) {
        dialog = next;
        next.setOnDismissListener(ignored -> {
            if (dialog == next) {
                dialog = null;
                handler.removeCallbacks(poll);
            }
        });
        UiMotion.showStyled(next, host);
    }

    private void send(Action action, boolean confirmed) {
        if (closed || requesting || session == null || dialog == null || suspended) return;
        requesting = true;
        handler.removeCallbacks(poll);
        button(AlertDialog.BUTTON_POSITIVE, null, null);
        button(AlertDialog.BUTTON_NEGATIVE, null, null);
        BridgeClient.CompanionSwitchCallback callback = new BridgeClient.CompanionSwitchCallback() {
            @Override public void onResult(BridgeClient.CompanionSwitchReply reply) {
                requesting = false;
                if (closed) return;
                if (!reply.operationId.isEmpty()) operationId = reply.operationId;
                state = reply.state;
                if (state.launchConfirmed || state == State.CANCELLED) bridge.fetchSnapshot();
                render(reply);
            }
            @Override public void onError(String message) {
                requesting = false;
                if (closed || dialog == null) return;
                if (operationId.isEmpty()) {
                    dialog.setMessage(message);
                    button(AlertDialog.BUTTON_POSITIVE, "TENTAR DE NOVO", () -> send(Action.PREPARE, false));
                } else {
                    dialog.setMessage(message + "\n\nConsulte o estado no computador antes de uma nova tentativa.");
                    button(AlertDialog.BUTTON_POSITIVE, "VERIFICAR", () -> send(Action.STATUS, false));
                }
            }
        };
        switch (action) {
            case PREPARE: session.prepare(selected.id, callback); break;
            case START:
                pollUntil = SystemClock.elapsedRealtime() + OBSERVE_FOR_MS;
                session.start(operationId, confirmed, callback); break;
            case CANCEL: session.cancel(operationId, callback); break;
            case STATUS: session.status(operationId, callback); break;
        }
    }

    private void render(BridgeClient.CompanionSwitchReply reply) {
        boolean terminal = !state.canStart && !state.shouldPoll;
        if (terminal) operationId = "";
        if (dialog == null) return;

        String message = reply.message.isEmpty() ? "Estado recebido do computador." : reply.message;
        if (state == State.CONFIRMATION_REQUIRED && !reply.sourceTitle.isEmpty()) {
            message = "Jogo em execução · " + reply.sourceTitle + "\n\n" + message;
        }
        dialog.setMessage(message);

        if (state.canStart) {
            boolean confirm = CompanionSwitchProtocol.requiresExplicitConfirmation(state);
            button(AlertDialog.BUTTON_POSITIVE, confirm ? "CONFIRMAR TROCA" : "JOGAR",
                () -> send(Action.START, confirm));
        }
        if (state.canCancel) {
            button(AlertDialog.BUTTON_NEGATIVE, "CANCELAR TROCA", () -> send(Action.CANCEL, false));
        }
        button(AlertDialog.BUTTON_NEUTRAL, terminal ? "FECHAR" : "MINIMIZAR", () -> dialog.dismiss());

        if (state == State.MANUAL_CLOSE_REQUIRED || state == State.EXPIRED || state == State.SESSION_CHANGED) {
            button(AlertDialog.BUTTON_POSITIVE, "TENTAR DE NOVO", () -> send(Action.PREPARE, false));
        }
        if (state.shouldPoll) {
            if (SystemClock.elapsedRealtime() >= pollUntil) {
                dialog.setMessage(message + "\n\nO acompanhamento automático terminou. Você ainda pode consultar o estado.");
                button(AlertDialog.BUTTON_POSITIVE, "VERIFICAR", () -> send(Action.STATUS, false));
            } else if (!suspended) {
                handler.postDelayed(poll, POLL_DELAY_MS);
            }
        }
    }

    private void button(int id, String label, Runnable action) {
        Button button = dialog.getButton(id);
        if (label == null) {
            button.setVisibility(View.GONE);
            return;
        }
        button.setVisibility(View.VISIBLE);
        button.setText(label);
        button.setOnClickListener(v -> action.run());
    }

    public void pause() {
        suspended = true;
        handler.removeCallbacks(poll);
    }

    public void resume() {
        suspended = false;
        if (dialog != null && state != null && state.shouldPoll) {
            handler.removeCallbacks(poll);
            handler.postDelayed(poll, POLL_DELAY_MS);
        }
    }

    public void close() {
        closed = true;
        handler.removeCallbacks(poll);
        if (dialog != null) dialog.dismiss();
    }
}
