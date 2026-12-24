# BRUMCLASSICS+ Android v0.46.2

Atualização focada na leitura de QR Code, paridade/navegação do **MYbrumCONTROL** e remoção completa de dados fictícios e placeholders.

## Novidades e Correções

- **Leitor de QR Code aprimorado (`QrScannerActivity`)**:
  - Suporte ao modo global no ícone QR do cabeçalho, aceitando tanto `brumclassics://pair?...` quanto `murb://...` e códigos `MBC-...`.
  - Decodificação multi-pass (`HybridBinarizer` e `GlobalHistogramBinarizer`, ROI central + quadro inteiro alternado, `ALSO_INVERTED`, resolução de análise `1280x960`), controle de exposição/foco automático com toque para focar e correção de orientação em paisagem (`configureTransform`).
  - Fallback direto **"Digitar código"** na tela da câmera, fluxo unificado de permissão com atalho para ajustes do sistema e conexão automática segura ao ler um QR completo do launcher.
- **MYbrumCONTROL fora do Gaming Mode e fluxo completo (`MainActivity`, `MurbRemoteGamepadActivity`)**:
  - Acesso direto pela tela de **Controles** para a tela dedicada do **MYbrumCONTROL**, com suporte a códigos `MBC-...`, URIs `murb://...`, formulário manual recolhível com seletor de sistema, mensagens de erro preservando os campos digitados, botão **"Reconectar"** e atualização automática do estado ao retornar do controle virtual.
- **Remoção de placeholders e catálogo demonstrativo (`GameRepository`, `MainActivity`)**:
  - Remoção dos jogos fictícios de exemplo e da interface não utilizada `LauncherSyncGateway`.
  - Substituição de textos de modo demonstrativo por estados vazios reais e nome do perfil sincronizado com proteção contra divisão por zero em estatísticas.

## Continuidade de Assinatura e Dados

- Mantida a chave oficial de lançamento (SHA-256 `5c29755134da98b270d6f631cc7136373c9c8d088b5bc85fd356654b9f394813`), preservando atualização direta sobre as versões anteriores (`0.45.0+`, `0.46.0` e `0.46.1`), saves, perfis e configurações locais.
