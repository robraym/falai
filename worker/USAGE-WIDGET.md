# Widget de consumo — contagem estimada (sem faturamento)

Decisão do Rob em 2026-12-21: nada de faturamento. A medição oficial do
Google Cloud Monitoring exige billing no projeto falai-4d04c, então o
consumo é ESTIMADO pelo próprio Worker:

- `src/firestore.js` conta cada operação que o Worker faz no Firestore
  (leituras de get/getAll/list/query, gravações/exclusões de commit).
- Contadores em memória + persistência a cada ~5 min em
  `usageCounters/{dia-de-cota}` (1 gravação por flush).
- `POST /v1/usage/report` (autenticado, teto 10 mil por reporte) soma o
  gasto reportado por clientes/vigias.
- `GET /v1/usage` devolve leituras/gravações/exclusões (usado/limite/
  percentual), `renovaEm` e `"estimado": true`. Widget mostra "~76%" e
  "consumo estimado do dia".

Limites da estimativa: não enxerga leituras diretas dos celulares que não
reportarem, nem o uso anterior ao início da contagem. O papel
roles/monitoring.viewer concedido à falai-worker ficou sem uso (inofensivo).
