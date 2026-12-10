import {test} from "node:test";
import assert from "node:assert/strict";
import {sendNudge} from "../src/service.js";
import {processPessoaNudge, pessoaNudgeTiming} from "../src/pessoa-nudge.js";
import {PESSOA_UID, PESSOA_ADMIN_EMAIL} from "../src/pessoa.js";
import {chatId} from "../src/validation.js";

async function fixture(bot = true, hours = 0) {
  const user = {uid: "alice"}, recipient = bot ? PESSOA_UID : "bob", id = await chatId(user.uid, recipient);
  const records = new Map([
    [`chats/${id}`, {members: [user.uid, recipient], timerHours: hours}],
    ["pessoaAdmin/account", {uid: "admin", botUid: PESSOA_UID}],
    ["users/admin", {email: PESSOA_ADMIN_EMAIL}],
    [`users/${PESSOA_UID}`, {system: "pessoa"}],
    ["pessoaAdmin/ai", {enabled: false}]
  ]);
  let queue = Promise.resolve(); const reads = [];
  const get = async path => { reads.push(path); return records.has(path) ? {path, data: structuredClone(records.get(path))} : null; };
  const db = {records, get, transaction(action) {
    const run = queue.then(async () => {
      const writes = [];
      const result = await action({get, getAll: paths => Promise.all(paths.map(get)),
        set: (path, data) => writes.push({path, data: structuredClone(data)}), delete: path => writes.push({path, remove: true})});
      for (const write of writes) write.remove ? records.delete(write.path) : records.set(write.path, write.data);
      return result;
    }); queue = run.catch(() => {}); return run;
  }};
  return {db, reads, user, input: {chatId: id, messageId: crypto.randomUUID()}};
}
async function finish(f, result, onWait = () => {}, push = async () => {}) {
  let now = new Date(); const waits = [];
  await processPessoaNudge(f.db, {}, result.pessoaNudgeJob, push, {
    now: () => now, wait: async ms => { waits.push(ms); await onWait(waits.length, ms); now = new Date(now.getTime() + ms); }
  }); return waits;
}
const replies = f => [...f.db.records.values()].filter(value => value.senderId === PESSOA_UID);

