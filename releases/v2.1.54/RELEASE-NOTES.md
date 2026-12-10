# BRUMCLASSICS OFICIAL 2.1.54 — Experiência de Console, Otimizações e Consolidação Desktop

- **Otimização de emulação (Wii U, PS2, GameCube e Host compartilhado):**
  - Redução drástica no tempo de inicialização e maior estabilidade de frame pacing no **Wii U** (`Cemu 2.6` com Triple Buffering Vulkan, barreiras precisas e guarda de título leve), **PlayStation 2** (`play_libretro.dll` + detecção automática de `pcsx2_libretro.dll` quando houver BIOS legítima fornecida pelo usuário) e **Nintendo GameCube** (`dolphin_libretro.dll` com `Sync (UberShaders)` + `WaitForShaders`, eliminando travamentos no encerramento e cortes no áudio adaptativo).
- **Menu Rápido universal durante a jogabilidade:**
  - Ativação pelo botão central **Home / Guide** em controles **Xbox**, **PlayStation** (DualShock 4 / DualSense USB e Bluetooth), **Nintendo** (Switch Pro / Joy-Con) e atalho alternativo configurável na aba *Controles*.
  - Volume do jogo independente do mixer do Windows (PCM no Libretro e sessão Core Audio no Wii U), captura de tela limpa pelo controle sem o overlay visível (salva por jogo e data/hora) e saída segura preservando saves.
- **Modo Secreto de Console em tela cheia:** ativável pelo controle no launcher principal sem alterar a interface padrão nem as configurações existentes, com carrossel em tela cheia e retorno com foco restaurado após sair do jogo.
- **Consolidação Desktop integrada:** Pokédex Universal Gen 1–7 em design Kanto (809 espécies), instalador **Brum Classics Plus Installer** (iOS/Android), endurecimento do **RetroAchievements** (`rcheevos`) e **Intro V8** original preservada.

Atualize por **Verificar atualizações** no Launcher ou pelo executável **BRUMCLASSICS-OFICIAL.exe** desta publicação. Consulte `SHA256SUMS.txt` para conferir o arquivo.
