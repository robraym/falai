import {test} from "node:test";
import assert from "node:assert/strict";
import {PESSOA_UID, PESSOA_ADMIN_EMAIL} from "../src/pessoa.js";
import {setPessoaAi, getPessoaAiSettings, queuePessoaReply, processPessoaReply, drainPessoaReplies, PESSOA_AI_MODEL, pessoaTypingDuration} from "../src/pessoa-ai.js";
import {chatId} from "../src/validation.js";
import {persistMessage, quota} from "../src/service.js";
import {dispatchJob} from "../src/push.js";
const NO_WAIT = {wait: async () => {}, random: () => 0};

function database() {
  const records = new Map(); let queue = Promise.resolve(), networkCalls = 0;
  const get = async path => records.has(path) ? {path, data: structuredClone(records.get(path))} : null;
  const apply = writes => { for (const w of writes) w.remove ? records.delete(w.path) : records.set(w.path, structuredClone(w.data)); };
  const getOne = path => { networkCalls++; return get(path); };
  const getMany = paths => { if (paths.length) networkCalls++; return Promise.all(paths.map(get)); };
  return {records, get: getOne, getAll: getMany, networkCalls: () => networkCalls, chargeNetwork: amount => { networkCalls += amount; },
    write: (path, data) => ({path, data}), remove: path => ({path, remove: true}), commit: async writes => { networkCalls++; apply(writes); },
    query: async (collection, filters, order, limit) => { networkCalls++; return [...records.entries()]
      .filter(([path, data]) => path.startsWith(collection + "/") && path.split("/").length === 2
        && filters.every(([field, operator, value]) => operator === "EQUAL" ? data[field] === value : operator === "LESS_THAN_OR_EQUAL" && data[field] instanceof Date && data[field] <= value))
      .sort((a, b) => a[1][order] - b[1][order]).slice(0, limit).map(([path, data]) => ({path, data: structuredClone(data)})); },
    transaction: action => {
      const run = queue.then(async () => {
        networkCalls++;
        const writes = []; const result = await action({get: getOne, getAll: getMany,
          set: (path, data) => writes.push({path, data}), delete: path => writes.push({path, remove: true})});
        networkCalls++; apply(writes); return result;
      }); queue = run.catch(() => {}); return run;
    }};
}
async function fixture(enabled = true) {
  const db = database(), user = {uid: "robson", email: PESSOA_ADMIN_EMAIL};
  const id = await chatId(user.uid, PESSOA_UID);
  db.records.set("users/robson", {email: user.email, name: "Robson"});
  db.records.set(`users/${PESSOA_UID}`, {system: "pessoa", name: "Fernando Pessoa"});
  db.records.set("pessoaAdmin/account", {uid: user.uid, botUid: PESSOA_UID, identityVersion: 2, schedulesVersion: 2});
  db.records.set("pessoaAdmin/ai", {enabled});
  db.records.set(`chats/${id}`, {members: [user.uid, PESSOA_UID], names: {robson: "Robson", [PESSOA_UID]: "Fernando Pessoa"}});
  const input = {chatId: id, messageId: crypto.randomUUID(), text: "Onde você nasceu?"};
  await persistMessage(db, user.uid, input);
  let calls = 0, pushes = 0;
  const env = {AI: {run: async (model, options) => {
    calls++; assert.equal(model, PESSOA_AI_MODEL); assert.equal(options.max_tokens, 256);
    assert.ok(Buffer.byteLength(JSON.stringify(options.messages)) <= 9000);
    return {response: "Nasci em Lisboa, em 13 de junho de 1888."};
  }}};
  const push = async () => { pushes++; };
  return {db, user, input, env, push, calls: () => calls, pushes: () => pushes};
}
const received = f => f.db.records.get(`chats/${f.input.chatId}/messages/${f.input.messageId}`);
const replies = f => [...f.db.records.entries()].filter(([path, data]) => path.startsWith(`chats/${f.input.chatId}/messages/`) && data.senderId === PESSOA_UID);
async function send(f) { const path = await queuePessoaReply(f.db, f.user, f.input); if (path) await processPessoaReply(f.db, f.env, path, f.push, NO_WAIT); return path; }

