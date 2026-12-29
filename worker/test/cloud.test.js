import test from "node:test";
import assert from "node:assert/strict";
import {setPresence, getPresence, setTyping, getTyping, putMedia, getMedia} from "../src/cloud.js";

function kv() {
  const m = new Map(), calls = {put: 0, get: 0, list: 0};
  return {m, calls,
    async put(k, v) { calls.put++; m.set(k, v); },
    async get(k, type) { calls.get++; const v = m.get(k); if (v === undefined) return null;
      return type === "json" ? JSON.parse(v) : v; },
    async list({prefix}) { calls.list++; return {keys: [...m.keys()].filter(k => k.startsWith(prefix)).map(name => ({name}))}; }};
}
// D1 falso mínimo: entende só as consultas de cloud.js (presença/digitando/ops).
function d1() {
  const presence = new Map(), typing = new Map(), ops = new Map();
  const stmt = (sql, args = []) => ({sql, args, bind(...a) { return stmt(sql, a); },
    async run() { exec(this); return {}; },
    async all() { return {results: exec(this)}; }});
  function exec({sql, args}) {
    if (sql.startsWith("CREATE")) return [];
    if (sql.includes("INSERT INTO ops")) { ops.set(args[1], (ops.get(args[1]) || 0) + args[2]); return []; }
    if (sql.includes("INSERT INTO presence")) { presence.set(args[0] + ":" + args[1], {active: args[2], at: args[3]}); return []; }
    if (sql.includes("INSERT INTO typing")) { typing.set(args[0] + ":" + args[1], {active: args[2], at: args[3]}); return []; }
    if (sql.includes("FROM presence")) {
      const rows = [...presence.entries()].filter(([k]) => k.startsWith(args[0] + ":")).map(([, v]) => v);
      return [{lastSeen: rows.length ? Math.max(...rows.map(r => r.at)) : null,
        lastActive: rows.some(r => r.active) ? Math.max(...rows.filter(r => r.active).map(r => r.at)) : null}];
    }
    if (sql.includes("FROM typing")) { const v = typing.get(args[0] + ":" + args[1]); return v ? [v] : []; }
    throw new Error("SQL não suportado no fake: " + sql);
  }
  return {presence, typing, ops,
    prepare: sql => stmt(sql),
    async batch(stmts) { return stmts.map(s => ({results: exec(s)})); }};
}
const chat = "a".repeat(64);
test("presença online/offline e digitando no D1, sem gravar no KV", async () => {
  const env = {DB: d1(), CACHE: kv()};
  await setPresence(env, "u1", "d1", true);
  assert.equal((await getPresence(env, "u1")).online, true);
  await setPresence(env, "u1", "d2", true); // segundo aparelho
  await setPresence(env, "u1", "d1", false);
  assert.equal((await getPresence(env, "u1")).online, true); // d2 continua online
  await setPresence(env, "u1", "d2", false);
  const p = await getPresence(env, "u1");
  assert.equal(p.online, false); assert.ok(p.lastSeen > 0);
  await setTyping(env, chat, "u1", true);
  assert.equal((await getTyping(env, chat, "u1")).typing, true);
  await setTyping(env, chat, "u1", false);
  assert.equal((await getTyping(env, chat, "u1")).typing, false);
  assert.equal(env.CACHE.calls.put, 0); // nada de presença/digitando no KV
  assert.ok(env.DB.ops.get("d1Writes") >= 6);
});
test("digitando velho no D1 não acende", async () => {
  const env = {DB: d1(), CACHE: kv()};
  env.DB.typing.set(chat + ":u1", {active: 1, at: Date.now() - 9000});
  assert.equal((await getTyping(env, chat, "u1")).typing, false);
});
test("presença legada no KV vale enquanto aparelho não grava no D1", async () => {
  const env = {DB: d1(), CACHE: kv()};
  const at = Date.now() - 120000;
  env.CACHE.m.set("presence:u9:d1", JSON.stringify({active: false, at}));
  const p = await getPresence(env, "u9");
  assert.equal(p.online, false); assert.equal(p.lastSeen, at);
  await setPresence(env, "u9", "d1", true); // migrou: D1 manda, KV não é mais lido
  const lists = env.CACHE.calls.list;
  assert.equal((await getPresence(env, "u9")).online, true);
  assert.equal(env.CACHE.calls.list, lists);
});
test("mídia foto/áudio no KV", async () => {
  const env = {MEDIA: kv()};
  await putMedia(env, "c_m", new Uint8Array([1, 2, 3]), {});
  assert.deepEqual([...await getMedia(env, "c_m")], [1, 2, 3]);
});
test("sem bindings não quebra", async () => {
  assert.equal((await getPresence({}, "u")).online, false);
  assert.equal(await getMedia({}, "x"), null);
});
test("presença/digitando juntam D1 e Firestore da 2.9", async () => {
  const env = {DB: d1(), CACHE: kv()};
  const writes = [];
  let lists = 0;
  const db = {
    write: (path, data) => ({path, data}),
    async commit(w) { writes.push(...w); },
    async list() { lists++; return {documents: [{data: {active: false, updatedAt: new Date(Date.now() - 120000)}}]}; },
    async get() { return {data: {active: true, updatedAt: new Date()}}; },
  };
  const p = await getPresence(env, "u2", db); // só Firestore (2.9): visto há 2 min
  assert.equal(p.online, false); assert.ok(Date.now() - p.lastSeen >= 119000);
  await getPresence(env, "u2", db); // consulta de 5s reaproveita a lista por 15s
  assert.equal(lists, 1);
  await setPresence(env, "u2", "d1", true, db); // espelha p/ 2.9 enxergar
  assert.equal(writes[0].path, "presence/u2/sessions/d1");
  assert.equal((await getPresence(env, "u2", db)).online, true);
  assert.equal((await getTyping(env, chat, "u2", db)).typing, true);
  await setTyping(env, chat, "u2", true, db);
  assert.equal(writes[1].path, `chats/${chat}/typing/u2`);
  assert.equal(env.CACHE.calls.put, 0);
});
