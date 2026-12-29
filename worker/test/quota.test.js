import {test} from "node:test";
import assert from "node:assert/strict";
import {dailyQuota, quota, MEDIA_DAILY_LIMIT, MESSAGE_QUOTA_LIMIT} from "../src/service.js";

function fakeDb() {
  const docs = new Map();
  const get = key => docs.has(key) ? {data: docs.get(key)} : null;
  return {docs, transaction: action => action({get, getAll: keys => keys.map(get), set: (k, v) => docs.set(k, v)})};
}

test("limites: mídia sem teto e mensagens 1000", () => {
  assert.equal(MEDIA_DAILY_LIMIT, Infinity);
  assert.equal(MESSAGE_QUOTA_LIMIT, 1000);
});

test("áudio e foto: sem teto, só conta; retry do mesmo envio não conta de novo", async () => {
  const db = fakeDb();
  for (let i = 0; i < 150; i++) await dailyQuota(db, "robson", "chatAudio", 1, MEDIA_DAILY_LIMIT, `chat_msg${i}`);
  await dailyQuota(db, "robson", "chatAudio", 1, MEDIA_DAILY_LIMIT, "chat_msg0");
  assert.equal(db.docs.get("quotas/robson_chatAudio").count, 150);
  // Foto é cota separada e outra conta não é afetada.
  await dailyQuota(db, "robson", "chatMedia", 1, MEDIA_DAILY_LIMIT, "chat_foto1");
  await dailyQuota(db, "jorge", "chatAudio", 1, MEDIA_DAILY_LIMIT, "chat_msg0");
});

test("mensagens: retry do mesmo messageId não consome cota de novo", async () => {
  const db = fakeDb();
  await quota(db, "robson", "messages", 1, MESSAGE_QUOTA_LIMIT, "chat_abc");
  await quota(db, "robson", "messages", 1, MESSAGE_QUOTA_LIMIT, "chat_abc");
  assert.equal(db.docs.get("quotas/robson_messages").count, 1);
});
