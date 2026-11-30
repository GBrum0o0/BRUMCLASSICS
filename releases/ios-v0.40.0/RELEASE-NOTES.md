# BRUMCLASSICS+ iOS 0.40.0 — Save Sync PSP automático

- Corrige a checagem dos caminhos internos do iOS que podia bloquear o início do PSP com **“Links não são permitidos no Save Sync PSP”**. Preserva o bloqueio de links dentro dos saves e do histórico.
- Sincroniza a pasta PSP vinculada antes de iniciar e depois de encerrar o jogo. Pendências offline são tentadas ao reconectar ou retornar ao app.
- Configure a pasta uma única vez em **Save Sync PSP · Configurar** e mantenha **Auto Save Sync** ativado. Requer PC 2.1.48 ou posterior e aplicativo móvel aberto.
- Compara as revisões dos dois aparelhos e a última revisão comum confirmada. Alterações simultâneas ou desaparecimento de um save antes sincronizado exigem escolha manual; não há substituição forçada automática nem propagação de exclusão.
- Backups, recuperação de interrupções e transferência manual para resolver conflitos continuam disponíveis. Emuladores ficam fechados durante a transferência.
- Pendências são separadas por computador e jogo. A preparação aguarda o término da transferência, inclusive após cancelamento, antes de liberar a emulação.

Mantém o limite de uma pasta por associação, 512 arquivos e 64 MiB. Não habilita novos formatos de outros consoles. A validação de salvar pelo menu e recuperar em **Continue** entre aparelhos físicos ainda está pendente; não certifica todos os jogos PSP.

A IPA precisa da assinatura pessoal pelo método habitual de instalação.
