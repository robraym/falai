// Cloudflare (menor custo): texto e presença/digitando no D1, foto/áudio/
// vídeo no KV (R2 não ativado na conta — pediria painel/cartão). Presença no
// KV comia a cota de 1.000 gravações/dia (heartbeat a cada 30s) e podia
// travar mídia; no D1 a cota é 100 mil/dia. Firestore fica só login/base
// atual durante a transição: tudo aqui é espelho não-bloqueante, falha
// nunca quebra o envio atual.
let schemaReady;
export function ensureSchema(env) {
  if (!env?.DB) return Promise.resolve(false);
  schemaReady ??= env.DB.batch([
    env.DB.prepare("CREATE TABLE IF NOT EXISTS messages(chat_id TEXT, message_id TEXT, sender_id TEXT, kind TEXT, text TEXT, created_at INTEGER, PRIMARY KEY(chat_id,message_id))"),
    env.DB.prepare("CREATE TABLE IF NOT EXISTS ops(day TEXT, name TEXT, count INTEGER, PRIMARY KEY(day,name))"),
    env.DB.prepare("CREATE INDEX IF NOT EXISTS messages_chat_time ON messages(chat_id,created_at)"),
    env.DB.prepare("CREATE TABLE IF NOT EXISTS presence(uid TEXT, device_id TEXT, active INTEGER, at INTEGER, PRIMARY KEY(uid,device_id))"),
    env.DB.prepare("CREATE TABLE IF NOT EXISTS typing(chat_id TEXT, uid TEXT, active INTEGER, at INTEGER, PRIMARY KEY(chat_id,uid))"),
  ]).then(() => true).catch(() => { schemaReady = undefined; return false; });
  return schemaReady;
}
const day = () => new Date().toISOString().slice(0, 10);
const opsStmt = (env, name, n = 1) => env.DB.prepare(
  "INSERT INTO ops(day,name,count) VALUES(?,?,?) ON CONFLICT(day,name) DO UPDATE SET count=count+excluded.count")
  .bind(day(), name, n);
