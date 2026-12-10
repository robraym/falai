import {test} from "node:test";
import assert from "node:assert/strict";
import {readFile} from "node:fs/promises";
import {PESSOA_ADMIN_EMAIL, PESSOA_UID, nextPessoaTime, validatePessoaSchedule,
  getPessoaSettings, getPessoaRecipients, setPessoaPhoto, savePessoaSchedule, deletePessoaSchedule, sendPessoaDue, drainPessoa} from "../src/pessoa.js";
import {PESSOA_QUOTES, renderPessoaQuote, choosePessoaQuote} from "../src/pessoa-quotes.js";
import {PESSOA_INITIAL_PHOTO} from "../src/pessoa-photo.js";
import {validatePhoto} from "../src/photo.js";
import {chatId} from "../src/validation.js";
import {Firestore, fields} from "../src/firestore.js";

const admin = {uid: "robson", email: PESSOA_ADMIN_EMAIL};
function database(seed = {}) {
  const records = new Map(Object.entries(seed));
  const read = async path => records.has(path) ? {path, data: structuredClone(records.get(path))} : null;
  const apply = writes => { for (const write of writes) { if (write.remove) records.delete(write.path); else records.set(write.path, structuredClone(write.data)); } };
  let queue = Promise.resolve();
  const db = {records, get: read, getAll: paths => Promise.all(paths.map(read)),
    write: (path, data) => ({path, data}), remove: path => ({path, remove: true}), commit: async writes => apply(writes),
    list: async (collection, pageToken = "") => {
      const all = [...records.entries()].filter(([path]) => path.startsWith(collection + "/") && path.split("/").length === 2).sort((a, b) => a[0].localeCompare(b[0]));
      const start = Number(pageToken || 0), end = start + 100;
      return {documents: all.slice(start, end).map(([path, data]) => ({path, data: structuredClone(data)})), nextPageToken: end < all.length ? String(end) : ""};
    },
    query: async (collection, filters = [], order, limit = 20) => [...records.entries()]
      .filter(([path, data]) => path.startsWith(collection + "/") && path.split("/").length === 2
        && filters.every(([field, operator, value]) => operator === "ARRAY_CONTAINS" ? data[field]?.includes(value)
          : operator === "LESS_THAN_OR_EQUAL" ? data[field] instanceof Date && data[field] <= value : data[field] === value))
      .sort((a, b) => order ? a[1][order] - b[1][order] : a[0].localeCompare(b[0])).slice(0, limit)
      .map(([path, data]) => ({path, data: structuredClone(data)})),
    transaction: action => {
      const run = queue.then(async () => {
        const writes = [];
        const result = await action({get: read, getAll: paths => Promise.all(paths.map(read)), set: (path, data) => writes.push({path, data}), delete: path => writes.push({path, remove: true})});
        apply(writes); return result;
      });
      queue = run.catch(() => {}); return run;
    }};
  return db;
}
async function fixture() {
  const id = await chatId(admin.uid, "recipient");
  return database({
    "users/robson": {name: "Robson", email: admin.email},
    "users/personal": {name: "Perfil pessoal", email: "personal@example.com"},
    "users/recipient": {name: "Contato", email: "recipient@example.com"},
    [`chats/${id}`]: {members: ["robson", "recipient"], names: {robson: "Robson", recipient: "Contato"}}
  });
}
const weekly = {recipientId: "recipient", mode: "weekly", days: [0, 1, 2, 3, 4, 5, 6], time: "09:00", enabled: true};
function forceDue(db, at = new Date("2026-11-30T12:00:00Z")) {
  db.records.get("pessoaSchedules/recipient").nextAt = at; return at;
}

test("only the verified administrator identity can administer or replace the portrait", async () => {
  const db = await fixture();
  for (const user of [{uid: "other", email: "other@example.com"}, {uid: "personal", email: "personal@example.com"}]) {
    await assert.rejects(getPessoaSettings(db, user), {code: "permission-denied"});
    await assert.rejects(getPessoaRecipients(db, user, {pageToken: ""}), {code: "permission-denied"});
    await assert.rejects(setPessoaPhoto(db, user, {photo: null}), {code: "permission-denied"});
    await assert.rejects(savePessoaSchedule(db, user, weekly), {code: "permission-denied"});
    await assert.rejects(deletePessoaSchedule(db, user, {recipientId: "recipient"}), {code: "permission-denied"});
  }
  assert.equal(db.records.has("pessoaAdmin/account"), false);
  await getPessoaSettings(db, admin);
  db.records.set("users/replacement", {email: admin.email});
  await assert.rejects(getPessoaSettings(db, {...admin, uid: "replacement"}), {code: "permission-denied"});
});

