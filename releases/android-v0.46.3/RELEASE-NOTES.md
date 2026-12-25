# BRUMCLASSICS+ Android v0.46.3

Atualização geral de animações, transições, feedback tátil/foco para controles físicos e fluidez de renderização.

## Novidades e Melhorias

- **Feedback tátil e foco de controle (`UiMotion`, `MainActivity`, `IntegratedEmulatorActivity`)**: `RippleDrawable`, `StateListDrawable`, micro-escala ao toque e destaque visível com borda neon `ACCENT` para navegação por D-Pad/controle físico nos cards e botões virtuais do emulador, além de retorno visual suavizado em `VirtualAnalogView`.
- **Desempenho gráfico (`BrumCoreView`, `CoverView`, `TuchoAssistant`)**: filtros `crt_scanlines` e `lcd_grid` via `BitmapShader` 4×4 sem alocações/drawLines por quadro, `CoverView` zero-alloc com crossfade ao carregar capa, decodificação assíncrona em background do Tucho e correção do ciclo de piscada.
- **Navegação sem flash e listas fluidas (`MainActivity`, `CompanionSwitchDialog`)**: crossfade entre telas com preservação de `scrollY`, debounce nas buscas, `ViewHolder` real em listas/grades, `TransitionManager` nas abas do Companion/telemetria/MYbrumCONTROL e cancelamento limpo de callbacks pendentes em `onPause`/`onDestroy`.
- **Efeitos de assinatura (`QrScannerActivity`, `BrumAchievementOverlay`, Pokédex)**: feixe animado na câmera, anel no toque para focar e pulso de confirmação no QR Scanner; fechamento 3D simétrico e crossfade no visor LCD da Pokédex; barra de duração, micro-escala e destaque Shiny em conquistas; diálogos unificados no tema escuro.

## Continuidade de Assinatura e Dados

- Mantida a chave oficial de lançamento (SHA-256 `5c29755134da98b270d6f631cc7136373c9c8d088b5bc85fd356654b9f394813`), preservando atualização direta sobre as versões anteriores (`0.45.0+`, `0.46.0`, `0.46.1`, `0.46.2`), saves, perfis e configurações locais.
