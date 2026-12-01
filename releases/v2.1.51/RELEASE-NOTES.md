# BRUMCLASSICS OFICIAL 2.1.51 — Melhorias Gráficas e Pacotes HD do PSP (Windows)

- **Melhorias gráficas reais no PSP (PC):**
  - Shaders OpenGL autorais **FXAA** e **FXAA + Nitidez adaptativa (CAS)** integrados ao host (`brum-core-pc.exe`).
  - Controle nativo do núcleo PPSSPP para **filtragem anisotrópica** (até `16x`), **escalonamento de texturas** (`Hybrid + Bicubic` 2x, `xBRZ`, `Hybrid`, `Bicubic`), **deposterização**, **recorte widescreen 16:9** (`ppsspp_cropto16x9`) e **splines/curvas** (`High`).
  - Preservação das preferências anteriores e restauração imediata para os gráficos originais (`1x`, `480x272`, sem substituição de texturas).
- **Gerenciador de pacotes de texturas HD importados pelo usuário:**
  - Leitura somente leitura do arquivo `PSP_GAME/PARAM.SFO` em imagens ISO e CSO para conferir `DISC_ID` e revisão do jogo sem alterar ROMs, saves ou BIOS.
  - Catálogo informativo de fontes oficiais dos autores **sem redistribuição de ativos protegidos por direitos autorais**.
  - Importação atômica de pacotes obtidos pelo usuário (pasta descompactada ou `.zip`, incluindo formatos PNG/KTX2/DDS/ZIM suportados no PC), com botões para ativar, desativar mantendo arquivos, remover e exibir confirmação real do carregamento pelo núcleo (`BRUM_CORE_VAR_APPLIED` e `BRUM_PSP_TEXTURE_PACK`).
- **Validação registrada (Windows PC):**
  - Capturas comparativas antes/depois, telemetria de frame e memória validadas no Windows em *Dante's Inferno* (`ULUS10469` v1.01, incluindo soak contínuo de 5 minutos a 59,57 FPS médios com áudio contínuo e prova visual de substituição de textura ao vivo), *God of War: Chains of Olympus* (`UCUS98653` v1.00) e *God of War: Ghost of Sparta* (`UCUS98737` v2.00).
  - Suíte Node direcionada (`62/62` testes aprovados), testes nativos C++ (`murb-video-tests`, `murb-input-tests` e `pokedex-tests`) e testes do `brum-ios-bridge` (`6/6` + `386` registros de licença conferidos) aprovados após a build final.
- **Compatibilidade:** acompanha o **BRUMCLASSICS+ iOS 0.43.0 (build 76)**.

Atualize pelo botão **Verificar** no Launcher ou pelo executável oficial desta release (`BRUMCLASSICS-OFICIAL.exe`, com hash conferido em `SHA256SUMS.txt`). Jogos, ROMs, BIOS, configurações e saves pessoais permanecem preservados.
