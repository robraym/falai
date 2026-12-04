import {test} from "node:test";
import assert from "node:assert/strict";
import {persistMessage} from "../src/service.js";

test("sending to yourself persists once without unread count or push", async () => {
  const chatId = "a".repeat(64), messageId = crypto.randomUUID();
  const docs = new Map([[`chats/${chatId}`, {members: ["alice", "alice"]}]]);
  const get = key => docs.has(key) ? {data: docs.get(key)} : null;
  const db = {transaction: action => action({get, getAll: keys => keys.map(get), set: (key, value) => docs.set(key, value)})};
  const input = {chatId, messageId, text: "Minha anotação"};
  assert.equal((await persistMessage(db, "alice", input)).created, true);
  assert.equal((await persistMessage(db, "alice", input)).created, false);
  assert.equal(docs.get(`chats/${chatId}/messages/${messageId}`).unreadTracked, false);
  assert.ok(docs.get(`chats/${chatId}/messages/${messageId}`).readAt instanceof Date);
  assert.ok(docs.get(`chats/${chatId}`).lastReadAt instanceof Date);
  assert.equal(docs.has(`notificationOutbox/${chatId}_${messageId}`), false);
});
