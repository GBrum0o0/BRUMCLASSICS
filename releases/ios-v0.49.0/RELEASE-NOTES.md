# BRUMCLASSICS+ iOS 0.49.0 — build 84

- **Assistente Tucho no iPhone (`Tucho.swift` + `BrumMascotAtlas`):**
  - Acesso direto na tela inicial (`TuchoHomeAccess`) abaixo da saudação, com sprite animado em pixel art (`156×392`, 14 poses) respeitando `accessibilityReduceMotion`, visibilidade na tela e modo silencioso.
  - Reações em tempo real aos eventos do aplicativo (conexão com o computador, sincronização concluída, conquistas desbloqueadas e descobertas na Pokédex Universal, conflitos de notas e atualizações disponíveis).
  - Painel `TuchoPanel` com busca unificada de jogos do computador e clássicos locais no iPhone, além de atalhos diretos para Biblioteca, Gaming Mode, Companion, Configurações, Perfil e Diagnóstico.
  - Preferências em **Ajustes** (`TuchoPreferencesSection`): escolha de presença (*Visível no Início*, *Oculto*, *Desativado*), alternância para silenciar reações e acesso direto quando oculto.
- **Preservação do menu rápido e do BRUMCOMPANION:**
  - Mantém integralmente a correção `0.48.1` do menu rápido em partida no `BrumLibretroEngine` (sem sondar `self.capabilities` nem `_core.serializeSize()` ao abrir o menu, com identificador de acessibilidade `brum-core-quick-menu` e habilitação de slots condicionada a `_sessionFrames > 0`).
  - Mantém integralmente o redesign `0.48.2` do **BRUMCOMPANION** como segunda tela de console, incluindo pílula de status da ponte, hero cinematográfico, dock de sofá, telemetria 2×2, caderno tático em abas e faixa de **BRUMMOMENTS**.
- **Núcleos integrados:** reutilização verificada por SHA-256 e assinatura Mach-O dos 18 núcleos oficiais preservados sem alteração de receitas desde `7741a542dd5e8d0f6e38e0fe8d422353b12ea01a`.
