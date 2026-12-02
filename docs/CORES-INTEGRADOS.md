# Política de núcleos integrados

O BRUM Core executa somente núcleos que atendem simultaneamente aos requisitos técnicos, jurídicos e de manutenção abaixo. Um sistema sem núcleo aprovado continua no RetroArch; ele não é apresentado como integrado antes de estar realmente pronto.

O código próprio do aplicativo móvel e do BRUM Core é GPL-3.0-or-later. O launcher de PC continua proprietário e não incorpora nem vincula estes núcleos. Consulte `MOBILE-LICENSING.md` para os limites de escopo e de marca.

## Requisitos obrigatórios

- licença compatível com a licença de distribuição do BRUMCLASSICS;
- texto integral da licença presente no repositório de origem e no aplicativo;
- origem pública, revisão fixada por commit e build reproduzível;
- binários arm64 válidos na plataforma alvo, sem download de código executável; iOS comum precisa de um caminho funcional sem JIT;
- API Libretro estável, vídeo, áudio, controles, save de bateria e serialização de estados;
- três slots rápidos separados do save normal;
- identidade pelo conteúdo da ROM e metadados com sistema, núcleo e versão;
- teste de abertura, encerramento, persistência, tela cheia, avanço rápido e controle físico;
- nenhuma ROM, BIOS ou conteúdo comercial no código, build ou testes públicos.

## Núcleos aprovados

### mGBA

- Sistemas: Game Boy, Game Boy Color e Game Boy Advance.
- Licença: MPL-2.0.
- Revisão: `7a12d6d4b9acb14c0ae62c9166b6a2f3d08007f6`.
- Android: `libmgba_libretro.so`.
- iOS: `mgba_libretro_ios.dylib`.

### SkyEmu

- Sistema: Nintendo DS.
- Licença: MIT.
- Revisão: `36771a16bfde7eb5c1c0315877b5e465e6f38858`.
- Android: `libskyemu_libretro.so`.
- iOS: `skyemu_libretro_ios.dylib`.

### Geolith

- Sistema: Neo Geo AES/MVS em cartuchos `.neo`.
- Licença: BSD-3-Clause.
- Revisão: `194024931935eff2092e36fc4f8e53e62ed11097`.
- Android: `libgeolith_libretro.so`.
- iOS: `geolith_libretro_ios.dylib`.
- Requer `aes.zip` ou `neogeo.zip` fornecido pelo usuário. O arquivo é localizado na pasta autorizada, copiado para o armazenamento privado do BRUM Core e nunca distribuído pelo projeto.

### Play!

- Sistema: PlayStation 2, em caráter experimental.
- Licença: BSD de duas cláusulas.
- Revisão: `83700b2c31e593bc94e845b4b31b797be84dda59`.
- Android arm64: `play_libretro_android.so`.
- iOS: não empacotado, pois a execução prática requer JIT não disponível no fluxo comum de sideload sem permissões especiais.

### Gearsystem

- Sistemas: Master System e Game Gear.
- Licença: GPL-3.0-or-later.
- Revisão: `2d9106f2063d1a6e0661cc8938bb7f8eb737bcae`.
- Android: `libgearsystem_libretro.so`.
- iOS: `gearsystem_libretro_ios.dylib`.

### Nestopia UE

- Sistema: NES/Famicom.
- Licença: GPL-2.0-or-later, distribuído no aplicativo móvel sob GPLv3 ou posterior.
- Revisão: `8f00f500912a847062de432e38765c7285483e62`.
- Android: `libnestopia_libretro.so`.
- iOS: `nestopia_libretro_ios.dylib`.

### Beetle PCE Fast

