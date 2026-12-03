# Validação — Windows 2.1.53

Data: 03/12/2026.

## Escopo

Troca da mídia de intro aprovada e inclusão dos créditos musicais. Os módulos de reprodução, abertura dos jogos e emulação permanecem iguais aos da versão 2.1.52.

- Base privada do Launcher: `6316fb650bae67ce0b3344309f7251a26db6e818`.
- Commit privado desta atualização: `fb0f25607cd158bc988ab3340edcc3e033f560e8`.
- Alterações: vídeo, versão em package/lock e dois arquivos de créditos/licença.
- Base da projeção pública: `186152d5c6a22f77d80cee58f1ed7aa58a6c4745`.

## Verificações executadas

- Build Windows x64 portable: concluído com código 0.
- Testes existentes da intro e do atualizador: **32 aprovados, 0 falhas**.
- Revisão independente dos recursos e execução independente dos quatro testes de estado da intro: aprovadas.
- Verificador do runtime: **3.047 arquivos, 33 sistemas, x64**, sem erro de integridade. Essa contagem não constitui validação de jogabilidade dos sistemas.
- Vídeo: H.264, 1920×1080, 60 fps, 7,5 segundos; áudio AAC estéreo de 48 kHz.
- Vídeo dentro do `app.asar`: 306.544 bytes, SHA-256 `3da9522beaed37bbb12d8b8ce97308f34688f3e1124c1c8e3851dc5acc72308b`, idêntico à mídia aprovada.
- Versão empacotada: 2.1.53. Créditos da trilha e licença GeneralUser GS empacotados, idênticos aos arquivos de origem.
- Host nativo, Brum iOS Bridge e núcleo PPSSPP conferidos por hash contra os recursos da base, sem alterações.
- Os 1.367 nomes do arquivo da aplicação foram conferidos: sem agentes pessoais, SoundFont ou fontes de produção da trilha.

## Executável

- Nome de publicação: `BRUMCLASSICS-OFICIAL.exe`.
- Tamanho: **683.288.228 bytes**.
- SHA-256: `efad41cc23b80f53397f7f9301501abc9ffb3bd9579b8c15eb6d6ea43884b8f9`.

## Limites

Esta validação cobre a troca da mídia e a integridade do pacote. Não foi executada nova sessão de jogo, instalação sobre o perfil real ou audição subjetiva. A mídia foi aprovada pelo proprietário antes da integração.

O fluxo existente continua aguardando o término da intro e a confirmação de que o jogo está pronto, com opção de pular. Esta atualização não implementa um novo gerenciador de reprodução nem altera essa política.

Nenhum pacote iOS ou Android foi gerado nesta atualização.
