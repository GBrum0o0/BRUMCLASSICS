# BRUMCLASSICS+ iOS 0.41.0 — Conexão e Save Sync PSP

- O indicador fica **vermelho quando desconectado**, **amarelo durante atividade de sincronização** e **verde conectado**. Pendências, conflitos e falhas anteriores de save permanecem no detalhe da sincronização, sem simular queda de conexão.
- As mensagens automáticas identificam o jogo a que se referem. A primeira consulta PSP permite 30 segundos para a identificação completa da ROM no PC, mantendo o cancelamento protegido da operação automática.
- **Atualize o Launcher PC para 2.1.49**: ele corrige a comparação de ROMs PSP grandes com o iPhone e a localização da pasta SAVEDATA usada pelo núcleo PC. Não é preciso criar um novo save para corrigir a identificação.

O vínculo inicial da pasta continua necessário uma vez; depois o Save Sync opera ao abrir, encerrar e reconectar, com o app aberto e emuladores fechados. Versões divergentes exigem escolha manual. Não permite transferir saves entre ROMs realmente diferentes.

A transferência e a recuperação em **Continue** entre aparelhos físicos ainda aguardam validação. Preserva a correção de caminhos internos do iOS da versão 0.40.0.