- Sistema: PC Engine/TurboGrafx-16 em cartuchos `.pce`.
- Licença: GPL-2.0-or-later, distribuído no aplicativo móvel sob GPLv3 ou posterior.
- Revisão: `3f946f277aef3aa99a95551618bbcd1dd2bda0d9`.
- Android: `libmednafen_pce_fast_libretro.so`.
- iOS: `mednafen_pce_fast_libretro_ios.dylib`.
- PC Engine CD permanece no fallback: imagens `.cue` dependem de arquivos associados e BIOS fornecida pelo usuário, fluxo que ainda não foi validado no armazenamento coordenado móvel.

### bsnes-mercury Performance

- Sistema: SNES/Super Famicom em cartuchos `.sfc` e `.smc`.
- Licença: GPL-3.0.
- Revisão: `79d7f9de218b6ffa65a80bbdc5828532bc239232`.
- Perfil: `performance`, sem incorporar código do Snes9x.
- Android: `libbsnes_mercury_performance_libretro.so`.
- iOS: `bsnes_mercury_performance_libretro_ios.dylib`.

### Beetle WonderSwan

- Sistemas: WonderSwan e WonderSwan Color em cartuchos `.ws` e `.wsc`.
- Licença: GPL-2.0-or-later, distribuído no aplicativo móvel sob GPLv3 ou posterior.
- Revisão: `4b01295838ea89e3f1355bbe4cb5cf98aa6108cd`.
- Android: `libmednafen_wswan_libretro.so`.
- iOS: `mednafen_wswan_libretro_ios.dylib`.

### PPSSPP

- Sistema: PlayStation Portable (PSP), imagens `.iso`, `.cso` e `.pbp` na categoria PSP.
- Licença: GPL-2.0-or-later, combinado com o aplicativo móvel sob GPLv3 ou posterior.
- Revisão: `7b4ddb426bbe9e287bb7f19b0cfaebb4ea0d41d8`.
- Receitas e patches: `android/` e `ios/`, incluindo recursos de apoio e avisos de terceiros.
- iOS utiliza interpretador e desativa os geradores de código que exigem JIT. Não exige ativação especial pelo Sideloadly; o custo de interpretação pode limitar a velocidade.
- Integração e empacotamento são distintos de certificação de jogabilidade: partidas, áudio e saves ainda requerem validação em cada aparelho/jogo. Consulte `PSP-MOBILE.md`.

### Núcleos promovidos no iOS `0.45.0` (build `78`)

A partir de `0.45.0` (build `78`), os 9 núcleos `arm64` abaixo passam a integrar o `CoreRegistry.all` da build padrão iOS (`BRUMCLASSICS+`), sempre sem JIT (Sideloadly padrão), mantendo BIOS/chaves exclusivamente sob responsabilidade do usuário e sem reivindicar validação de velocidade em aparelho físico para títulos pesados:

