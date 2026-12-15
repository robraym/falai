import {test} from "node:test";
import assert from "node:assert/strict";
import {persistMessage} from "../src/service.js";
import {processPessoaAttention} from "../src/pessoa-attention.js";
import {PESSOA_UID} from "../src/pessoa.js";
import {chatId} from "../src/validation.js";

async function fixture() {
  const id = await chatId(PESSOA_UID, "alice"), path = `pessoaAttention/${id}`;
  const records = new Map([[`chats/${id}`, {members: [PESSOA_UID, "alice"], timerHours: 0}]]);
  const get = async key => records.has(key) ? {path: key, data: structuredClone(records.get(key))} : null;
  const db = {get, transaction: async action => {
    const writes = [];
    const result = await action({get, getAll: keys => Promise.all(keys.map(get)),
      set: (key, value) => writes.push({key, value: structuredClone(value)}),
      delete: key => writes.push({key, remove: true})});
    for (const write of writes) write.remove ? records.delete(write.key) : records.set(write.key, write.value);
    return result;
  }};
  return {id, path, records, db};
}

test("Pessoa messages do not schedule an automatic attention reminder", async () => {
  const f = await fixture();
  await persistMessage(f.db, PESSOA_UID, {chatId: f.id, messageId: crypto.randomUUID(), text: "Olá!"});
  assert.equal(f.records.has(f.path), false);
});

test("a due reminder from an older version is removed without sending a nudge", async () => {
  const f = await fixture(), sent = [];
  f.records.set(f.path, {chatId: f.id, sourceId: crypto.randomUUID(), nudgeId: crypto.randomUUID(), nextAt: new Date(0)});
  assert.equal(await processPessoaAttention(f.db, {}, f.path, async (...args) => sent.push(args), new Date()), null);
  assert.equal(f.records.has(f.path), false);
  assert.equal(sent.length, 0);
  assert.equal([...f.records.values()].some(value => value.kind === "nudge"), false);
});

test("a reminder not yet due is left for safe later cleanup", async () => {
  const f = await fixture();
  f.records.set(f.path, {nextAt: new Date(Date.now() + 60000)});
  await processPessoaAttention(f.db, {}, f.path, null, new Date());
  assert.equal(f.records.has(f.path), true);
});