export async function countCloudOp(env, name, n = 1) {
  if (!await ensureSchema(env)) return;
  await opsStmt(env, name, n).run().catch(() => {});
}
export async function mirrorMessage(env, m) {
  if (!await ensureSchema(env)) return false;
  await env.DB.prepare("INSERT OR IGNORE INTO messages VALUES(?,?,?,?,?,?)")
    .bind(m.chatId, m.messageId, m.senderId, m.kind || "message", m.text || "", Date.now()).run();
  await countCloudOp(env, "d1Writes");
  return true;
}
export async function listMessages(env, chatId, limit = 100) {
  if (!await ensureSchema(env)) return [];
  const r = await env.DB.prepare("SELECT message_id AS messageId,sender_id AS senderId,kind,text,created_at AS createdAt FROM messages WHERE chat_id=? ORDER BY created_at DESC LIMIT ?")
    .bind(chatId, Math.min(200, limit)).all();
  await countCloudOp(env, "d1Reads", r.results.length);
  return r.results.reverse();
}
export async function putMedia(env, key, bytes, metadata) {
  if (!env?.MEDIA) return false;
  await env.MEDIA.put(key, bytes, {expirationTtl: 86400, metadata});
  await countCloudOp(env, "kvWrites");
  return true;
}
export async function getMedia(env, key) {
  if (!env?.MEDIA) return null;
  const v = await env.MEDIA.get(key, "arrayBuffer");
  if (v) await countCloudOp(env, "kvReads");
  return v ? new Uint8Array(v) : null;
}
// Presença/digitando no D1: online = heartbeat <70s, digitando <8s (mesmas
// regras de sempre). Espelho/leitura também no Firestore (igual à 2.9): quem
// está na 2.9 só grava lá e só lê de lá; sem juntar os dois, o selinho
// offline/visto sumia entre versões. KV só como reserva se o D1 falhar e
// leitura do legado enquanto o aparelho ainda não gravou no D1.
const safeId = v => typeof v === "string" && /^[A-Za-z0-9_-]{1,128}$/.test(v);
const safeChat = v => typeof v === "string" && /^[a-f0-9]{64}$/.test(v);
const timeMs = v => v instanceof Date ? v.getTime() : (typeof v === "number" ? v : 0);
// O app consulta presença a cada 5s; a parte do Firestore (lista de sessões)
// fica 15s em memória para não gastar leitura a cada consulta. O selinho no
// app também ouve o Firestore em tempo real e a parte do D1 é sempre fresca.
const firestorePresenceCache = new Map();
export async function setPresence(env, uid, deviceId, active, db) {
  const at = Date.now();
  let saved = false;
  if (env?.DB && safeId(uid) && safeId(deviceId) && await ensureSchema(env)) {
    saved = await env.DB.batch([
      env.DB.prepare("INSERT INTO presence(uid,device_id,active,at) VALUES(?,?,?,?) ON CONFLICT(uid,device_id) DO UPDATE SET active=excluded.active,at=excluded.at")
        .bind(uid, deviceId, active ? 1 : 0, at),
      opsStmt(env, "d1Writes"),
    ]).then(() => true).catch(() => false);
  }
  if (!saved && env?.CACHE) {
    await env.CACHE.put(`presence:${uid}:${deviceId}`, JSON.stringify({active: !!active, at}), {expirationTtl: 604800});
    await countCloudOp(env, "kvWrites");
  }
  firestorePresenceCache.delete(uid);
  if (db && safeId(uid) && safeId(deviceId)) {
    await db.commit([db.write(`presence/${uid}/sessions/${deviceId}`, {active: !!active, updatedAt: new Date(at)})]).catch(() => {});
  }
  return {ok: true};
}
export async function getPresence(env, uid, db) {
  let lastSeen = 0, lastActive = 0, fromD1 = false;
  if (env?.DB && safeId(uid) && await ensureSchema(env)) {
    const rows = await env.DB.batch([
      env.DB.prepare("SELECT MAX(at) AS lastSeen, MAX(CASE WHEN active=1 THEN at END) AS lastActive FROM presence WHERE uid=?").bind(uid),
      opsStmt(env, "d1Reads"),
    ]).then(r => r[0].results).catch(() => []);
    if (rows[0]?.lastSeen) {
      fromD1 = true;
      lastSeen = rows[0].lastSeen;
      if (rows[0].lastActive && rows[0].lastActive <= Date.now() + 5000) lastActive = rows[0].lastActive;
    }
  }
  if (!fromD1 && env?.CACHE) { // legado: aparelho ainda não gravou no D1
    const list = await env.CACHE.list({prefix: `presence:${uid}:`});
    for (const k of list.keys) {
      const v = await env.CACHE.get(k.name, "json").catch(() => null);
      if (!v) continue;
      lastSeen = Math.max(lastSeen, v.at || 0);
      if (v.active) lastActive = Math.max(lastActive, v.at || 0);
    }
    await countCloudOp(env, "kvReads", list.keys.length);
  }
  if (db && safeId(uid)) {
    let cached = firestorePresenceCache.get(uid);
    if (!cached || cached.expires <= Date.now()) {
      cached = {lastSeen: 0, lastActive: 0, expires: Date.now() + 15000};
      const docs = await db.list(`presence/${uid}/sessions`).then(r => r.documents).catch(() => []);
      for (const doc of docs) {
        const at = timeMs(doc.data?.updatedAt);
        if (!at) continue;
        cached.lastSeen = Math.max(cached.lastSeen, at);
        if (doc.data.active && at <= Date.now() + 5000) cached.lastActive = Math.max(cached.lastActive, at);
      }
      firestorePresenceCache.set(uid, cached);
    }
    lastSeen = Math.max(lastSeen, cached.lastSeen);
    lastActive = Math.max(lastActive, cached.lastActive);
  }
  return {online: lastActive > 0 && Date.now() - lastActive < 70000, lastSeen, lastActive};
}
export async function setTyping(env, chatId, uid, active, db) {
  const at = Date.now();
  let saved = false;
  if (env?.DB && safeChat(chatId) && safeId(uid) && await ensureSchema(env)) {
    saved = await env.DB.batch([
      env.DB.prepare("INSERT INTO typing(chat_id,uid,active,at) VALUES(?,?,?,?) ON CONFLICT(chat_id,uid) DO UPDATE SET active=excluded.active,at=excluded.at")
        .bind(chatId, uid, active ? 1 : 0, at),
      opsStmt(env, "d1Writes"),
    ]).then(() => true).catch(() => false);
  }
  if (!saved && env?.CACHE) await env.CACHE.put(`typing:${chatId}:${uid}`, JSON.stringify({active: !!active, at}), {expirationTtl: 60});
  if (db && safeChat(chatId) && safeId(uid)) {
    await db.commit([db.write(`chats/${chatId}/typing/${uid}`, {active: !!active, updatedAt: new Date(at)})]).catch(() => {});
  }
  return {ok: true};
}
export async function getTyping(env, chatId, uid, db) {
  if (env?.DB && safeChat(chatId) && safeId(uid) && await ensureSchema(env)) {
    const rows = await env.DB.batch([
      env.DB.prepare("SELECT active,at FROM typing WHERE chat_id=? AND uid=?").bind(chatId, uid),
      opsStmt(env, "d1Reads"),
    ]).then(r => r[0].results).catch(() => []);
    const v = rows[0];
    if (v?.active && Date.now() - v.at < 8000 && v.at <= Date.now() + 5000) return {typing: true};
  } else if (env?.CACHE) {
    const v = await env.CACHE.get(`typing:${chatId}:${uid}`, "json").catch(() => null);
    if (v?.active && Date.now() - v.at < 8000) return {typing: true};
  }
  if (db && safeChat(chatId) && safeId(uid)) {
    const doc = await db.get(`chats/${chatId}/typing/${uid}`).catch(() => null);
    const at = timeMs(doc?.data?.updatedAt);
    if (doc?.data?.active && at && Date.now() - at < 8000 && at <= Date.now() + 5000) return {typing: true};
  }
  return {typing: false};
}
export async function cloudUsage(env) {
  const limites = {d1Writes: 100000, d1Reads: 5000000, kvWrites: 1000, kvReads: 100000, workerRequests: 100000};
  const out = {};
  let rows = [];
  if (await ensureSchema(env)) rows = (await env.DB.prepare("SELECT name,count FROM ops WHERE day=?").bind(day()).all().catch(() => ({results: []}))).results;
  const map = Object.fromEntries(rows.map(r => [r.name, r.count]));
  for (const [name, limite] of Object.entries(limites)) {
    const usado = map[name] || 0;
    out[name] = {usado, limite, percentual: Math.min(100, Math.round(usado / limite * 100))};
  }
  return out; // contagem real das operações feitas pelo Worker
}