test("initial photo is valid and never overwrites a later edit or explicit removal", async () => {
  assert.equal(validatePhoto(PESSOA_INITIAL_PHOTO), PESSOA_INITIAL_PHOTO);
  const db = await fixture(); await getPessoaSettings(db, admin);
  assert.equal(db.records.get(`profilePhotos/${PESSOA_UID}`).photo, PESSOA_INITIAL_PHOTO);
  const photo = (await readFile(new URL("./fixtures/avatar.jpg", import.meta.url))).toString("base64");
  await setPessoaPhoto(db, admin, {photo}); await getPessoaSettings(db, admin);
  assert.equal(db.records.get(`profilePhotos/${PESSOA_UID}`).photo, photo);
  await setPessoaPhoto(db, admin, {photo: null}); await getPessoaSettings(db, admin);
  assert.equal(db.records.has(`profilePhotos/${PESSOA_UID}`), false);
});

test("Fernando Pessoa has an independent identity and photo, with no dependency on a personal account", async () => {
  const db = await fixture(), personal = structuredClone(db.records.get("users/personal"));
  db.records.set("profilePhotos/personal", {photo: "personal-original"});
  const settings = await getPessoaSettings(db, admin);
  assert.equal(settings.botUid, PESSOA_UID);
  assert.deepEqual(db.records.get("users/personal"), personal);
  assert.equal(db.records.get("profilePhotos/personal").photo, "personal-original");
  assert.equal(db.records.get(`users/${PESSOA_UID}`).system, "pessoa");
  assert.equal(db.records.get(`users/${PESSOA_UID}`).email, undefined);
  db.records.set("profilePhotos/personal", {photo: "changed-personal"});
  db.records.delete("users/personal"); await getPessoaSettings(db, admin);
  assert.equal(db.records.get(`profilePhotos/${PESSOA_UID}`).photo, PESSOA_INITIAL_PHOTO);
  assert.equal(db.records.has("users/personal"), false);
});

test("existing schedules migrate without changing any personal account or its photo", async () => {
  const db = await fixture(), personal = structuredClone(db.records.get("users/personal"));
  db.records.set("profilePhotos/personal", {photo: "personal-photo"});
  db.records.set("pessoaAdmin/account", {uid: admin.uid, botUid: "personal", scheduleCount: 1});
  db.records.set("pessoaSchedules/recipient", {...weekly, ownerUid: admin.uid, botUid: "personal", nextAt: new Date(Date.now() - 60000)});
  await drainPessoa(db);
  assert.equal(db.records.get("pessoaAdmin/account").botUid, PESSOA_UID);
  assert.equal(db.records.get("pessoaSchedules/recipient").botUid, PESSOA_UID);
  assert.deepEqual(db.records.get("users/personal"), personal);
  assert.equal(db.records.get("profilePhotos/personal").photo, "personal-photo");
  const messages = [...db.records.entries()].filter(([path]) => path.includes("/messages/"));
  assert.equal(messages.length, 1); assert.equal(messages[0][1].senderId, PESSOA_UID);
});

test("time uses Sao Paulo, handles month and weekday boundaries, and rejects invalid dates", () => {
  const now = new Date("2026-11-30T13:00:00Z"); // Monday 10:00, Sao Paulo.
  assert.equal(nextPessoaTime(weekly, now).toISOString(), "2026-12-01T12:00:00.000Z");
  assert.equal(nextPessoaTime({...weekly, days: [1], time: "10:00"}, now).toISOString(), "2026-12-07T13:00:00.000Z");
  assert.equal(nextPessoaTime({mode: "once", time: "23:30", date: "2026-12-01"}, now).toISOString(), "2026-12-02T02:30:00.000Z");
  for (const data of [{...weekly, time: "24:00"}, {...weekly, days: []}, {...weekly, days: [7]}, {...weekly, enabled: "true"},
    {...weekly, mode: "once", date: "2026-02-30"}, {...weekly, mode: "once", date: "2026-11-29"}])
    assert.throws(() => validatePessoaSchedule(data, now));
});

