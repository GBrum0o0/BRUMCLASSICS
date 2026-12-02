# BRUMCLASSICS OFICIAL 2.1.52 — Anti-Ghosting em Alta Resolução, Conexão Móvel Rápida e Sessão Persistente no iOS Bridge

- **Correção de ghosting ao aumentar a resolução interna:**
  - **PSP (`ppsspp_libretro.dll`):** nova opção `ppsspp_lower_resolution_for_effects` integrada ao perfil gráfico (padrão `Automático`: ativo em `Balanceado` acima de `1x` e `Desativado` em `1x`/Original), com seletor próprio na interface para evitar efeito duplo em bloom/pós-processamento ao jogar em alta resolução.
  - **Host OpenGL (`brum-core-pc.exe`):** redução de halo e contorno duplo nos filtros **CAS**, **FXAA** e **FXAA + CAS** (`±3.0` texels, limiar ajustado e combinação preservando a borda original), além de alinhamento exato de meio texel no modo **Sharp Bilinear**.
  - **GameCube / Wii (`dolphin_libretro.dll`):** aplicação automática de `dolphin_efb_scaled_copy` e `dolphin_disable_copy_filter` quando o multiplicador interno é maior que `1x`.
- **Conexão mais rápida com o BRUMCLASSICS+ (iPhone):**
  - Priorização automática das interfaces de rede LAN físicas no QR Code e descoberta, penalizando adaptadores virtuais (VirtualBox `192.168.56.*`, CGNAT/Tailscale e túneis).
  - `TCP_NODELAY` nas conexões HTTP e WebSocket, compartilhamento da consulta da biblioteca com `getExperience()`, cache curto serializado (`1500 ms`, invalidado em `broadcast()`) e suporte a `ETag` / `If-None-Match` (`304 Not Modified`).
- **Brum iOS Bridge — Persistência segura da conta Apple:**
  - Sessão Apple (`spd` / `adsid` / `AppToken`) e identidade virtual Anisette (`ANISETTE_STATE_KEY`) agora ficam salvas localmente por perfil usando criptografia **Windows DPAPI** (`safeStorage` em `session.enc` / `anisette.enc`, sem senha em texto claro), sobrevivendo a reinícios e atualizações sem exigir "Permitir" e código 2FA toda vez.
  - Restauração automática em segundo plano com refresh silencioso quando possível, troca de perfil sem apagar sessões salvas (`detachSession`), limpeza completa de `.enc` + `.bak` no logout explícito/expiração, preservação offline em falhas transitórias de rede (`NETWORK_UNAVAILABLE`) e timeout resiliente priorizando USB na detecção de aparelhos (`devices`).
- **Validação registrada (Windows PC):**
  - `npm run verify:runtime` (`3047` arquivos, `33` sistemas, `x64`), `npm run build:core-pc` (`murb-video-tests`, `murb-input-tests` e `pokedex-tests` 154 verificações), `npm run build:ios-bridge` (Cargo tests + `386` licenças conferidas), `npm run build:official` e `npm run check:ios-bridge` (`71/71`) aprovados.
  - Suíte Node direcionada (`151/151` testes ativos aprovados; `node --check` em todos os módulos alterados) e captura visual 4x em *Chains of Olympus* (`UCUS98653`), *Ghost of Sparta* (`UCUS98737`) e *Dante's Inferno* (`ULUS10469`) validados ao vivo.
- **Compatibilidade:** acompanha o **BRUMCLASSICS+ iOS 0.44.0 (build 77)**.

Atualize pelo botão **Verificar** no Launcher ou pelo executável oficial desta release (`BRUMCLASSICS-OFICIAL.exe`, conferido em `SHA256SUMS.txt`). Jogos, ROMs, BIOS, configurações, sessões e saves pessoais permanecem preservados.
