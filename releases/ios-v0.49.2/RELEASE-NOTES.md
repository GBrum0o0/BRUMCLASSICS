# BRUMCLASSICS+ iOS v0.49.2 (Build 86)

Atualização geral de fluidez, efeitos visuais, microinterações, feedback tátil (`AppHaptics`), suspensão de interface durante gameplay e acessibilidade (`accessibilityReduceMotion`).

## Novidades e Melhorias

- **Design system tátil & Haptics (`Theme`, `CoverView`)**: novos estilos `BrumPressButtonStyle` e `BrumCardButtonStyle` em cards/chips/tiles e geradores preparados em `AppHaptics` conectados a abas, filtros, favoritos, Tucho, B-Card, Trackpad e conquistas/Shiny.
- **Navegação principal & Reveal (`BRUMCLASSICSMobileApp`)**: preservação de estado e rolagem nas abas principais, indicador deslizante com `matchedGeometryEffect` na `GamingTabBar` e reveal de abertura discreto.
- **Companion v2 & Gaming Mode (`CompanionView`, `GamingModeView`, `GamingModeComponents`)**: abas, filtros e contadores numéricos animados (`.contentTransition(.numericText())`), crossfade no Hero e capas, backdrop dinâmico em foco, consolidação do ticker de telemetria e cache de formatadores de data.
- **Menu Rápido pela Logo & Controles Virtuais (`BrumLibretroEngine`, `IntegratedEmulatorView`)**: novo `BrumQuickMenuViewController` com navegação interna única sem duplo flicker (preservando integralmente a correção `0.48.1`), fade animado em toasts e controles, movimento direto em `BrumVirtualStick` e haptic direcional em `BrumVirtualDPad`.
- **Desempenho em partida & Redução de movimento**: suspensão de atualizações não críticas de UI durante gameplay (`isGameplayActive`), pausa de animações fora de foco e paridade de `accessibilityReduceMotion` (incluindo `PokedexUniversalView` e `BCardView`).