test("Pessoa reacts and answers a nudge even with AI disabled, without consuming its daily allowance", async () => {
  const f = await fixture(); const result = await sendNudge(f.db, f.user, f.input); await finish(f, result);
  const nudge = f.db.records.get(`chats/${f.input.chatId}/messages/${f.input.messageId}`);
  assert.equal(nudge.reactions[PESSOA_UID], "😮");
  assert.ok(nudge.deliveredAt instanceof Date); assert.ok(nudge.readAt instanceof Date);
  assert.equal(nudge.unreadTracked, false); assert.equal(replies(f).length, 1);
  assert.ok(replies(f)[0].createdAt >= nudge.createdAt);
  assert.equal(f.db.records.get(`notificationOutbox/${f.input.chatId}_${nudge.pessoaReplyId}`).recipientId, f.user.uid);
  assert.equal(f.db.records.has(`notificationOutbox/${f.input.chatId}_${f.input.messageId}`), false);
  assert.equal([...f.db.records.keys()].some(path => path.startsWith("pessoaAiUsage/")), false);
  const summary = f.db.records.get(`chats/${f.input.chatId}`);
  assert.equal(summary.lastSenderId, PESSOA_UID); assert.equal(summary.unreadCounts.alice, 1);
  assert.equal(summary.unreadCounts[PESSOA_UID], undefined);
});
test("concurrent retries create one reaction, reply and outgoing notification", async () => {
  const f = await fixture();
  const results = await Promise.all([sendNudge(f.db, f.user, f.input), sendNudge(f.db, f.user, f.input)]);
  assert.equal(results[0].pessoaNudgeJob, results[1].pessoaNudgeJob);
  await Promise.all(results.map(result => finish(f, result))); assert.equal(replies(f).length, 1);
  assert.equal(f.db.records.get("quotas/alice_nudges").count, 1);
  assert.equal([...f.db.records.keys()].filter(path => path.startsWith("notificationOutbox/")).length, 1);
});
test("nudge and reply both respect a 12-hour conversation timer", async () => {
  const f = await fixture(true, 12); const result = await sendNudge(f.db, f.user, f.input); await finish(f, result);
  const nudge = f.db.records.get(`chats/${f.input.chatId}/messages/${f.input.messageId}`), reply = replies(f)[0];
  for (const message of [nudge, reply]) assert.equal(message.expiresAt - message.createdAt, 12 * 3600000);
  assert.equal([...f.db.records.keys()].filter(path => path.startsWith("messageExpiry/")).length, 2);
});
test("cooldown and authorization cannot create additional bot answers", async () => {
  const f = await fixture(); const result = await sendNudge(f.db, f.user, f.input); await finish(f, result);
  await assert.rejects(sendNudge(f.db, f.user, {...f.input, messageId: crypto.randomUUID()}), {code: "nudge-cooldown"});
  await assert.rejects(sendNudge(f.db, {uid: "mallory"}, {...f.input, messageId: crypto.randomUUID()}), {code: "permission-denied"});
  assert.equal(replies(f).length, 1);
});
test("ordinary nudges keep their original behavior and never read bot settings", async () => {
  const f = await fixture(false); const result = await sendNudge(f.db, f.user, f.input);
  const message = f.db.records.get(`chats/${f.input.chatId}/messages/${f.input.messageId}`);
  assert.equal(message.reactions, undefined); assert.equal(message.readAt, undefined);
  assert.equal(f.db.records.get(`notificationOutbox/${result.jobId}`).event, "nudge");
  assert.equal(f.reads.some(path => path.startsWith("pessoaAdmin/") || path === `users/${PESSOA_UID}`), false);
});
test("invalid system identity cannot impersonate Fernando Pessoa", async () => {
  const f = await fixture(); f.db.records.set(`users/${PESSOA_UID}`, {system: "other"});
  await sendNudge(f.db, f.user, f.input); assert.equal(replies(f).length, 0);
});
test("a nudge pauses before reacting, then shows typing before publishing the answer", async () => {
  const f = await fixture(), result = await sendNudge(f.db, f.user, f.input);
  assert.equal(replies(f).length, 0);
  const originalPath = `chats/${f.input.chatId}/messages/${f.input.messageId}`;
  assert.equal(f.db.records.get(originalPath).reactions, undefined);
  assert.equal(f.db.records.get(originalPath).readAt, undefined);
  const waits = await finish(f, result, step => {
    assert.equal(replies(f).length, 0);
    if (step === 2) {
      assert.equal(f.db.records.get(originalPath).reactions[PESSOA_UID], "😮");
      assert.ok(f.db.records.get(originalPath).readAt instanceof Date);
      assert.equal(f.db.records.get(`chats/${f.input.chatId}/typing/${PESSOA_UID}`).active, true);
    }
  });
  assert.equal(waits.length, 2); assert.ok(waits[0] >= 1500); assert.ok(waits[1] >= 2000);
  assert.equal(replies(f).length, 1);
  assert.equal(f.db.records.get(`chats/${f.input.chatId}/typing/${PESSOA_UID}`).active, false);
  assert.equal(f.db.records.get(`presence/${PESSOA_UID}/sessions/nudge-${f.input.chatId}`).active, false);
});
test("typing time follows answer length and availability varies between nudges", () => {
  const short = pessoaNudgeTiming("Olá", "0000"), long = pessoaNudgeTiming("a".repeat(150), "0000");
  assert.ok(long.typing > short.typing); assert.ok(long.typing <= 6000);
  assert.notEqual(short.pause, pessoaNudgeTiming("Olá", "1111").pause);
});
test("deleting the nudge or clearing the conversation while typing cancels the answer", async () => {
  for (const action of ["delete", "clear"]) {
    const f = await fixture(), result = await sendNudge(f.db, f.user, f.input);
    await finish(f, result, step => {
      if (step !== 2) return;
      if (action === "delete") f.db.records.get(`chats/${f.input.chatId}/messages/${f.input.messageId}`).deletedForAll = true;
      else f.db.records.get(`chats/${f.input.chatId}`).clearedBefore = {alice: new Date(Date.now() + 20000)};
    });
    assert.equal(replies(f).length, 0); assert.ok(f.db.records.get(result.pessoaNudgeJob).finishedAt);
    assert.equal(f.db.records.get(`chats/${f.input.chatId}/typing/${PESSOA_UID}`).active, false);
  }
});
test("another active answer keeps its typing indicator", async () => {
  const f = await fixture(), result = await sendNudge(f.db, f.user, f.input);
  const path = `chats/${f.input.chatId}/typing/${PESSOA_UID}`;
  f.db.records.set(path, {active: true, jobId: "other-answer", updatedAt: new Date()});
  await finish(f, result);
  assert.equal(f.db.records.get(path).active, true); assert.equal(f.db.records.get(path).jobId, "other-answer");
});
test("a transient delivery error releases typing and retries with the same answer ID", async () => {
  const f = await fixture(), result = await sendNudge(f.db, f.user, f.input);
  const transaction = f.db.transaction.bind(f.db); let fail = true;
  f.db.transaction = action => transaction(tx => action({...tx, set(path, data, ...options) {
    if (fail && path.startsWith(`chats/${f.input.chatId}/messages/`) && data.senderId === PESSOA_UID) {
      fail = false; throw Object.assign(new Error("temporary"), {code: "unavailable"});
    }
    tx.set(path, data, ...options);
  }}));
  const replyId = f.db.records.get(result.pessoaNudgeJob).replyId;
  await assert.rejects(finish(f, result), {code: "unavailable"});
  assert.equal(f.db.records.get(`chats/${f.input.chatId}/typing/${PESSOA_UID}`).active, false);
  assert.equal(f.db.records.get(result.pessoaNudgeJob).finishedAt, undefined);
  await finish(f, result); assert.equal(replies(f).length, 1);
  assert.ok(f.db.records.has(`chats/${f.input.chatId}/messages/${replyId}`));
});
test("a push failure leaves a durable notification without generating another answer", async () => {
  const f = await fixture(), result = await sendNudge(f.db, f.user, f.input);
  await assert.rejects(finish(f, result, () => {}, async () => { throw new Error("push offline"); }));
  await finish(f, result); assert.equal(replies(f).length, 1);
  assert.equal([...f.db.records.keys()].filter(path => path.startsWith("notificationOutbox/")).length, 1);
});
