// Cloudflare (menor custo): texto no D1, foto/áudio/vídeo no KV (R2 não
// ativado na conta — pediria painel/cartão), KV também cache/presença.
// Firestore fica só login/base atual durante a transição: tudo aqui é
// espelho não-bloqueante, falha nunca quebra o envio atual.
let schemaReady;
export function ensureSchema(env) {
  if (!env?.DB) return Promise.resolve(false);
  schemaReady ??= env.DB.batch([
    env.DB.prepare("CREATE TABLE IF NOT EXISTS messages(chat_id TEXT, message_id TEXT, sender_id TEXT, kind TEXT, text TEXT, created_at INTEGER, PRIMARY KEY(chat_id,message_id))"),
    env.DB.prepare("CREATE TABLE IF NOT EXISTS ops(day TEXT, name TEXT, count INTEGER, PRIMARY KEY(day,name))"),
    env.DB.prepare("CREATE INDEX IF NOT EXISTS messages_chat_time ON messages(chat_id,created_at)"),
  ]).then(() => true).catch(() => { schemaReady = undefined; return false; });
  return schemaReady;
}
const day = () => new Date().toISOString().slice(0, 10);
export async function countCloudOp(env, name, n = 1) {
  if (!await ensureSchema(env)) return;
  await env.DB.prepare("INSERT INTO ops(day,name,count) VALUES(?,?,?) ON CONFLICT(day,name) DO UPDATE SET count=count+excluded.count")
    .bind(day(), name, n).run().catch(() => {});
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
// Presença/digitando no KV cache: online = heartbeat <70s (mesma regra atual).
// Espelho/leitura também no Firestore (igual à 2.9): quem está na 2.9 só grava
// lá e só lê de lá; sem juntar os dois, o selinho offline/visto sumia entre versões.
const safeId = v => typeof v === "string" && /^[A-Za-z0-9_-]{1,128}$/.test(v);
const safeChat = v => typeof v === "string" && /^[a-f0-9]{64}$/.test(v);
const timeMs = v => v instanceof Date ? v.getTime() : (typeof v === "number" ? v : 0);
export async function setPresence(env, uid, deviceId, active, db) {
  const at = Date.now();
  if (env?.CACHE) {
    await env.CACHE.put(`presence:${uid}:${deviceId}`, JSON.stringify({active: !!active, at}), {expirationTtl: 604800});
    await countCloudOp(env, "kvWrites");
  }
  if (db && safeId(uid) && safeId(deviceId)) {
    await db.commit([db.write(`presence/${uid}/sessions/${deviceId}`, {active: !!active, updatedAt: new Date(at)})]).catch(() => {});
  }
  return {ok: true};
}
export async function getPresence(env, uid, db) {
  let lastSeen = 0, lastActive = 0;
  if (env?.CACHE) {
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
    const docs = await db.list(`presence/${uid}/sessions`).then(r => r.documents).catch(() => []);
    for (const doc of docs) {
      const at = timeMs(doc.data?.updatedAt);
      if (!at) continue;
      lastSeen = Math.max(lastSeen, at);
      if (doc.data.active && at <= Date.now() + 5000) lastActive = Math.max(lastActive, at);
    }
  }
  return {online: lastActive > 0 && Date.now() - lastActive < 70000, lastSeen, lastActive};
}
export async function setTyping(env, chatId, uid, active, db) {
  const at = Date.now();
  if (env?.CACHE) await env.CACHE.put(`typing:${chatId}:${uid}`, JSON.stringify({active: !!active, at}), {expirationTtl: 60});
  if (db && safeChat(chatId) && safeId(uid)) {
    await db.commit([db.write(`chats/${chatId}/typing/${uid}`, {active: !!active, updatedAt: new Date(at)})]).catch(() => {});
  }
  return {ok: true};
}
export async function getTyping(env, chatId, uid, db) {
  const v = env?.CACHE ? await env.CACHE.get(`typing:${chatId}:${uid}`, "json").catch(() => null) : null;
  if (v?.active && Date.now() - v.at < 8000) return {typing: true};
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