test("AI is off by default, confirms delivery and does not generate until enabled by the administrator", async () => {
  const f = await fixture(false); f.db.records.delete("pessoaAdmin/ai");
  assert.equal((await getPessoaAiSettings(f.db, f.user)).aiEnabled, false);
  assert.equal(await send(f), null); assert.ok(received(f).deliveredAt); assert.equal(received(f).readAt, undefined);
  assert.equal(f.calls(), 0);
  await assert.rejects(setPessoaAi(f.db, {uid: "other", email: "other@example.com"}, {enabled: true}), {code: "permission-denied"});
  await setPessoaAi(f.db, f.user, {enabled: true});
  assert.equal((await getPessoaAiSettings(f.db, f.user)).aiEnabled, true);
  await send(f); assert.equal(f.calls(), 1); assert.ok(received(f).readAt);
  assert.equal(replies(f).length, 1); assert.equal(f.pushes(), 1);
  assert.equal(f.db.records.get("pessoaAiUsage/robson").count, 1);
});
test("concurrent requests and repeated sends create a single AI answer and consume the quota once", async () => {
  const f = await fixture();
  const paths = await Promise.all([queuePessoaReply(f.db, f.user, f.input), queuePessoaReply(f.db, f.user, f.input)]);
  await Promise.all(paths.map(path => processPessoaReply(f.db, f.env, path, f.push, NO_WAIT)));
  assert.equal(f.calls(), 1); assert.equal(replies(f).length, 1);
  assert.equal(await send(f), null);
});
test("ordinary conversations do not read the bot configuration or consume AI", async () => {
  const f = await fixture();
  assert.equal(await queuePessoaReply({transaction() { throw new Error("unexpected read"); }}, f.user, {...f.input, chatId: "a".repeat(64)}), null);
});
test("photos, audio and bundled GIFs are acknowledged but never sent to the language model", async () => {
  for (const media of [{kind: "image"}, {kind: "audio"}, {text: "[GIF:heart]"}]) {
    const f = await fixture(); Object.assign(received(f), media);
    assert.equal(await send(f), null); assert.equal(f.calls(), 0); assert.ok(received(f).deliveredAt);
  }
});
test("daily limits are atomic, emit one notice and reset with the provider's UTC day", async () => {
  const f = await fixture(); const today = new Date().toISOString().slice(0, 10);
  f.db.records.set("pessoaAiUsage/robson", {day: today, count: 20});
  await send(f); assert.equal(f.calls(), 0); assert.equal(replies(f).length, 1);
  assert.match(replies(f)[0][1].text, /meus escritos/);
  assert.doesNotMatch(replies(f)[0][1].text, /limite|cota|21h|tokens|IA/);
  f.input = {...f.input, messageId: crypto.randomUUID()}; await persistMessage(f.db, f.user.uid, f.input);
  await send(f); assert.equal(replies(f).length, 1);
  f.db.records.set("pessoaAiUsage/robson", {day: "2000-01-01", count: 20});
  f.input = {...f.input, messageId: crypto.randomUUID()}; await persistMessage(f.db, f.user.uid, f.input);
  await send(f); assert.equal(f.calls(), 1);
  assert.equal(f.db.records.get("pessoaAiUsage/robson").count, 1);
});
test("the shared daily ceiling blocks inference even when the individual quota remains available", async () => {
  const f = await fixture(); f.db.records.set("pessoaAiUsage/total", {day: new Date().toISOString().slice(0, 10), count: 60});
  await send(f); assert.equal(f.calls(), 0); assert.match(replies(f)[0][1].text, /meus escritos/);
});

test("only the administrator sees which users exhausted the daily allowance and when quotas reset", async () => {
  const f = await fixture(), now = new Date("2026-11-30T23:30:00Z");
  f.db.records.set("users/reader", {name: "Leitor"});
  f.db.records.set("pessoaAiUsage/reader", {day: "2026-11-30", count: 20});
  f.db.records.set("pessoaAiUsage/old", {day: "2026-11-29", count: 20});
  f.db.records.set("pessoaAiUsage/total", {day: "2026-11-30", count: 60});
  await assert.rejects(getPessoaAiSettings(f.db, {uid: "reader", email: "reader@example.com"}, now), {code: "permission-denied"});
  const settings = await getPessoaAiSettings(f.db, f.user, now);
  assert.equal(settings.aiTotalReached, true);
  assert.equal(settings.aiRemaining, 0);
  assert.equal(settings.aiUsers[0].remaining, 0);
  assert.deepEqual(settings.aiLimitedUsers, [{uid: "reader", name: "Leitor", used: 20}]);
  assert.equal(settings.aiNextResetAt.toISOString(), "2026-12-01T00:00:00.000Z");
  const nextDay = await getPessoaAiSettings(f.db, f.user, new Date("2026-12-01T00:00:01Z"));
  assert.equal(nextDay.aiTotalReached, false); assert.deepEqual(nextDay.aiLimitedUsers, []);
});

