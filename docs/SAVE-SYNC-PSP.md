# Save Sync PSP — primeira etapa manual

O fluxo de pastas PSP é separado do transporte de SRAM (`.srm`). Preserva os bytes de `PSP/SAVEDATA`, inclusive arquivos de save criptografados, sem tentar interpretá-los ou convertê-los.

No detalhe de um jogo PSP no Gaming Mode, **Sincronizar saves PSP com PC** abre a seleção de pasta. O usuário associa explicitamente uma pasta à ROM/perfil/computador e escolhe enviar ou receber. A associação não transfere nada. Uma pasta já associada a outro jogo é recusada nesta etapa, em vez de compartilhar partidas silenciosamente.

Todas as sessões devem estar fechadas. O destino mantém backup verificado da pasta substituída; outras pastas permanecem intactas. Se houver alteração posterior à consulta, a revisão-base gera conflito e exige nova confirmação. A sincronização automática do PSP permanece desativada. Núcleos antigos sem a nova API mostram indisponibilidade.

## Contrato

- `GET /v1/classics/saves/psp`: catálogo da ROM, perfil, pastas e associação atual.
- `POST /v1/classics/saves/psp/bind`: associação explícita, sem alterar saves.
- `GET /v1/classics/saves/psp/export`: pacote da pasta associada.
- `PUT /v1/classics/saves/psp/<UUID>`: aplicar pacote; perfil autenticado, revisão-base e confirmação de conflito.

Pacote JSON: `schemaVersion: 1`, `format: psp-savedata-v1`, `canonicalGameId`, `profileId`, `folder`, `revisionId`, `files`. Cada arquivo possui `path` relativo à pasta selecionada, `size`, `sha256` e `dataBase64` canônico. A identidade da ROM é `classic:psp:sha256:<hash>`.

Revisão: `psp:v1:` seguido de SHA-256 de UTF-8 `BRUM-PSP-SAVEDATA-V1\n`, nome da pasta e `\n`, depois, em ordem ASCII de caminho, `path|size|sha256\n` por arquivo. Relógio e data de exportação não alteram a revisão.

Limites desta etapa: uma pasta por operação, 512 arquivos, 64 MiB de dados e 96 MiB de JSON. Caminhos são relativos e limitados a ASCII portátil; links, junctions, travessias, nomes reservados, colisões de caixa e sobreposição arquivo/pasta são recusados. Não há ZIP nem extração irrestrita. Estes limites não significam suporte universal a todos os títulos PSP.

A aplicação valida tudo em staging, mantém journal e backup e substitui a pasta selecionada. A recuperação falha preservando os dados quando não consegue provar qual revisão é segura. Não há promessa de transação global de várias pastas.

## Validação e limites

Testes de protocolo, arquivos e backups usam dados sintéticos isolados. Não equivalem a salvar pelo menu de um jogo e recuperar em **Continue** no outro aparelho. Essa validação, a execução do iPhone físico e a compilação dos clientes devem ser registradas separadamente.

Esta etapa não habilita Save Sync de 3DS, GameCube, Wii, cartões PS1/PS2 nem converte formatos de DS. Esses formatos precisam de adaptadores e testes próprios.
