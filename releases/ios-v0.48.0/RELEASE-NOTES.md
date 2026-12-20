# BRUMCLASSICS+ iOS 0.48.0 — build 81

- **Companion (`A5`/`A6`):** seleção de jogos instalados do PC pelo celular com troca bidirecional segura e suporte condicional ao mini trackpad e teclado remoto em sessão pareada via TLS.
- **Comunicação PC ↔ iPhone (`B1`/`B2`):** timeout de 20 s, guarda contra limpeza indevida em cache vazio, ETag persistido entre sessões, tratamento explícito de HTTP `423 PROFILE_LOCKED`, remoção de nomes internos de backend nos cards comuns do Gaming Mode e preservação das notificações ocultas.
- **Brum Cloud (`D3`/`D4`):** integridade MD5/SHA-256 nos downloads do Drive, botão **Liberar espaço local** preservando saves/catálogo, encaminhamento para **"Jogar no computador (Companion)"** em consoles incompatíveis no iPhone, fila offline exclusiva para `.srm` (`NativeAutoSaveQueue`) e pull automático seguro quando o emulador está ocioso no evento LAN `save_synced`.
- **Núcleos integrados:** reutilização verificada por SHA-256 e assinatura Mach-O dos 18 núcleos oficiais preservados sem alteração de receitas desde `7741a542dd5e8d0f6e38e0fe8d422353b12ea01a`.
