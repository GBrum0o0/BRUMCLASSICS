BRUM CLASSICS MÓVEL iOS 0.43.0 — build 76

- PSP: novas opções nativas de filtragem anisotrópica (`off` a `16x`), upscaling de texturas (`Hybrid + Bicubic`, `xBRZ`, `Hybrid`, `Bicubic`) e deposterização compatíveis com o núcleo PPSSPP fixado (`7b4ddb42`, OpenGL ES sem JIT).
- PSP: suporte por jogo a pacotes de texturas HD importados pelo usuário (`Saves/psp/PSP/TEXTURES/<DISC_ID>`), com leitura somente leitura do `DISC_ID` em `PSP_GAME/PARAM.SFO`.
- Compatibilidade explícita no iPhone: aceita exclusivamente pastas com `PNG + textures.ini`, recusando formatos incompatíveis com o PPSSPP `7b4ddb42` no iOS (`KTX2`, `DDS`, `ZIM` e `textures.zip`) e aplicando aviso acima de `250 MB` / limite de segurança de `600 MB`.
- Controle claro de estado: permite importar, ativar, desativar mantendo arquivos, remover e restaurar os gráficos originais do PSP (`1x`, `480x272`), além de registrar telemetria nativa do PPSSPP (`BRUM_PSP_TEXTURE_PACK`) quando o pacote é ativado e aplicado em execução.

Use com o Launcher PC 2.1.51. ROMs, saves, BIOS e preferências existentes permanecem preservados; nenhum ativo protegido é redistribuído no aplicativo.

Validação registrada: compilação Apple/Xcode, testes no Simulador iPhone, compilação dos 9 núcleos `arm64` (incluindo `ppsspp_libretro_ios.dylib`) e validação estrutural do pacote `.ipa` aprovados no CI `macos-15`. A comprovação visual, térmica e de desempenho do PSP em iPhone físico ainda exige teste no aparelho conforme o roteiro da entrega e não foi simulada como aprovada.
