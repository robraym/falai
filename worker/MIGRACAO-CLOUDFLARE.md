# Migração menor custo (2026-12-25)
- Texto: espelho no D1 `falai` (tabela messages) a cada envio; API listMessages pronta.
- Foto/áudio/vídeo: KV `falai-media` (R2 não ativado na conta, pediria painel/cartão; trocar depois é só o binding).
- Presença online/offline + digitando: D1 `falai` via Worker desde 2026-12-29 (antes KV `falai-cache`: heartbeat de 30s comia a cota de 1.000 gravações/dia do KV, que também guarda mídia; D1 são 100 mil/dia). KV só reserva se o D1 falhar e leitura do legado até o aparelho gravar no D1. Espelho/leitura no Firestore mantidos para a 2.9 se ver com as versões novas; lista de sessões do Firestore reaproveitada por 15s no Worker (app consulta a cada 5s e também ouve o Firestore em tempo real). Regra igual: online <70s, digitando <8s, último acesso preservado. Sem mudança no app.
- Widget: `/v1/usage` traz `cloudflare` com operações reais contadas no D1 (ops) + Firestore estimado na transição.
- Firestore: login/base atual e reserva de mídia/mensagens, para não quebrar quem está na 2.9. Corte total (app ler mensagens só do D1) é a próxima etapa, com os dois celulares na 3.0.
