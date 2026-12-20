# BRUMCLASSICS+ iOS 0.48.1 — build 82

- **Correção de estabilidade ao abrir o menu rápido pela logo no Gaming Mode:**
  - `showBrumQuickMenu` deixa de invocar `self.capabilities` (`_core.serializeSize()`) antes de pausar o emulador e sem um `EAGLContext` ativo ligado.
  - `presentPausedController:` deixa de sobrescrever `presentationController.delegate` em `UIAlertController` e passa a reconhecer apresentações hospedadas pelo container do `.fullScreenCover` do SwiftUI (`controller.presentingViewController == nil` apenas em falha real), evitando retomar o loop de frames enquanto o menu ainda está aberto.
  - `continueMenuAfterDismissal:` e ancoragem do popover (`configurePopoverAnchorForController:`) usam o controlador atualmente apresentado (`activePresentedController`) e a âncora `_brumMenuButton` com limites válidos.
  - `capabilities`, `saveStateAtSlot:`, `loadStateAtSlot:`, `restoreSaveRAM` e `persistSaveRAM` vinculam/restauram `_hardwareContext` quando aplicável, validam ponteiros de memória/estado e blindam strings do manifesto contra valores nulos.
- **Núcleos integrados:** reutilização verificada por SHA-256 e assinatura Mach-O dos 18 núcleos oficiais preservados sem alteração de receitas desde `7741a542dd5e8d0f6e38e0fe8d422353b12ea01a`.
