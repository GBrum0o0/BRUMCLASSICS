package com.brumclassics.mobile.ui;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class CompanionTrackpadProtocol {
    public static final int MOVE_CLAMP = 256;
    public static final int SCROLL_CLAMP = 600;
    public static final int MAX_TEXT_CODEPOINTS = 256;
    public static final String SECURITY_NOTICE = "Nunca use em telas UAC ou senha do Windows";

    public static final Set<String> ALLOWED_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "enter", "escape", "backspace", "tab", "up", "down", "left", "right", "space"
    )));

    private CompanionTrackpadProtocol() {}

    public static int clampMoveDelta(float raw) {
        if (Float.isNaN(raw) || Float.isInfinite(raw)) return 0;
        int rounded = Math.round(raw);
        if (rounded > MOVE_CLAMP) return MOVE_CLAMP;
        if (rounded < -MOVE_CLAMP) return -MOVE_CLAMP;
        return rounded;
    }

    public static int clampScrollDelta(int raw) {
        if (raw > SCROLL_CLAMP) return SCROLL_CLAMP;
        if (raw < -SCROLL_CLAMP) return -SCROLL_CLAMP;
        return raw;
    }

    public static boolean isAllowedKey(String key) {
        return key != null && ALLOWED_KEYS.contains(key);
    }

    public static String truncateToMaxCodepoints(String input) {
        if (input == null || input.isEmpty()) return "";
        int count = 0;
        int index = 0;
        int len = input.length();
        while (index < len && count < MAX_TEXT_CODEPOINTS) {
            int cp = input.codePointAt(index);
            if (cp == 0) break;
            index += Character.charCount(cp);
            count++;
        }
        return input.substring(0, index);
    }

    public static String errorMessageForCode(String code) {
        if (code == null || code.isEmpty()) return "Não foi possível enviar o comando.";
        switch (code) {
            case "REMOTE_INPUT_DISABLED":
                return "Controle remoto desativado no computador. Ative em Configurações → MÓVEL.";
            case "INPUT_BLOCKED_ELEVATED_WINDOW":
                return "Janela elevada ativa no PC — entrada bloqueada pelo Windows (UIPI).";
            case "SECURE_DESKTOP_ACTIVE":
                return "Tela protegida ou bloqueio do Windows ativo — entrada bloqueada.";
            case "PROFILE_LOCKED":
                return "Desbloqueie o perfil ativo no computador para continuar.";
            case "LAN_ORIGIN_REQUIRED":
                return "Disponível apenas na mesma rede local (LAN).";
            case "SECURE_TRANSPORT_REQUIRED":
                return "Conexão TLS obrigatória.";
            case "RATE_LIMITED":
                return "Muitos comandos em sequência; aguarde um instante.";
            case "INVALID_OP":
                return "Operação recusada pelo controle remoto.";
            case "UNREACHABLE":
                return "Computador inacessível na rede local.";
            default:
                return "Falha ao enviar entrada remota (" + code + ").";
        }
    }
}
