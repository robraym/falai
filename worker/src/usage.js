import {googleAccessToken, httpFetch} from "./google.js";
import {cloudUsage} from "./cloud.js";

// Consumo ESTIMADO do dia do Firestore (plano Spark) para o widget do Falaí.
// A medição oficial do Google Cloud Monitoring exige faturamento ativado no
// projeto; o Rob recusou (2026-12-21), então contamos aqui as operações que
// o próprio Worker faz (instrumentado em firestore.js) + reportes autenticados
// de clientes/vigias (POST /v1/usage/report). Não enxerga leituras diretas
// dos celulares que não reportarem — é estimativa, marcada com estimado:true.
// Contadores em memória + persistência espaçada (1 gravação a cada ~5 min,
// quando muda) em usageCounters/{dia} para sobreviver a reinício do Worker.
const LIMITES = {leituras: 50000, gravacoes: 20000, exclusoes: 20000};
let estado; // {dia, contadores:{leituras,gravacoes,exclusoes}, carregado, sujo, ultimoFlush}
let ultimoEnv;

function partesPacifico(agora = new Date()) {
  return new Intl.DateTimeFormat("en-US", {timeZone: "America/Los_Angeles",
    year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false})
    .formatToParts(agora).reduce((o, p) => (o[p.type] = p.value, o), {});
}
function inicioDoDiaDeCota(agora = new Date()) {
  const partes = partesPacifico(agora);
  const comoUtc = Date.UTC(+partes.year, +partes.month - 1, +partes.day, +partes.hour % 24, +partes.minute, +partes.second);
  const deslocamento = comoUtc - agora.getTime();
  const meiaNoiteLocal = Date.UTC(+partes.year, +partes.month - 1, +partes.day);
  return new Date(meiaNoiteLocal - deslocamento);
}
function diaDeCota(agora = new Date()) {
  const p = partesPacifico(agora);
  return `${p.year}-${p.month}-${p.day}`;
}
function garanteEstado() {
  const dia = diaDeCota();
  if (!estado || estado.dia !== dia)
    estado = {dia, contadores: {leituras: 0, gravacoes: 0, exclusoes: 0}, carregado: false, sujo: false, ultimoFlush: 0};
  return estado;
}

async function carregaPersistido(env) {
  const e = garanteEstado();
  if (e.carregado || !env) return;
  e.carregado = true; // uma tentativa por vida do Worker; falhar não quebra nada
  try {
    const token = await googleAccessToken(env);
    const r = await httpFetch(
      `https://firestore.googleapis.com/v1/projects/${env.FIREBASE_PROJECT_ID}/databases/(default)/documents/usageCounters/${e.dia}`,
      {headers: {Authorization: `Bearer ${token}`}});
    if (!r.ok) return;
    const f = (await r.json()).fields || {};
    for (const nome of Object.keys(LIMITES))
      e.contadores[nome] = Math.max(e.contadores[nome], Number(f[nome]?.integerValue || 0));
  } catch { /* estimativa segue só com a memória */ }
}

async function flush(env) {
  const e = garanteEstado();
  if (!env || !e.sujo || Date.now() - e.ultimoFlush < 5 * 60000) return;
  e.ultimoFlush = Date.now(); e.sujo = false;
  try {
    const token = await googleAccessToken(env);
    const fields = Object.fromEntries(Object.entries(e.contadores)
      .map(([nome, valor]) => [nome, {integerValue: String(valor)}]));
    await httpFetch(
      `https://firestore.googleapis.com/v1/projects/${env.FIREBASE_PROJECT_ID}/databases/(default)/documents/usageCounters/${e.dia}`,
      {method: "PATCH", headers: {Authorization: `Bearer ${token}`, "Content-Type": "application/json"},
       body: JSON.stringify({fields})});
  } catch { e.sujo = true; /* tenta de novo no próximo flush */ }
}

/** Chamado por firestore.js a cada operação que o Worker faz no Firestore. */
export function countOps(tipo, quantidade = 1, env) {
  if (env) ultimoEnv = env;
  const e = garanteEstado();
  if (!(tipo in e.contadores) || !(quantidade > 0)) return;
  e.contadores[tipo] += quantidade;
  e.sujo = true;
  if (ultimoEnv) flush(ultimoEnv).catch(() => {});
}

/** Reporte autenticado de cliente/vigia somando o que ele mesmo gastou. */
export function reportUsage(dados) {
  const aceito = {};
  for (const nome of Object.keys(LIMITES)) {
    const valor = Math.floor(Number(dados?.[nome] || 0));
    aceito[nome] = Number.isFinite(valor) ? Math.min(10000, Math.max(0, valor)) : 0;
    if (aceito[nome]) countOps(nome, aceito[nome]);
  }
  return {ok: true, aceito};
}

export async function getUsage(env) {
  ultimoEnv = env;
  await carregaPersistido(env);
  const e = garanteEstado();
  flush(env).catch(() => {});
  const inicio = inicioDoDiaDeCota();
  const resultado = {estimado: true,
    renovaEm: new Date(inicio.getTime() + 86400000).toISOString(),
    atualizadoEm: new Date().toISOString()};
  resultado.cloudflare = await cloudUsage(env).catch(() => ({})); // real, contado no D1
  resultado.cloudflareReal = true;
  for (const [nome, limite] of Object.entries(LIMITES)) {
    const usado = e.contadores[nome];
    resultado[nome] = {usado, limite, percentual: Math.min(100, Math.round(usado / limite * 100))};
  }
  return resultado;
}