test("administrator can inspect consumption and remaining allowance before anyone reaches the cap", async () => {
  const f = await fixture(), today = new Date().toISOString().slice(0, 10);
  f.db.records.set("pessoaAiUsage/robson", {day: today, count: 3, measuredNeurons: 4.5, measuredAttempts: 2});
  f.db.records.set("pessoaAiUsage/total", {day: today, count: 3, measuredNeurons: 4.5, measuredAttempts: 2});
  const settings = await getPessoaAiSettings(f.db, f.user);
  assert.equal(settings.aiRemaining, 57); assert.equal(settings.aiTotalReached, false);
  assert.deepEqual(settings.aiUsers, [{uid: "robson", name: "Robson", used: 3, remaining: 17, measuredNeurons: 4.5, measuredAttempts: 2}]);
  assert.equal(settings.aiMeasuredNeurons, 4.5); assert.equal(settings.aiMeasuredAttempts, 2);
});

test("provider-reported consumption is attributed once to the user without inventing unreported usage", async () => {
  const f = await fixture(), run = f.env.AI.run;
  f.env.AI.run = async (...args) => ({...await run(...args), usage: {neurons: 2.75}});
  const path = await send(f);
  await processPessoaReply(f.db, f.env, path, f.push, NO_WAIT);
  assert.equal(f.db.records.get("pessoaAiUsage/robson").measuredNeurons, 2.75);
  assert.equal(f.db.records.get("pessoaAiUsage/total").measuredAttempts, 1);
  f.input = {...f.input, messageId: crypto.randomUUID()}; await persistMessage(f.db, f.user.uid, f.input);
  f.env.AI.run = run; await send(f);
  assert.equal(f.db.records.get("pessoaAiUsage/robson").count, 2);
  assert.equal(f.db.records.get("pessoaAiUsage/robson").measuredAttempts, 1);
  assert.equal(f.db.records.get("pessoaAiUsage/total").measuredNeurons, 2.75);
});

test("a recipient reaching the cap notifies only the administrator once, without exposing the conversation", async () => {
  const f = await fixture(), adminUid = f.user.uid;
  f.user = {uid: "reader", email: "reader@example.com"};
  f.db.records.set("users/reader", {name: "Leitor", email: f.user.email});
  f.input = {chatId: await chatId("reader", PESSOA_UID), messageId: crypto.randomUUID(), text: "Onde você nasceu?"};
  f.db.records.set(`chats/${f.input.chatId}`, {members: ["reader", PESSOA_UID], names: {reader: "Leitor"}});
  await persistMessage(f.db, f.user.uid, f.input);
  f.db.records.set("pessoaAiUsage/reader", {day: new Date().toISOString().slice(0, 10), count: 19});
  f.db.records.set("devices/admin", {uid: adminUid, token: "admin-token"});
  f.db.records.set("devices/reader", {uid: "reader", token: "reader-token"});
  await send(f);
  const notices = () => [...f.db.records.entries()].filter(([path, data]) => path.startsWith("notificationOutbox/") && data.event === "pessoa-limit");
  assert.equal(notices().length, 1);
  const [path, notice] = notices()[0];
  assert.equal(notice.recipientId, adminUid); assert.equal(notice.limitedName, "Leitor");
  assert.equal(notice.limitScope, "user"); assert.equal(notice.chatId, ""); assert.equal(notice.messageId, "");
  const sent = [];
  await dispatchJob(f.db, {}, path, async (env, token, job) => { sent.push({token, job}); return "sent"; });
  assert.equal(sent.length, 1); assert.equal(sent[0].token, "admin-token");
  assert.doesNotMatch(sent[0].job.text, /Onde você nasceu/);
  assert.equal(f.db.records.has(path), false);
  f.input = {...f.input, messageId: crypto.randomUUID()}; await persistMessage(f.db, f.user.uid, f.input);
  await send(f);
  assert.equal(notices().length, 0); // Sending the natural farewell must not notify the administrator again.
  assert.match(replies(f).at(-1)[1].text, /meus escritos/);
});

