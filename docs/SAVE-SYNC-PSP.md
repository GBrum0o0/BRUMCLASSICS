# Save Sync PSP — automático com conflitos protegidos

O fluxo de pastas PSP é separado do transporte de SRAM (`.srm`). Preserva os bytes de `PSP/SAVEDATA`, inclusive arquivos de save criptografados, sem tentar interpretá-los ou convertê-los.

No detalhe do jogo PSP no Gaming Mode, **Save Sync PSP · Configurar** permite vincular uma pasta à ROM/perfil/computador uma única vez. Com a preferência **Auto Save Sync** ativada, o app sincroniza antes de iniciar e após encerrar o jogo. Pendências offline são guardadas e tentadas ao reconectar ou retornar ao app, quando o computador está acessível e os emuladores estão fechados. O app móvel precisa estar aberto; não há promessa de transferência com o aplicativo encerrado ou suspenso pelo sistema operacional.

Todas as sessões devem estar fechadas. O destino mantém backup verificado; outras pastas permanecem intactas. A decisão automática compara os dois saves com a última revisão comum confirmada: apenas o lado alterado é transferido. Se ambos mudaram, ou um save anteriormente sincronizado desapareceu, nada é escolhido automaticamente. O fluxo manual continua disponível para resolver o conflito e definir uma nova base comum. Uma pasta vazia não é tratada como um save sincronizado. Não são usadas datas dos arquivos nem `forceApply` automático.

O vínculo inicial não copia arquivos diretamente; ele habilita as tentativas automáticas. Pastas sem associação explícita não são adivinhadas pelo nome. Requer PC 2.1.48 ou posterior. Núcleos antigos sem a API PSP mostram indisponibilidade.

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
