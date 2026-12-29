# Contrato de Distribuição para o Site (`brumclassics-releases-manifest.json`)

Este documento define o esquema canônico (`schema: 1`) de `brumclassics-releases-manifest.json`, gerado e validado por `scripts/build-website-distribution-manifest.cjs`, para consumo pelo futuro site oficial do Brum Classics e suas ferramentas de publicação.

## Fontes autorizadas

O gerador consulta exclusivamente origens HTTPS sob a allowlist oficial do repositório `GBrum0o0/BRUMCLASSICS`:

- Releases oficiais GitHub: `https://api.github.com/repos/GBrum0o0/BRUMCLASSICS/releases`
- Downloads públicos e tags GitHub: `https://github.com/GBrum0o0/BRUMCLASSICS/releases/...`
- Fonte oficial SideStore: `https://raw.githubusercontent.com/GBrum0o0/BRUMCLASSICS/sidestore-source/sidestore-source.json`
- Redirecionamentos binários permitidos exclusivamente para CDN oficial do GitHub (`objects.githubusercontent.com`, `release-assets.githubusercontent.com`), sem credenciais em URL e sem redirecionamento fora de HTTPS.

## Canais e regras de seleção

1. **`channels.desktopPortable`** (tag `vX.Y.Z`):
   - Seleciona a maior release semver estrita `vX.Y.Z` com `draft: false` e `prerelease: false`.
   - Exige os assets publicados `BRUMCLASSICS-OFICIAL.exe` e `BRUMCLASSICS-DESKTOP-PROVENANCE.json` (e valida `SHA256SUMS.txt` quando presente).
   - **Proveniência vs. `target_commitish`:** na publicação Desktop oficial, a tag GitHub `vX.Y.Z` frequentemente aponta para a branch `main` (`target_commitish`), enquanto `BRUMCLASSICS-DESKTOP-PROVENANCE.json` registra o `sourceCommit` real do build Desktop. O contrato valida `provenance.tag === release.tag_name`, `provenance.version`, `provenance.sourceCommit` (40 hex), `provenance.artifact.name`, `provenance.artifact.size` e `provenance.artifact.sha256` contra o asset publicado na release, preservando `releaseTargetCommitish` e `sourceCommitMatchesTargetCommitish` para rastreabilidade transparente.
2. **`channels.desktopModular`** (opcional/anulável na release `vX.Y.Z`):
   - Permanece `null` enquanto `brumclassics-desktop-win32-x64-manifest.json` não estiver anexado à release oficial vigente.
   - Quando presente, é validado integralmente contra `src/installer-manifest.js` (`selectInstallerManifestAsset` e `resolveInstallerPlan` nas modalidades `full`, `launcher-only` e `emulator-only`), conferindo tamanho, SHA-256, `sourceCommit` consistente com a proveniência Desktop e URLs de cada ZIP modular.
3. **`channels.android`** (tag `android-vX.Y.Z`):
   - Seleciona a maior release semver estrita `android-vX.Y.Z` não-draft e não-prerelease.
   - Exige `BRUMCLASSICS-MOVEL-<version>.apk` publicado, valida `SHA256SUMS.txt` quando presente e expõe `signing` opcional (validado com SHA-256 de 64 caracteres quando fornecido por `ANDROID-SIGNING.json` ou metadado explícito, ou `null` quando não publicado em arquivo estruturado).
4. **`channels.ios` e `channels.sidestore`** (tag `ios-vX.Y.Z` + `sidestore-source.json`):
   - Seleciona a maior release semver estrita `ios-vX.Y.Z` não-draft e não-prerelease.
   - Exige `BRUMCLASSICS-MOVEL-IOS-<version>.ipa`, valida `.ipa.sha256` e `IPA-VALIDATION.json` quando presentes.
   - Valida que o feed `sidestore-source.json` aponta via HTTPS allowlisted exatamente para a mesma `version`, `size`, `sha256` e `downloadURL` do IPA oficial iOS.

## Política de rejeição (fail-closed)

O gerador e `validateWebsiteDistributionManifest` rejeitam com erro explícito:

- Releases com `draft !== false` ou `prerelease !== false`.
- Tags ou versões fora do padrão semver estrito `X.Y.Z` (rejeita zeros à esquerda, sufixos `-beta`, `-rc`, etc.).
- URLs não-HTTPS, com credenciais, porta não padrão, fragmento, ou fora da allowlist oficial `GBrum0o0/BRUMCLASSICS`.
- Tamanhos negativos, zero, não inteiros ou acima do limite seguro (`2^31 - 1` bytes).
- Digests SHA-256 ausentes, sem prefixo `sha256:` (no asset GitHub) ou diferentes de 64 dígitos hexadecimais.
- Divergências entre `BRUMCLASSICS-DESKTOP-PROVENANCE.json`, `SHA256SUMS.txt`, manifesto modular, `IPA-VALIDATION.json` ou `sidestore-source.json` e os metadados da release GitHub correspondente.

## Uso via CLI

```bash
node scripts/build-website-distribution-manifest.cjs --out brumclassics-releases-manifest.json
node scripts/build-website-distribution-manifest.cjs --validate brumclassics-releases-manifest.json
```
