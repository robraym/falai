import {test} from "node:test";
import assert from "node:assert/strict";
import {persistMessage, sendNudge} from "../src/service.js";
import {processPessoaAttention, PESSOA_ATTENTION_DELAY_MS} from "../src/pessoa-attention.js";
import {PESSOA_UID, PESSOA_ADMIN_EMAIL} from "../src/pessoa.js";
import {chatId} from "../src/validation.js";

async function fixture(bot = true) {
  const sender = bot ? PESSOA_UID : "bob", id = await chatId(sender, "alice");
  const records = new Map([
    [`chats/${id}`, {members: [sender, "alice"], timerHours: 12}],
    ["pessoaAdmin/account", {uid: "admin", botUid: PESSOA_UID}],
    ["users/admin", {email: PESSOA_ADMIN_EMAIL}],
    [`users/${PESSOA_UID}`, {system: "pessoa"}]
  ]);
  const get = async path => records.has(path) ? {path, data: structuredClone(records.get(path))} : null;
  let queue = Promise.resolve();
  const db = {get, transaction(action) {
    const run = queue.then(async () => {
      const writes = [];
      const result = await action({get, getAll: paths => Promise.all(paths.map(get)),
        set: (path, data) => writes.push({path, data: structuredClone(data)}),
        delete: path => writes.push({path, remove: true})});
      for (const write of writes) write.remove ? records.delete(write.path) : records.set(write.path, write.data);
      return result;
    }); queue = run.catch(() => {}); return run;
  }};
  const send = (uid = sender) => persistMessage(db, uid, {chatId: id, messageId: crypto.randomUUID(), text: "Olá!"});
  const source = await send();
  const path = `pessoaAttention/${id}`, pending = records.get(path);
  const due = pending && new Date(pending.nextAt.getTime() + 1);
  const pushes = [], push = async (...args) => pushes.push(args[2]);
  return {db, records, id, source, path, pending, due, push, pushes, send,
    process: now => processPessoaAttention(db, {}, path, push, now || due)};
}

test("one automatic nudge after five unanswered minutes, using normal push and retention", async () => {
  const f = await fixture();
  assert.equal(f.pending.nextAt - f.pending.createdAt, PESSOA_ATTENTION_DELAY_MS);
  assert.equal(await f.process(new Date(f.pending.nextAt - 1)), null);
  const result = await f.process();
  const nudge = f.records.get(`chats/${f.id}/messages/${result.messageId}`);
  assert.equal(nudge.senderId, PESSOA_UID); assert.equal(nudge.kind, "nudge");
  assert.equal(nudge.expiresAt - nudge.createdAt, 12 * 3600000);
  const outbox = f.records.get(`notificationOutbox/${result.jobId}`);
  assert.equal(outbox.event, "nudge"); assert.equal(outbox.recipientId, "alice");
  assert.deepEqual(f.pushes, [`notificationOutbox/${result.jobId}`]);
  assert.equal(f.records.has(f.path), false); assert.equal(await f.process(), null);
  assert.equal([...f.records.keys()].some(path => path.startsWith("pessoaAiUsage/")), false);
});

test("viewing the message does not count as answering", async () => {
  const f = await fixture();
  f.records.get(`chats/${f.id}/messages/${f.source.messageId}`).readAt = new Date();
  assert.ok((await f.process()).jobId);
});

for (const action of ["reply", "nudge"]) test(`human ${action} cancels the pending reminder`, async () => {
  const f = await fixture();
  if (action === "reply") await f.send("alice");
  else await sendNudge(f.db, {uid: "alice"}, {chatId: f.id, messageId: crypto.randomUUID()});
  assert.equal(f.records.has(f.path), false); assert.equal(await f.process(), null);
});

test("newer bot message replaces the reminder and concurrent workers send only one nudge", async () => {
  const f = await fixture(), next = await f.send();
  const pending = f.records.get(f.path);
  assert.equal(pending.sourceId, next.messageId); assert.notEqual(pending.nudgeId, f.pending.nudgeId);
  const due = new Date(pending.nextAt.getTime() + 1);
  await Promise.all([f.process(due), f.process(due)]);
  assert.equal([...f.records.values()].filter(v => v.senderId === PESSOA_UID && v.kind === "nudge").length, 1);
  assert.equal(f.records.get(`quotas/${PESSOA_UID}_nudges`).count, 1);
});

for (const reason of ["archived", "cleared", "hidden", "deleted", "expired", "reaction", "identity"])
  test(`${reason} cancels automatic attention`, async () => {
    const f = await fixture(), chat = f.records.get(`chats/${f.id}`);
    const message = f.records.get(`chats/${f.id}/messages/${f.source.messageId}`);
    if (reason === "archived") chat.archivedFor = ["alice"];
    if (reason === "cleared") chat.clearedBefore = {alice: f.due};
    if (reason === "hidden") message.hiddenFor = ["alice"];
    if (reason === "deleted") message.deletedForAll = true;
    if (reason === "expired") message.expiresAt = new Date(f.due - 1);
    if (reason === "reaction") message.reactions = {alice: "👍"};
    if (reason === "identity") f.records.get("users/admin").email = "other@example.com";
    assert.equal(await f.process(), null); assert.equal(f.records.has(f.path), false);
    assert.equal(f.pushes.length, 0);
  });

test("stale processor cannot erase a newer reminder", async () => {
  const f = await fixture(), get = f.db.get;
  let next;
  f.db.get = async path => {
    const old = await get(path);
    if (path === f.path && !next) next = await f.send();
    return old;
  };
  assert.equal(await f.process(), null);
  assert.equal(f.records.get(f.path).sourceId, next.messageId);
});

test("ordinary conversations do not schedule automatic attention", async () => {
  const f = await fixture(false);
  assert.equal(f.records.has(f.path), false);
});
