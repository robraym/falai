import {test} from "node:test";
import assert from "node:assert/strict";
import {PESSOA_ADMIN_EMAIL, PESSOA_UID} from "../src/pessoa.js";
import {PESSOA_QUOTES} from "../src/pessoa-quotes.js";
import {pessoaAboutQuote, syncPessoaAbout, getPessoaAboutSettings, setPessoaAbout} from "../src/pessoa-about.js";
const admin = {uid: "admin", email: PESSOA_ADMIN_EMAIL}, aboutPath = `profileAbout/${PESSOA_UID}`;
function database() {
  const records = new Map([
    ["users/admin", {email: admin.email, name: "Robson"}],
    [`users/${PESSOA_UID}`, {name: "Fernando Pessoa", system: "pessoa"}],
    ["pessoaAdmin/account", {uid: "admin", botUid: PESSOA_UID, identityVersion: 2, schedulesVersion: 2}],
    ["profileAbout/personal", {text: "Recado pessoal"}]
  ]), writes = []; let queue = Promise.resolve();
  const get = async path => records.has(path) ? {path, data: structuredClone(records.get(path))} : null;
  const apply = operations => { for (const op of operations) { writes.push(op); op.remove ? records.delete(op.path) : records.set(op.path, structuredClone(op.data)); } };
  return {records, writes, get, getAll: paths => Promise.all(paths.map(get)),
    write: (path, data) => ({path, data}), remove: path => ({path, remove: true}), commit: async operations => apply(operations),
    transaction: action => {
      const run = queue.then(async () => {
        const pending = [], result = await action({get, getAll: paths => Promise.all(paths.map(get)),
          set: (path, data) => pending.push({path, data}), delete: path => pending.push({path, remove: true})});
        apply(pending); return result;
      }); queue = run.catch(() => {}); return run;
    }};
}
test("daily about uses authentic short Pessoa excerpts and changes at midnight in Sao Paulo", () => {
  const before = pessoaAboutQuote(new Date("2026-11-30T02:59:59Z"));
  const after = pessoaAboutQuote(new Date("2026-11-30T03:00:00Z"));
  assert.equal(before.day, "2026-11-29"); assert.equal(after.day, "2026-11-30");
  assert.notEqual(before.quote.id, after.quote.id);
  const selected = new Set();
  for (let day = 0; day < 60; day++) {
    const {quote} = pessoaAboutQuote(new Date(Date.UTC(2026, 10, 30 + day, 12)));
    assert.equal(quote.voice, "Fernando Pessoa"); assert.ok(quote.text.length <= 139);
    assert.ok(PESSOA_QUOTES.some(q => q.id === quote.id && q.text === quote.text)); selected.add(quote.id);
  }
  assert.ok(selected.size >= 20);
});
test("automatic about is on by default, visible through the normal contacts field and written once per day", async () => {
  const db = database(), now = new Date("2026-11-30T15:00:00Z");
  await Promise.all([syncPessoaAbout(db, now), syncPessoaAbout(db, now)]);
  assert.equal(db.records.get(aboutPath).text, pessoaAboutQuote(now).quote.text);
  assert.equal(db.writes.filter(w => w.path === aboutPath).length, 1);
  await syncPessoaAbout(db, new Date("2026-12-01T02:59:00Z"));
  assert.equal(db.writes.filter(w => w.path === aboutPath).length, 1);
  await syncPessoaAbout(db, new Date("2026-12-01T03:00:00Z"));
  assert.equal(db.writes.filter(w => w.path === aboutPath).length, 2);
  assert.deepEqual(db.records.get("profileAbout/personal"), {text: "Recado pessoal"});
});
test("only the pinned administrator can change the about or its automatic mode", async () => {
  const db = database();
  for (const user of [{uid: "other", email: "other@example.com"}, {uid: "replacement", email: admin.email}])
    await assert.rejects(setPessoaAbout(db, user, {automatic: false, text: "Outro"}), {code: "permission-denied"});
  assert.equal(db.records.has(aboutPath), false);
  await setPessoaAbout(db, admin, {automatic: false, text: "  Meu   recado  ", uid: "personal", botUid: "personal"});
  assert.equal(db.records.get(aboutPath).text, "Meu recado");
  assert.deepEqual(db.records.get("profileAbout/personal"), {text: "Recado pessoal"});
  await syncPessoaAbout(db, new Date("2027-01-01T15:00:00Z"));
  assert.equal(db.records.get(aboutPath).text, "Meu recado");
});
test("manual about can be cleared, re-enabled and validated with the same 139-character limit", async () => {
  const db = database(), now = new Date();
  await setPessoaAbout(db, admin, {automatic: false, text: ""});
  assert.equal(db.records.has(aboutPath), false);
  assert.deepEqual(await getPessoaAboutSettings(db), {about: "", aboutAutomatic: false});
  for (const data of [{automatic: "true"}, {automatic: false, text: "a".repeat(140)}, {automatic: false, text: "a\u0000b"}])
    await assert.rejects(setPessoaAbout(db, admin, data), {code: "invalid-argument"});
  await setPessoaAbout(db, admin, {automatic: true}, now);
  assert.deepEqual(await getPessoaAboutSettings(db), {about: pessoaAboutQuote(now).quote.text, aboutAutomatic: true});
});
test("the daily job cannot change a personal identity or act after the administrator account is unavailable", async () => {
  for (const change of [db => db.records.get(`users/${PESSOA_UID}`).system = "other", db => db.records.delete("users/admin")]) {
    const db = database(); change(db); await syncPessoaAbout(db);
    assert.equal(db.records.has(aboutPath), false);
  }
});
