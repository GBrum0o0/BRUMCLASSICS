# BRUMCLASSICS+ Android v0.46.4

Correções de segurança de credenciais, interface do BRUMCOMPANION, Pacote Gráfico, Pokédex Universal, navegação de retorno e conformidade de licenças.

## Correções e Melhorias

- **Segurança da ponte PC (`BridgeClient`, `MobileUpdateManager`, `PspSaveSyncClient`, `SecureSecretStore`)**: o `token` Bearer da ponte PC agora é armazenado e lido cifrado no Android Keystore (`SecureSecretStore`, chave `"bridge_bearer_token"`), com migração transparente de instalações já pareadas que tinham `"token"` em `SharedPreferences("brum_bridge")`.
- **BRUMCOMPANION (`MainActivity`)**: o painel expansível `HUD ▼` (`performancePanel`) agora é exibido logo abaixo do `stageCard` e funciona igualmente nas 3 abas (`CONTROLE`, `CADERNO` e `MOMENTS`).
- **Pacote Gráfico (`IntegratedEmulatorActivity`, `MainActivity`)**: `SCALE_STRETCH` / `preserveAspectRatio` agora preenche a tela mesmo quando `default_fill_display` está desligado; no diálogo gráfico, trocar `sysSpinner` carrega o `SystemOverride` salvo do sistema e editar spinners manuais alterna o perfil automaticamente para `Personalizada`.
- **Banner in-game (`IntegratedEmulatorActivity`)**: `statusBanner` passa a atualizar visibilidade (`View.VISIBLE` / `View.GONE`) sempre que recebe avisos de RetroAchievements ou falta de `aes_keys.txt` no 3DS.
- **UI, Pokédex, navegação, updates e ciclo de vida (`MainActivity`, `MobileUpdateManager`, `TuchoAssistant`, `KantoPokedexUiHelper`)**:
  - Toggle `NOTIFICAÇÕES OFFLINE` ocultado em Configurações quando `!MobileUiRules.SHOW_NOTIFICATION_CENTER`.
  - Resumo dos 19 núcleos corrigido (`GameCube` em vez de `GameCube/Wii`), textos obsoletos atualizados em `showClassics`/`showClassicDetails` e correção de `REAUTORIZAR PASTA DE LOGS`.
  - Contadores `NORMAIS` e `✦ SHINIES` do cabeçalho e rodapé da Pokédex Kanto atualizados ao trocar região via `◀ REG` / `REG ▶`.
  - Consulta de releases do GitHub ampliada para `releases?per_page=100`.
  - Retorno `Voltar` corrigido para `BRUMMOMENTS` (Perfil vs Companion), `B-CARD` (Perfil vs Início / Detalhes) e `Conquistas → LocalClassic` (retorno direto a `achievements` restaurando orientação).
  - Diálogo `Licenças de terceiros` lista dinamicamente todos os arquivos empacotados em `assets/core-licenses/`.
  - `TuchoAssistant.shutdown()` adicionado e invocado em `MainActivity.onDestroy()`.

## Continuidade de Assinatura e Dados

- Mantida a chave oficial de lançamento (SHA-256 `5c29755134da98b270d6f631cc7136373c9c8d088b5bc85fd356654b9f394813`), preservando atualização direta sobre as versões anteriores (`0.45.0+`, `0.46.x`), pareamentos existentes (via migração transparente de token), saves, perfis e configurações locais.
