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
