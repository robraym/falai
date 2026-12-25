import test from "node:test";
import assert from "node:assert/strict";
import {setPresence, getPresence, setTyping, getTyping, putMedia, getMedia} from "../src/cloud.js";

function kv() {
  const m = new Map();
  return {async put(k, v) { m.set(k, v); },
    async get(k, type) { const v = m.get(k); if (v === undefined) return null;
      return type === "json" ? JSON.parse(v) : v; },
    async list({prefix}) { return {keys: [...m.keys()].filter(k => k.startsWith(prefix)).map(name => ({name}))}; }};
}
test("presença online/offline e digitando no KV", async () => {
  const env = {CACHE: kv()};
  await setPresence(env, "u1", "d1", true);
  assert.equal((await getPresence(env, "u1")).online, true);
  await setPresence(env, "u1", "d1", false);
  const p = await getPresence(env, "u1");
  assert.equal(p.online, false); assert.ok(p.lastSeen > 0);
  await setTyping(env, "c1", "u1", true);
  assert.equal((await getTyping(env, "c1", "u1")).typing, true);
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
test("presença/digitando juntam KV e Firestore da 2.9", async () => {
  const env = {CACHE: kv()};
  const writes = [];
  const db = {
    write: (path, data) => ({path, data}),
    async commit(w) { writes.push(...w); },
    async list() { return {documents: [{data: {active: false, updatedAt: new Date(Date.now() - 120000)}}]}; },
    async get() { return {data: {active: true, updatedAt: new Date()}}; },
  };
  const p = await getPresence(env, "u2", db); // só Firestore (2.9): visto há 2 min
  assert.equal(p.online, false); assert.ok(Date.now() - p.lastSeen >= 119000);
  await setPresence(env, "u2", "d1", true, db); // espelha p/ 2.9 enxergar
  assert.equal(writes[0].path, "presence/u2/sessions/d1");
  const chat = "a".repeat(64);
  assert.equal((await getTyping(env, chat, "u2", db)).typing, true);
  await setTyping(env, chat, "u2", true, db);
  assert.equal(writes[1].path, `chats/${chat}/typing/u2`);
});
