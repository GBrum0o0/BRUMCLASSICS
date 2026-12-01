BRUM CLASSICS MÓVEL iOS 0.42.0 — build 75

- Save Sync local retoma saves já vinculados ao abrir o app, voltar ao primeiro plano e reconectar ao PC, sem exigir reabrir cada ROM.
- PSP: recupera a fila a partir dos vínculos canônicos salvos por computador; erros de rede, ausência de save e conflitos não são marcados como entrega concluída.
- Conexão distingue indisponibilidade de rede de falhas da cópia offline e impede aplicar uma resposta antiga após trocar de PC.
- PSP: encerramento cooperativo da fila de renderização e descarte nativo fora da interface após quiescência, mantendo contexto gráfico válido até o fim do núcleo.
- PSP: preserva o orçamento de emulação/PCM quando callbacks de tela atrasam, em vez de descartar quadros que produzem áudio.

Use com Launcher PC 2.1.50. O vínculo inicial continua necessário; saves divergentes pedem escolha manual. O app precisa estar aberto/ativo e conectado à rede do PC. Google Drive permanece fora desta atualização.

Validação automatizada e compilação Apple registradas na entrega. Saída do PSP, fidelidade sonora e recuperar a partida em Continue no iPhone físico ainda exigem confirmação no aparelho; não foram simuladas como aprovadas.