- **Mupen64Plus-Next** (`n64` — `mupen64plus_next_libretro_ios.dylib`): GPL-2.0-or-later, revisão `12edd2c74a517ff86dfa8cfc71ad75e4c10486d5` (GLideN64/HLE + `cached_interpreter`, `WITH_DYNAREC=`).
- **Beetle PSX** (`psx` — `mednafen_psx_libretro_ios.dylib`): GPL-2.0-or-later, revisão `5ec9909f2654fb2041315a13fac0b704c5065c0e` (requer `scph5500/5501/5502.bin` do usuário para maior compatibilidade).
- **Beetle Saturn** (`saturn` — `mednafen_saturn_libretro_ios.dylib`): GPL-2.0-or-later, revisão `65f05fa66f83e65e33be83aa433d883b4fd9509a` (requer BIOS Saturn do usuário: `sega_101.bin` / `mpr-17933.bin`).
- **Stella 2014** (`atari2600` — `stella2014_libretro_ios.dylib`): GPL-2.0-or-later, revisão `7d1361e407e63f29e52892655069e5fb4096e691`.
- **BlastEm** (`md`, `segacd`, `32x` — `blastem_libretro_ios.dylib`): GPL-3.0-or-later, revisão `1e0de94dc7e669c0925a22c0fccf6cdc837af0a0` (target `ios-arm64` sem JIT; Sega CD/32X exigem BIOS do usuário; inclui avisos `libchdr`, `LZMA` e `zlib`).
- **Flycast** (`dreamcast` — `flycast_libretro_ios.dylib`): GPL-2.0-or-later, revisão `59ed35a7ea7c1940d4c8ac221a662d0e6d6dc9ea`, compilado com `-DTARGET_NO_REC=1` e `ios/patches/flycast-ios-no-rec.patch` (interpretador puro sem exigir JIT; BIOS opcional em `System/dc`).
- **MAME 2016** (`arcade` — `mamearcade2016_libretro_ios.dylib`): GPL-2.0-or-later no núcleo principal, revisão `ae07c2f88ff2482ba9f50ffc8c9e7e6fbfe97d0a` (inclui resumo e avisos `softfloat`, `expat`, `FLAC`, `libuv`, `http-parser`, `LZMA`; compatibilidade depende do ROM set MAME 2016 / 0.174).
- **Azahar (Software)** (`3ds` — `azahar_libretro_ios.dylib`): GPL-2.0-or-later, revisão `9e6f523a57fac9564ac0bf8286db3c3702d301ec`, renderer de software sem JIT; conteúdo criptografado requer chaves do usuário em `Saves/3ds/Azahar/sysdata/`.
- **Dolphin** (`gamecube` — `dolphin_libretro_ios.dylib`): GPL-2.0-or-later, revisão `4d23cf151640eb810cb1b8e9d9fc922cf59c0b87` (`CachedInterpreter` sem DSP JIT, GLES 3.0, assets `Sys` e avisos `COPYING`/BSD/CC0/MIT empacotados).

## Matriz dos 20 grupos solicitados

| # | Sistema | Android | iOS (`0.45.0` build `78`) | Situação atual |
|---:|---|---|---|---|
| 1 | NES/Famicom | **BRUM Core · Nestopia UE** | **BRUM Core · Nestopia UE** | Integrado sob GPL-2.0-or-later/GPLv3+. |
| 2 | SNES/Super Famicom | **BRUM Core · bsnes-mercury Performance** | **BRUM Core · bsnes-mercury Performance** | Integrado sob GPL-3.0; Snes9x não foi incorporado. |
| 3 | Nintendo 64 | RetroArch | **BRUM Core · Mupen64Plus-Next** | Integrado no iOS sem JIT (`cached_interpreter` + GLideN64); validação de FPS em aparelho físico pendente. |
| 4 | Nintendo DS | **BRUM Core · SkyEmu** | **BRUM Core · SkyEmu** | Integrado, permissivo e fixado por commit. |
| 5 | Master System | **BRUM Core · Gearsystem** | **BRUM Core · Gearsystem** | Integrado sob GPL-3.0-or-later. |
| 6 | Game Gear | **BRUM Core · Gearsystem** | **BRUM Core · Gearsystem** | Integrado sob GPL-3.0-or-later. |
| 7 | Mega Drive/Genesis | RetroArch | **BRUM Core · BlastEm** | Integrado no iOS sob GPL-3.0+ sem JIT (sem usar Genesis Plus GX). |
| 8 | PC Engine/TurboGrafx-16 | **BRUM Core · Beetle PCE Fast** | **BRUM Core · Beetle PCE Fast** | Cartuchos `.pce` integrados sob GPL-2.0-or-later/GPLv3+; PC Engine CD permanece no fallback. |
| 9 | PlayStation 1 | RetroArch | **BRUM Core · Beetle PSX** | Integrado no iOS sob GPL-2.0-or-later; BIOS sob responsabilidade do usuário. |
| 10 | PSP | **BRUM Core · PPSSPP** | **BRUM Core · PPSSPP, interpretador** | Núcleo e recursos integrados; desempenho varia por jogo no iPhone sem JIT. |
| 11 | Dreamcast | RetroArch | **BRUM Core · Flycast (sem JIT)** | Integrado no iOS com `-DTARGET_NO_REC=1`; desempenho sem JIT pendente em aparelho físico. |
| 12 | Sega Saturn | RetroArch | **BRUM Core · Beetle Saturn** | Integrado no iOS sob GPL-2.0-or-later; BIOS do usuário e desempenho em aparelho pendentes. |
| 13 | Sega CD e 32X | RetroArch | **BRUM Core · BlastEm** | Integrado no iOS sob GPL-3.0+; requer BIOS do usuário; desempenho em aparelho pendente. |
| 14 | Neo Geo | **BRUM Core · Geolith** | **BRUM Core · Geolith** | AES/MVS `.neo` integrado; BIOS é responsabilidade do usuário. CD ainda permanece no fallback. |
| 15 | Arcade (MAME) | RetroArch | **BRUM Core · MAME 2016** | Integrado no iOS sob GPL-2.0-or-later; ROM sets e jogos dependem de validação real. |
| 16 | Atari 2600 (e demais Atari) | RetroArch | **BRUM Core · Stella 2014 (2600)** | Atari 2600 integrado no iOS; Atari 5200/7800/Lynx ainda no fallback. |
| 17 | WonderSwan/Color | **BRUM Core · Beetle WonderSwan** | **BRUM Core · Beetle WonderSwan** | Integrado sob GPL-2.0-or-later/GPLv3+ para `.ws` e `.wsc`. |
| 18 | PlayStation 2 | **BRUM Core · Play! experimental** | Indisponível no BRUM Core | Android usa o núcleo permissivo Play!; no iOS exige JIT e permanece fora do IPA. |
| 19 | Nintendo 3DS | RetroArch | **BRUM Core · Azahar (Software)** | Integrado no iOS sem JIT e sem chaves embutidas; velocidade prática em aparelho pendente. |
| 20 | GameCube | RetroArch | **BRUM Core · Dolphin (sem JIT)** | Integrado no iOS (`CachedInterpreter`, GLES 3.0, assets `Sys`); desempenho em aparelho pendente. |

