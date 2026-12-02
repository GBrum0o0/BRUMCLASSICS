BRUM CLASSICS MÓVEL iOS 0.46.0 — build 79

- **Identificação automática no RetroAchievements (sem ID manual):**
  - Integração direta da bridge `BrumRetroAchievementsHashBridge` usando `rc_hash` oficial do `rcheevos` para calcular o hash da ROM localmente e consultar `dorequest.php?r=gameid&m=<hash>` automaticamente ao abrir os detalhes do jogo ou sincronizar.
  - Sincronização bidirecional com o runtime do `BRUM Core`: quando uma partida identifica o jogo e/ou confirma um desbloqueio em tempo real, o ID e o progresso são gravados automaticamente na ficha do jogo no iPhone.
  - Entrada manual de Game ID recolhida em seção avançada opcional (`Ajuste manual do ID`), preservando flexibilidade para subconjuntos ou versões especiais.
- **Popups de conquista com o design customizado BRUM (`BrumAchievementOverlay`):**
  - Alinhamento visual fiel tanto no overlay UIKit sobre o emulador quanto no overlay SwiftUI do aplicativo (gradiente escuro diagonal, borda e ponto luminoso em verde neon `#9dff3b`, badge `60×60` com brilho radial e pílula de pontos à direita).
  - Correção de AutoLayout (`height >= 86`, eliminação de espaçador ambíguo), elevação garantida (`zPosition = 1000`) acima das camadas OpenGL/controles e animação de entrada/saída no estilo do desktop.
  - Botão `Testar popup de conquista (design BRUM)` adicionado em `Perfil → RetroAchievements` e `Configurações → CLASSICS`.
- **Confiabilidade da sessão RetroAchievements no runtime:**
  - Configuração de mapa de memória (`rc_libretro_memory_init`) movida com segurança para a thread principal do emulador (`runFrame`), atualizando automaticamente quando núcleos registram mapas de memória tardiamente (`SET_MEMORY_MAPS`).
  - Mapeamento corrigido para Atari 2600 (`atari2600` -> console ID `25`) e GameCube (`gamecube` -> console ID `16`).
  - Status claro de sessão (incluindo toast inicial `RETROACHIEVEMENTS · X/Y CONQUISTAS`, exibição no menu rápido e aviso explícito caso o usuário tenha apenas a Web API Key salva sem login com senha para popups em tempo real).
  - Suporte completo de progresso via token de sessão (`r=patch` + `r=unlocks`) mesmo sem Web API Key configurada.
