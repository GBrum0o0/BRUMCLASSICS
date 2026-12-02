BRUM CLASSICS MÓVEL iOS 0.45.0 — build 78

- **Promoção completa de 9 núcleos `arm64` no BRUM Core iOS (totalizando 18 núcleos / 24 sistemas na build padrão sem JIT):**
  - **Nintendo 64 (`n64`):** `Mupen64Plus-Next` (`12edd2c7`) com `cached_interpreter`, GLideN64/HLE e stick analógico virtual.
  - **PlayStation 1 (`psx`):** `Beetle PSX` (`5ec9909f`) com suporte a múltiplos discos (`.cue`/`.chd`/`.m3u`) e BIOS do usuário (`scph5500/5501/5502.bin`).
  - **Sega Saturn (`saturn`):** `Beetle Saturn` (`65f05fa6`) com BIOS do usuário (`sega_101.bin` / `mpr-17933.bin`).
  - **Mega Drive (`md`), Sega CD (`segacd`) e Sega 32X (`32x`):** `BlastEm` (`1e0de94d`, GPL-3.0+) com mapeamento de 6 botões e BIOS do usuário para CD/32X.
  - **Dreamcast (`dreamcast`):** `Flycast` (`59ed35a7`) compilado com `-DTARGET_NO_REC=1` e patch iOS sem JIT, triggers analógicos LT/RT e BIOS opcional em `dc_boot.bin`/`dc_flash.bin`.
  - **Atari 2600 (`atari2600`):** `Stella 2014` (`7d1361e4`).
  - **Arcade (`arcade`):** `MAME 2016` (`ae07c2f8`) com mapa de 6 botões Arcade.
  - **Nintendo 3DS (`3ds`):** `Azahar (Software)` (`9e6f523a`) sem JIT e layout superior/inferior com toque; conteúdo criptografado requer `aes_keys.txt`/`seeddb.bin` fornecidos pelo usuário.
  - **GameCube (`gamecube`):** `Dolphin` (`4d23cf15`) com Cached Interpreter sem DSP JIT, assets `Sys` empacotados, paridade anti-ghosting (`dolphin_efb_scaled_copy` + `dolphin_disable_copy_filter`) e correção do parâmetro inteiro `dolphin_efb_scale`.
- **Hardening gráfico iOS:** superfície OpenGL ES (`_hardwareSurfaceSize`) ampliável dinamicamente para resoluções internas maiores (até 4096 px sujeitos a `GL_MAX_TEXTURE_SIZE`), `citra_resolution_factor` ajustado ao formato numérico esperado pelo Azahar e perfis N64/Dreamcast classificados como `heavy` no modo Automático para priorizar estabilidade sem JIT.

Observação honesta: núcleos pesados executando por interpretador sem JIT (especialmente GameCube, 3DS, Dreamcast, Saturn e N64) podem apresentar variação de FPS dependendo do jogo e do modelo de iPhone; ROMs, BIOS e saves continuam exclusivamente sob responsabilidade do usuário e preservados entre atualizações.