O fallback apenas encaminha o jogo a uma instalação separada do RetroArch. Ele não é anunciado como suporte nativo do BRUM Core e nenhum núcleo de terceiros é baixado silenciosamente.

O licenciamento GPL foi aplicado somente ao aplicativo móvel e ao BRUM Core. A expansão dos demais grupos continua condicionada a build reproduzível, desempenho real, saves/estados e ausência de cláusulas não comerciais. Fallback do RetroArch nunca conta como suporte nativo.

Referências oficiais:

- <https://docs.libretro.com/library/nestopia/>
- <https://docs.libretro.com/library/quicknes/>
- <https://github.com/libretro/libretro-core-info/blob/master/nes_libretro.info>
- <https://github.com/TSnake41/ludus-libretro>
- <https://docs.libretro.com/development/licenses/>
- <https://github.com/skylersaleh/SkyEmu>
- <https://github.com/libretro/geolith-libretro>
- <https://github.com/drhelius/Gearsystem>
- <https://github.com/libretro/nestopia>
- <https://github.com/libretro/beetle-pce-fast-libretro>
- <https://github.com/libretro/bsnes-mercury>
- <https://github.com/libretro/beetle-wswan-libretro>
- <https://github.com/jpd002/Play->
- <https://docs.libretro.com/library/play/>
- <https://docs.libretro.com/guides/install-ios/>

## Arquitetura multicore

Cada plataforma mantém um registro com:

- identificador e nome exibido;
- versão fixada;
- licença;
- sistemas suportados;
- nome real da biblioteca nativa.

O launcher da sessão recebe esse descritor e nunca presume que o núcleo seja mGBA. Saves e estados rápidos registram a versão exata. Dessa forma, um novo núcleo aprovado pode entrar sem alterar o host Libretro, a Activity, o controlador iOS ou o formato básico dos slots.