test("all registered users, including the administrator and people without earlier conversations, are recipients", async () => {
  const db = await fixture(); db.records.set("users/stranger", {email: "stranger@example.com", name: "Stranger"});
  const result = await getPessoaSettings(db, admin);
  assert.deepEqual(result.recipients.map(r => r.uid).sort(), ["personal", "recipient", "robson", "stranger"]);
  assert.equal(result.recipients.find(r => r.uid === "robson").self, true);
  await savePessoaSchedule(db, admin, {...weekly, recipientId: "stranger"});
  await savePessoaSchedule(db, admin, {...weekly, recipientId: "robson"});
  await assert.rejects(savePessoaSchedule(db, admin, {...weekly, recipientId: PESSOA_UID}));
  await assert.rejects(savePessoaSchedule(db, admin, {...weekly, recipientId: "missing"}), {code: "not-found"});
  db.records.get("pessoaSchedules/robson").nextAt = new Date("2026-11-30T12:00:00Z");
  await sendPessoaDue(db, "robson", new Date("2026-11-30T12:00:00Z"));
  const chat = db.records.get(`chats/${await chatId(PESSOA_UID, "robson")}`);
  assert.deepEqual(chat.members, [PESSOA_UID, "robson"].sort());
  assert.equal(chat.unreadCounts.robson, 1);
});

test("recipient pagination includes everyone after the first page without exposing the sender", async () => {
  const db = await fixture();
  for (let i = 0; i < 145; i++) db.records.set(`users/member${String(i).padStart(3, "0")}`, {name: `Contato ${i}`});
  let page = await getPessoaSettings(db, admin), ids = page.recipients.map(r => r.uid);
  while (page.recipientsNextPage) {
    page = await getPessoaRecipients(db, admin, {pageToken: page.recipientsNextPage});
    ids.push(...page.recipients.map(r => r.uid));
  }
  assert.equal(ids.length, 148); assert.equal(new Set(ids).size, 148);
  assert.ok(ids.includes("robson")); assert.equal(ids.includes(PESSOA_UID), false);
});

test("Firestore recipient listing decodes profiles and safely passes the page cursor", async () => {
  const db = new Firestore({FIREBASE_PROJECT_ID: "test"});
  db.request = async (path, body, method) => {
    assert.equal(method, "GET"); assert.equal(body, undefined);
    assert.equal(path, "/users?pageSize=100&pageToken=cursor%2F%2B%20%3D");
    return {documents: [{name: "projects/test/databases/(default)/documents/users/robson", fields: fields({name: "Robson"})}], nextPageToken: "next"};
  };
  const result = await db.list("users", "cursor/+ =");
  assert.equal(result.documents[0].data.name, "Robson"); assert.equal(result.nextPageToken, "next");
});

test("concurrent cron delivery is atomic, uses Fernando Pessoa, and preserves normal notifications and retention", async () => {
  const db = await fixture(); await savePessoaSchedule(db, admin, weekly);
  db.records.set("messageDefaults/recipient", {hours: 24, updatedAt: new Date("2026-11-01")});
  const now = forceDue(db);
  const results = await Promise.all([sendPessoaDue(db, "recipient", now), sendPessoaDue(db, "recipient", now)]);
  assert.equal(results.filter(Boolean).length, 1);
  const messages = [...db.records.entries()].filter(([path]) => path.includes("/messages/"));
  assert.equal(messages.length, 1);
  const message = messages[0][1]; assert.equal(message.senderId, PESSOA_UID);
  assert.deepEqual(db.records.get(`presence/${PESSOA_UID}/sessions/scheduled`), {active: false, updatedAt: now});
  assert.ok(PESSOA_QUOTES.some(q => renderPessoaQuote(q) === message.text)); assert.equal(message.expiresAt - message.createdAt, 86400000);
  assert.equal(Object.hasOwn(message, "bot"), false);
  const chat = db.records.get(`chats/${await chatId(PESSOA_UID, "recipient")}`);
  assert.equal(chat.unreadCounts.recipient, 1); assert.equal(chat.names[PESSOA_UID], "Fernando Pessoa");
  const reminder = db.records.get(`pessoaAttention/${await chatId(PESSOA_UID, "recipient")}`);
  assert.equal(reminder.sourceId, chat.lastMessageId);
  assert.equal(reminder.nextAt - message.createdAt, 5 * 60000);
  const job = [...db.records.entries()].find(([path]) => path.startsWith("notificationOutbox/"))[1];
  assert.equal(job.recipientId, "recipient"); assert.equal(job.status, "pending");
});

