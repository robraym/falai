import {PESSOA_UID, PESSOA_ADMIN_EMAIL} from "./pessoa.js";
import {sendNudge} from "./service.js";
import {dispatchJob} from "./push.js";

export const PESSOA_ATTENTION_DELAY_MS = 5 * 60000;
const pendingPath = chatId => `pessoaAttention/${chatId}`;

// One pending reminder per conversation. A newer bot message replaces the older one.
export function updatePessoaAttention(tx, chatId, chat, senderId, messageId, kind, now) {
  if (!chat.members.includes(PESSOA_UID)) return;
  if (senderId !== PESSOA_UID) { tx.delete(pendingPath(chatId)); return; }
  if (kind === "nudge" || chat.members.length !== 2) return;
  const recipientId = chat.members.find(uid => uid !== PESSOA_UID);
  tx.set(pendingPath(chatId), {chatId, sourceId: messageId, recipientId,
    nudgeId: crypto.randomUUID(), createdAt: now, nextAt: new Date(now.getTime() + PESSOA_ATTENTION_DELAY_MS)});
}

export async function processPessoaAttention(db, env, path, push = dispatchJob, now = new Date()) {
  const job = (await db.get(path))?.data;
  if (!job || job.nextAt > now) return null;
  const result = await sendNudge(db, {uid: PESSOA_UID}, {chatId: job.chatId, messageId: job.nudgeId}, async (tx, chat) => {
    const [current, original, account, bot] = await tx.getAll([path,
      `chats/${job.chatId}/messages/${job.sourceId}`, "pessoaAdmin/account", `users/${PESSOA_UID}`]);
    // Another message or a reply may have replaced/canceled the reminder while this worker waited.
    if (current?.data.nudgeId !== job.nudgeId || current.data.nextAt > now) return false;
    const message = original?.data;
    let valid = chat.members.includes(job.recipientId) && chat.members.includes(PESSOA_UID)
      && chat.lastMessageId === job.sourceId && chat.lastSenderId === PESSOA_UID
      && message?.senderId === PESSOA_UID && message.kind !== "nudge"
      && !message.deletedForAll && !message.expired && !message.hiddenFor?.includes(job.recipientId)
      && (!message.expiresAt || message.expiresAt > now)
      && (!chat.clearedBefore?.[job.recipientId] || message.createdAt > chat.clearedBefore[job.recipientId])
      && !chat.archivedFor?.includes(job.recipientId) && !message.reactions?.[job.recipientId]
      && account?.data.botUid === PESSOA_UID && bot?.data.system === "pessoa";
    if (valid) valid = (await tx.get(`users/${account.data.uid}`))?.data.email === PESSOA_ADMIN_EMAIL;
    tx.delete(path);
    return !!valid;
  });
  if (result.jobId) await push(db, env, "notificationOutbox/" + result.jobId);
  return result.cancelled ? null : result;
}

export async function drainPessoaAttention(db, env) {
  const now = new Date();
  const due = await db.query("pessoaAttention", [["nextAt", "LESS_THAN_OR_EQUAL", now]], "nextAt", 1);
  for (const job of due) await processPessoaAttention(db, env, job.path).catch(() => console.warn("pessoa_attention_pending"));
  // Leave other maintenance for the next tick to preserve the Free plan's subrequest budget.
  return due.length > 0;
}