test("individual and shared caps produce separate private notices and an unauthorized recipient is rejected", async () => {
  const f = await fixture(), today = new Date().toISOString().slice(0, 10);
  f.db.records.set("pessoaAiUsage/robson", {day: today, count: 19});
  f.db.records.set("pessoaAiUsage/total", {day: today, count: 59});
  await send(f);
  const notices = [...f.db.records.entries()].filter(([path, data]) => path.startsWith("notificationOutbox/") && data.event === "pessoa-limit");
  assert.deepEqual(notices.map(([, data]) => data.limitScope).sort(), ["total", "user"]);
  const [path, notice] = notices[0]; f.db.records.set(path, {...notice, recipientId: "other"});
  f.db.records.set("users/other", {email: "other@example.com"});
  await dispatchJob(f.db, {}, path, async () => { throw new Error("must not notify another user"); });
  assert.equal(f.db.records.has(path), false);
});
test("disabling AI or clearing, deleting or expiring the original during generation prevents a reply", async () => {
  for (const cancel of [
    f => f.db.records.set("pessoaAdmin/ai", {enabled: false}),
    f => { f.db.records.get(`chats/${f.input.chatId}`).clearedBefore = {robson: new Date(Date.now() + 1000)}; },
    f => { received(f).deletedForAll = true; },
    f => { received(f).expiresAt = new Date(0); }
  ]) {
    const f = await fixture(); f.env.AI.run = async () => { cancel(f); return {response: "Resposta"}; };
    await send(f); assert.equal(replies(f).length, 0);
  }
});
test("temporary messages and outgoing notifications follow the normal message pipeline", async () => {
  const f = await fixture(); f.db.records.get(`chats/${f.input.chatId}`).timerHours = 24;
  await send(f); const [path, message] = replies(f)[0];
  assert.ok(message.expiresAt > new Date());
  const id = path.split("/").at(-1), jobId = `${f.input.chatId}_${id}`;
  assert.equal(f.db.records.get(`notificationOutbox/${jobId}`).recipientId, f.user.uid);
  assert.ok(f.db.records.has(`messageExpiry/${jobId}`));
});
test("context references are bounded, isolated to the conversation and excluded after clearing", async () => {
  const f = await fixture(); await send(f);
  f.input = {...f.input, messageId: crypto.randomUUID(), text: "E onde viveu depois?"}; await persistMessage(f.db, f.user.uid, f.input);
  f.env.AI.run = async (model, options) => { assert.equal(options.messages.length, 4); return {response: "Em Durban e Lisboa."}; };
  await send(f);
  f.db.records.get(`chats/${f.input.chatId}`).clearedBefore = {robson: new Date()};
  await new Promise(resolve => setTimeout(resolve, 2));
  f.input = {...f.input, messageId: crypto.randomUUID(), text: "Olá"}; await persistMessage(f.db, f.user.uid, f.input);
  f.env.AI.run = async (model, options) => { assert.equal(options.messages.length, 2); return {response: "Olá."}; };
  await send(f);
});
test("an inference failure gets a readable answer and never causes a second inference on retry", async () => {
  const f = await fixture(); let failures = 0;
  f.env.AI.run = async () => { failures++; throw new Error("provider unavailable"); };
  const path = await send(f); await processPessoaReply(f.db, f.env, path, f.push, NO_WAIT);
  assert.equal(failures, 1); assert.match(replies(f)[0][1].text, /tente novamente/);
});
test("delivery retries reuse the saved model response and reply ID without charging another inference", async () => {
  const f = await fixture(), path = await queuePessoaReply(f.db, f.user, f.input);
  const originalTransaction = f.db.transaction; let fail = true;
  const run = f.env.AI.run;
  f.env.AI.run = async (...args) => {
    const result = await run(...args);
    f.db.transaction = action => originalTransaction(async tx => {
      const setter = tx.set; tx.set = (key, value, ...rest) => {
        if (fail && key.startsWith(`chats/${f.input.chatId}/messages/`) && value.senderId === PESSOA_UID) { fail = false; throw new Error("database unavailable"); }
        setter(key, value, ...rest);
      }; return action(tx);
    }); return result;
  };
  await assert.rejects(processPessoaReply(f.db, f.env, path, f.push, NO_WAIT));
  f.db.records.get(path).nextAt = new Date(0);
  await processPessoaReply(f.db, f.env, path, f.push, NO_WAIT);
  assert.equal(f.calls(), 1); assert.equal(replies(f).length, 1);
  assert.equal(f.db.records.get("pessoaAiUsage/robson").count, 1);
});
test("cron removes old completed jobs but old client retries cannot recreate them", async () => {
  const f = await fixture(false), path = "pessoaAiJobs/old";
  f.db.records.set(path, {finishedAt: new Date(Date.now() - 8 * 86400000)});
  await drainPessoaReplies(f.db, f.env); assert.equal(f.db.records.has(path), false);
  f.db.records.set("pessoaAdmin/ai", {enabled: true}); received(f).createdAt = new Date(Date.now() - 16 * 60000);
  assert.equal(await send(f), null);
});