test("quotes do not repeat, exhausting the catalog stops delivery, deleting does not reset history", async () => {
  const db = await fixture(); await savePessoaSchedule(db, admin, weekly);
  const selected = new Set();
  for (let i = 0; i < PESSOA_QUOTES.length; i++) {
    const now = new Date(Date.UTC(2026, 10, 30 + i, 12)); forceDue(db, now);
    await sendPessoaDue(db, "recipient", now);
    const quote = db.records.get("pessoaHistory/recipient").lastQuote;
    assert.equal(selected.has(quote), false); selected.add(quote);
  }
  assert.equal(db.records.get("pessoaSchedules/recipient").status, "exhausted");
  assert.equal(db.records.get("pessoaSchedules/recipient").enabled, false);
  assert.equal(await sendPessoaDue(db, "recipient", new Date("2027-01-01")), null);
  await deletePessoaSchedule(db, admin, {recipientId: "recipient"}); await savePessoaSchedule(db, admin, weekly);
  assert.equal(db.records.get("pessoaAdmin/account").scheduleCount, 1);
  assert.equal(db.records.get("pessoaSchedules/recipient").enabled, false);
  assert.equal((await getPessoaSettings(db, admin)).schedules[0].remaining, 0);
});

test("paused and deleted schedules never send; one-time schedule sends once", async () => {
  const db = await fixture(); await savePessoaSchedule(db, admin, {...weekly, enabled: false});
  forceDue(db); assert.equal(await sendPessoaDue(db, "recipient"), null);
  await deletePessoaSchedule(db, admin, {recipientId: "recipient"});
  assert.equal(await sendPessoaDue(db, "recipient"), null);
  const date = "2026-12-15";
  // Seed a valid future one-time schedule independently of the machine's test date.
  db.records.set("pessoaSchedules/recipient", {...weekly, ownerUid: "robson", botUid: PESSOA_UID, mode: "once", date, nextAt: new Date("2026-12-15T12:00:00Z")});
  await sendPessoaDue(db, "recipient", new Date("2026-12-15T12:01:00Z"));
  assert.equal(db.records.get("pessoaSchedules/recipient").status, "finished");
  assert.equal(await sendPessoaDue(db, "recipient", new Date("2026-12-16")), null);
});

test("catalog contains only unique short excerpts and cron does not scan account collections", async () => {
  assert.equal(new Set(PESSOA_QUOTES.map(q => q.id)).size, PESSOA_QUOTES.length);
  assert.equal(new Set(PESSOA_QUOTES.map(q => q.text)).size, PESSOA_QUOTES.length);
  assert.ok(PESSOA_QUOTES.length >= 250);
  assert.ok(PESSOA_QUOTES.every(q => q.text.length <= 120 && /^(https:\/\/|http:\/\/www\.jornaldepoesia\.jor\.br\/)/.test(q.source) && q.poem && q.voice));
  const calls = []; await drainPessoa({query: async (...args) => { calls.push(args); return []; }});
  assert.equal(calls.length, 1); assert.equal(calls[0][0], "pessoaSchedules");
  assert.equal(calls[0][2], "nextAt"); assert.equal(calls[0][3], 2);
});

test("expanded catalog keeps original IDs, prioritizes Pessoa and signs heteronyms at the end", () => {
  assert.equal(PESSOA_QUOTES.find(q => q.id === "mar-pena").text, "Tudo vale a pena se a alma não é pequena.");
  for (const voice of ["Fernando Pessoa", "Ricardo Reis", "Álvaro de Campos", "Alberto Caeiro", "Bernardo Soares"])
    assert.ok(PESSOA_QUOTES.some(q => q.voice === voice));
  for (let i = 0; i < 12; i++) {
    const quote = choosePessoaQuote(PESSOA_QUOTES, i);
    assert.equal(quote.voice === "Fernando Pessoa", i % 4 !== 3);
    assert.equal(renderPessoaQuote(quote), quote.voice === "Fernando Pessoa" ? quote.text : `${quote.text}\n— ${quote.voice}`);
  }
  const others = PESSOA_QUOTES.filter(q => q.voice !== "Fernando Pessoa");
  assert.ok(others.includes(choosePessoaQuote(others, 0)));
  assert.ok(Buffer.byteLength(JSON.stringify(PESSOA_QUOTES)) < 200000);
});
