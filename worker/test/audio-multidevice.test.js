import {test} from "node:test";
import assert from "node:assert/strict";
import {downloadChatMedia, deleteChatMedia} from "../src/service.js";

function fixture(kind = "audio") {
  const input = {chatId: "a".repeat(64), messageId: "12345678-1234-4234-8234-123456789abc"};
  const mediaPath = `chatMedia/${input.chatId}_${input.messageId}`;
  const expiryPath = `chatMediaExpiry/${input.chatId}_${input.messageId}`;
  const records = new Map([
    [`chats/${input.chatId}`, {members: ["sender", "recipient"]}],
    [`chats/${input.chatId}/messages/${input.messageId}`, {createdAt: new Date()}],
    [mediaPath, {...input, senderId: "sender", recipientId: "recipient", kind, data: btoa("audio"), expiresAt: new Date(Date.now() + 60000)}],
    [expiryPath, {}]
  ]);
  const get = async path => records.has(path) ? {data: records.get(path)} : null;
  const db = {get, getAll: paths => Promise.all(paths.map(get)), transaction: async action => action({get, getAll: paths => Promise.all(paths.map(get)), set: (path, value) => records.set(path, value), delete: path => records.delete(path)})};
  return {db, input, records, mediaPath, expiryPath};
}

test("audio stays available to sender and recipient after an older client deletes its copy", async () => {
  const f = fixture();
  await deleteChatMedia(f.db, {uid: "recipient"}, f.input);
  assert.ok(f.records.has(f.mediaPath));
  assert.ok(f.records.has(f.expiryPath));
  for (const uid of ["sender", "recipient"]) assert.equal(Buffer.from(await downloadChatMedia(f.db, {uid}, f.input)).toString(), "audio");
  await assert.rejects(downloadChatMedia(f.db, {uid: "stranger"}, f.input), {code: "permission-denied"});
  f.records.get(f.mediaPath).expiresAt = new Date(0);
  await assert.rejects(downloadChatMedia(f.db, {uid: "sender"}, f.input), {code: "not-found"});
});

test("photo stays available to sender and recipient until expiry, like audio", async () => {
  const f = fixture("image");
  await deleteChatMedia(f.db, {uid: "recipient"}, f.input);
  assert.ok(f.records.has(f.mediaPath));
  assert.ok(f.records.has(f.expiryPath));
  for (const uid of ["sender", "recipient"]) assert.equal(Buffer.from(await downloadChatMedia(f.db, {uid}, f.input)).toString(), "audio");
  await assert.rejects(downloadChatMedia(f.db, {uid: "stranger"}, f.input), {code: "permission-denied"});
  f.records.get(f.mediaPath).expiresAt = new Date(0);
  await assert.rejects(downloadChatMedia(f.db, {uid: "sender"}, f.input), {code: "not-found"});
});
