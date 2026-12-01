# PSP Graphics Enhancements & HD Texture Packs — Legal & Technical Ledger

Date: 2026-12-01
Scope: BRUM CLASSICS (Windows PC) & BRUMCLASSICS+ (iOS)

## 1. Bundled / Redistributable Components (Safe to Ship)

| Component | Source / Commit | License | Platforms | Capabilities & Obligations |
|---|---|---|---|---|
| `ppsspp_libretro.dll` (PC) | `hrydgard/ppsspp` (`c1581e6c3873331b93868bccd2f53f34a2316f89`, SHA256 `8641027fde43a5bed355fec88bca4721bac270a771579af0e15cab12867bde64`) | GPL-2.0-or-later | Windows x64 (OpenGL 3.3+) | Internal res 1x–10x, AF (disabled..16x), Texture Filtering (`Auto max quality`), Texture Scaling (`xbrz`/`hybrid`/`bicubic`/`hybrid_bicubic` 2x–5x), Deposterize, Spline quality (`Low`/`Medium`/`High`), Crop to 16:9, Texture Replacement (`.png`, `.ktx2`, `.dds`, `.zim`, `textures.zip`, `textures.ini`). Keep `LICENSE.TXT` and replacement fonts notice in `licenses/ppsspp/`. |
| `ppsspp_libretro_ios.dylib` (iOS) | `libretro/ppsspp` (`7b4ddb426bbe9e287bb7f19b0cfaebb4ea0d41d8`) | GPL-2.0-or-later | iOS arm64 (OpenGL ES 2/3, IR interpreter — no JIT) | Internal res 1x–4x+, AF (`off`, `1x`..`16x`), Texture Filtering (`auto`/`nearest`/`linear`/`linear(FMV)`), Texture Scaling (`1`..`5`, default `1`/off on iOS for CPU budget), Deposterize (`enabled`/`disabled`), Texture Replacement (`PNG` + `textures.ini` ONLY via `libpng17`; no KTX2/DDS/ZIM/`textures.zip`). Keep `PPSSPP-LICENSE.txt`, `PPSSPP-FONTS.txt`, `PPSSPP-THIRD-PARTY.txt`. |
| Host OpenGL Post-Processing Shaders (`FXAA`, `FXAA+CAS`, `CAS`, `Sharp Bilinear`) | Authorial BRUM CLASSICS code (`native/brum-core-pc/main.cpp`, `murb_osd.hpp`, `murb_resolution_shaders.hpp`) | Proprietary / BRUM CLASSICS Authorial | Windows (GLSL 330/150/120) & iOS/shared C++ (`brum_resolution_shaders.hpp`) | Eliminates 3D jagged edges (`serrilhado`) in fullscreen without third-party assets. |

> Note on PPSSPP options under OpenGL/GLES: `ppsspp_mulitsample_level` (MSAA) and `ppsspp_texture_shader` (Tex2xBRZ/Tex4xBRZ/MMPX) are **Vulkan-only** in upstream `c1581e6` and have no effect in OpenGL/GLES hosts; therefore BRUM CLASSICS provides host OpenGL `FXAA` / `FXAA+CAS` plus core AF / internal resolution / texture scaling.

## 2. External Community HD Texture Packs (User-Import Only — DO NOT Bundle)

| Game | Target Regions (`DISC_ID` / Revision) | Official Community Source & Author | Source Asset Derivation | License Status | BRUM CLASSICS Policy |
|---|---|---|---|---|---|
| *Dante's Inferno* | `ULUS10469` (USA v1.01 verified local ISO) · `ULES01384` (EUR) | PPSSPP Official Forum thread `tid=28362` ("Dante's Inferno New HD Textures ULUS10469", Curse_Arms / IceBullet) | Upscaled copyrighted EA / Visceral Games textures | Proprietary game copyright © Electronic Arts / Visceral Games; fan mod without OSI redistribution license | **Not bundled.** User may import legitimately obtained pack (`folder` / `.zip` on PC; `PNG` folder on iOS) with automatic `DISC_ID` validation and runtime activation confirmation. |
| *God of War: Chains of Olympus* | `UCUS98653` (USA v1.00 verified local ISO) · `UCES00842` (EUR) | GitHub `MESKH4H4/God-of-War-Chains-of-Olympus` (v1.0, April 2026) & PPSSPP Official Forum | Extracted PS3 *God of War Collection* textures upscaled with HDCube4Plus + 28 PSP textures | Proprietary game copyright © Sony Interactive Entertainment / Ready At Dawn; repo has **no LICENSE file** and non-redistributable commercial assets | **Not bundled.** Note: MESKH4H4 distributes PNG (~750–850 MB) and KTX2 (~600 MB). PC supports both PNG & KTX2; **iOS (`7b4ddb42`) supports PNG ONLY** (no KTX2/DDS/ZIM). User-import validated by `DISC_ID`. |
| *God of War: Ghost of Sparta* | `UCUS98737` (USA v2.00 verified local ISO) · `UCES01401` (EUR) | PPSSPP Official Forum ("God of War: Ghost of Sparta HD Lite" by ThePunisher009; base HD rework by Modder Espartano) & GBAtemp | Upscaled Sony / Ready At Dawn PSP/PS3 textures | Proprietary game copyright © Sony Interactive Entertainment / Ready At Dawn; fan mod without OSI redistribution license | **Not bundled.** User may import legitimately obtained pack. Note HD Lite variants reduce mobile VRAM/RAM impact compared to full 4K packs. |

## 3. Compliance Rules Enforced in Code

1. **Zero Unauthorized Redistribution:** BRUM CLASSICS never downloads, mirrors, or bundles copyrighted community texture packs.
2. **Read-Only Media Guarantee:** `PARAM.SFO` inspection reads ISO/CSO headers strictly read-only (`O_RDONLY` / `'r'`). ROMs, saves, and BIOS are never altered.
3. **Platform Format Separation:**
   - Windows PC: accepts `.png`, `.ktx2`, `.dds`, `.zim`, `textures.zip`, and `textures.ini` (`<saveDir>/TEXTURES/<DISC_ID>` or `<saveDir>/PSP/TEXTURES/<DISC_ID>` matching `GetSysDirectory`).
   - iOS (`7b4ddb42`): accepts `.png` + `textures.ini` ONLY (`Application Support/IntegratedEmulator/Saves/psp/PSP/TEXTURES/<DISC_ID>`), rejecting KTX2/DDS/ZIM/ZIP packs cleanly as `incompatible` and enforcing memory safety warnings/caps.
4. **Runtime Verification Requirement:** Importing a pack stores `"installed"`, while `"active_confirmed"` requires PPSSPP backend log confirmation (`Texture pack activated` / `BRUM_PSP_TEXTURE_PACK status=activated`).