test("typing starts after the availability pause, grows with response length and is cleared atomically with the reply", async () => {
  const f = await fixture(), waits = [], typingPath = `chats/${f.input.chatId}/typing/${PESSOA_UID}`;
  const presencePath = `presence/${PESSOA_UID}/sessions/${f.input.chatId}`;
  const path = await queuePessoaReply(f.db, f.user, f.input);
  assert.equal(f.db.records.has(typingPath), false);
  const run = f.env.AI.run;
  f.env.AI.run = async (...args) => {
    assert.equal(f.db.records.get(typingPath).active, true);
    assert.equal(f.db.records.get(presencePath).active, true);
    assert.ok(received(f).readAt); return run(...args);
  };
  await processPessoaReply(f.db, f.env, path, f.push, {random: () => 0.5, wait: async ms => {
    waits.push(ms);
    if (waits.length === 1) {
      assert.equal(f.db.records.has(typingPath), false);
      assert.equal(f.db.records.has(presencePath), false);
    } else {
      assert.equal(f.db.records.get(typingPath).active, true);
      const job = f.db.records.get(path);
      assert.equal(ms, pessoaTypingDuration(job.response));
    }
  }});
  assert.equal(waits[0], 2000);
  assert.ok(waits[1] > 0);
  assert.equal(f.db.records.get(typingPath).active, false);
  assert.equal(f.db.records.get(presencePath).active, false);
  assert.ok(f.db.records.get(presencePath).updatedAt instanceof Date);
  assert.ok(pessoaTypingDuration("Resposta curta.") < pessoaTypingDuration("Uma resposta mais longa. ".repeat(10)));
  assert.ok(pessoaTypingDuration("a".repeat(1800)) <= 6500);
});
test("a stalled provider times out, clears typing and gives feedback without a second inference", async () => {
  const f = await fixture(), path = await queuePessoaReply(f.db, f.user, f.input);
  let calls = 0; f.env.AI.run = () => { calls++; return new Promise(() => {}); };
  await processPessoaReply(f.db, f.env, path, f.push, {...NO_WAIT, modelTimeoutMs: 5});
  assert.equal(calls, 1); assert.match(replies(f)[0][1].text, /tente novamente/);
  assert.equal(f.db.records.get(`chats/${f.input.chatId}/typing/${PESSOA_UID}`).active, false);
  assert.equal(f.db.records.get(`presence/${PESSOA_UID}/sessions/${f.input.chatId}`).active, false);
});

test("finishing a reply preserves another chat's online session and clears presence even on delivery failure", async () => {
  const f = await fixture(), other = `presence/${PESSOA_UID}/sessions/other-chat`;
  const own = `presence/${PESSOA_UID}/sessions/${f.input.chatId}`;
  f.db.records.set(other, {active: true, updatedAt: new Date()});
  const path = await queuePessoaReply(f.db, f.user, f.input), transaction = f.db.transaction;
  let fail = true;
  f.db.transaction = action => transaction(async tx => {
    const result = await action({...tx, set: (target, data, ...rest) => {
      if (fail && target.includes('/messages/') && data.senderId === PESSOA_UID) {
        fail = false; throw new Error('delivery-unavailable');
      }
      tx.set(target, data, ...rest);
    }});
    return result;
  });
  await assert.rejects(processPessoaReply(f.db, f.env, path, f.push, NO_WAIT), /delivery-unavailable/);
  assert.equal(f.db.records.get(own).active, false);
  assert.equal(f.db.records.get(other).active, true);
  await processPessoaReply(f.db, f.env, path, f.push, NO_WAIT);
  assert.equal(f.db.records.get(own).active, false);
  assert.equal(f.db.records.get(other).active, true);
});
test("the complete first response fits the Free subrequest budget including three receiving devices and headroom", async () => {
  const f = await fixture(), before = f.db.networkCalls();
  f.input = {...f.input, messageId: crypto.randomUUID()};
  await quota(f.db, f.user.uid, "messages", 1, 600);
  await persistMessage(f.db, f.user.uid, f.input);
  for (let i = 0; i < 3; i++) f.db.records.set(`devices/${i}`, {uid: f.user.uid, token: "test"});
  const run = f.env.AI.run;
  f.env.AI.run = (...args) => { f.db.chargeNetwork(1); return run(...args); };
  const path = await queuePessoaReply(f.db, f.user, f.input);
  await processPessoaReply(f.db, f.env, path, (db, env, job) => dispatchJob(db, env, job, async () => {
    f.db.chargeNetwork(1); return "sent";
  }), NO_WAIT);
  const calls = f.db.networkCalls() - before;
  // Four batched heartbeats (18.5 seconds of inference + typing, with headroom) and two OAuth calls.
  assert.ok(calls + 6 <= 50, `Invocation needs ${calls + 6} requests`);
  assert.equal(replies(f).length, 1);
});
