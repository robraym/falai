# Migração menor custo (2026-12-25)
- Texto: espelho no D1 `falai` (tabela messages) a cada envio; API listMessages pronta.
- Foto/áudio/vídeo: KV `falai-media` (R2 não ativado na conta, pediria painel/cartão; trocar depois é só o binding).
- Presença online/offline + digitando: KV `falai-cache` via Worker; app 3.0 não grava/lê presença no Firestore. Regra igual: online <70s, digitando <8s, último acesso preservado.
- Widget: `/v1/usage` traz `cloudflare` com operações reais contadas no D1 (ops) + Firestore estimado na transição.
- Firestore: login/base atual e reserva de mídia/mensagens, para não quebrar quem está na 2.9. Corte total (app ler mensagens só do D1) é a próxima etapa, com os dois celulares na 3.0.
