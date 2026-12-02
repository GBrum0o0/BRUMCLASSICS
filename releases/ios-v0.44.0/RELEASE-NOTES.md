BRUM CLASSICS MÓVEL iOS 0.44.0 — build 77

- **PSP Anti-ghosting (`PPSSPP 7b4ddb42` OpenGL ES):** opção nativa `ppsspp_lower_resolution_for_effects` (`g_Config.iBloomHack`) exposta no patch libretro do iOS e na interface de configurações gráficas (`Automático (Balanceado >1x)`, `Desativado`, `Seguro`, `Balanceado`, `Agressivo`), mantendo compatibilidade com JSON legado e padrão `Desativado` em `1x`/Original.
- **Conexão e reconexão rápidas com o PC:**
  - Persistência do último IP funcional por launcher pareado em `UserDefaults`.
  - Corrida paralela de `/v1/health` (Happy Eyeballs com TLS pinning protegido por `NSLock` e diferenciação entre falha de rede e divergência de certificado) eliminando esperas sequenciais em IPs inalcançáveis.
  - Abertura paralela do WebSocket e `refresh()`, liberação imediata do estado `.online` com pós-sincronização em segundo plano (cache offline, capas, Pokédex e gamepad remoto), deduplicação de eventos `"ready"` pela revisão, suporte a `ETag`/`304 Not Modified`, backoff progressivo (`0.5 s` → `4 s`), coalescência de boot (`restore`/`resume`) e `NWPathMonitor` para retomar ao mudar de Wi-Fi.

Use com o Launcher PC 2.1.52. ROMs, saves, BIOS e preferências existentes permanecem preservados.

Validação registrada: auditoria pública (`735` arquivos), validadores do projeto iOS (`45` arquivos Swift, `35/35` testes Python), compilação Xcode Release `arm64`, testes no Simulador iPhone (incluindo `GraphicsResolutionPackTests` e `MobileExperienceTests`), patch PPSSPP `7b4ddb42` e empacotamento `.ipa` aprovados no CI `macos-15` (runs `46798034242` e `46798034231`). A validação visual em jogo PSP no iPhone físico e o tempo real de reconexão em rede Wi-Fi local devem ser conferidos no aparelho após instalar este `.ipa`.
