import {PESSOA_UID, PESSOA_ADMIN_EMAIL} from "./pessoa.js";
import {ApiError} from "./validation.js";
import {persistMessage} from "./service.js";
import {dispatchJob} from "./push.js";

const ANSWERS = [
  "Estou aqui! Até os pensamentos precisam de um sobressalto de vez em quando. 😮",
  "Chamaste-me de volta dos meus pensamentos. Estou a ouvir. 🙂",
  "Recebi o teu chamado! Por um instante, até os meus heterônimos se assustaram. 😮",
  "Pronto, tens a minha atenção. Em que página da conversa ficamos? 🙂"
];

// A deterministic greeting, independent of the language model and its daily allowance.
export async function pessoaNudgeReaction(tx, chat, sender, messageId) {
  if (sender === PESSOA_UID || chat.members.length !== 2 || !chat.members.includes(PESSOA_UID)) return null;
  const [account, bot] = await tx.getAll(["pessoaAdmin/account", `users/${PESSOA_UID}`]);
  if (account?.data.botUid !== PESSOA_UID || bot?.data.system !== "pessoa") return null;
  const owner = await tx.get(`users/${account.data.uid}`);
  if (owner?.data.email !== PESSOA_ADMIN_EMAIL) return null;
  return {emoji: "😮", text: ANSWERS[parseInt(messageId.slice(-2), 16) % ANSWERS.length]};
}

const TIMING = {wait: ms => new Promise(resolve => setTimeout(resolve, ms)), now: () => new Date()};
const originalPath = job => `chats/${job.chatId}/messages/${job.messageId}`;
const typingPath = job => `chats/${job.chatId}/typing/${PESSOA_UID}`;
const presencePath = job => `presence/${PESSOA_UID}/sessions/nudge-${job.chatId}`;
function visible(message, chat, uid, now) {
  return message && !message.deletedForAll && !message.expired && !message.hiddenFor?.includes(uid)
    && (!message.expiresAt || message.expiresAt > now)
    && (!chat.clearedBefore?.[uid] || message.createdAt > chat.clearedBefore[uid]);
}
export function pessoaNudgeTiming(text, messageId) {
  const seed = parseInt(messageId.slice(0, 4), 16);
  return {pause: 1600 + seed % 1901, typing: Math.min(6000, Math.max(2000, [...text].length * 42) + seed % 801)};
}
export function queuePessoaNudge(tx, chatId, recipientId, messageId, replyId, reaction, now) {
  const timing = pessoaNudgeTiming(reaction.text, messageId), path = `pessoaNudgeJobs/${chatId}_${messageId}`;
  tx.set(path, {chatId, uid: recipientId, messageId, replyId, text: reaction.text, emoji: reaction.emoji,
    createdAt: now, nextAt: new Date(now.getTime() + timing.pause), typingMs: timing.typing}, false);
  return path;
}
async function settle(db, path, job, finished, now) {
  await db.transaction(async tx => {
    const [current, typing, presence] = await tx.getAll([path, typingPath(job), presencePath(job)]);
    if (!current || current.data.lease !== job.lease || current.data.finishedAt) return;
    const {nextAt, leaseUntil, lease, ...rest} = current.data;
    tx.set(path, {...rest, ...(finished ? {finishedAt: now} : {nextAt: new Date(now.getTime() + 5000)})}, true);
    if (typing?.data.jobId === path) tx.set(typing.path, {active: false, updatedAt: now});
    if (presence?.data.jobId === path) tx.set(presence.path, {active: false, updatedAt: now});
  });
}
export async function processPessoaNudge(db, env, path, push = dispatchJob, timing = TIMING) {
  const pending = (await db.get(path))?.data;
  if (!pending || pending.finishedAt) return;
  await timing.wait(Math.max(0, pending.nextAt - timing.now()));
  const now = timing.now();
  const job = await db.transaction(async tx => {
    const current = (await tx.get(path))?.data;
    if (!current || current.finishedAt || current.nextAt > now || current.leaseUntil > now) return null;
    const [original, chat, typing] = await tx.getAll([originalPath(current), `chats/${current.chatId}`, typingPath(current)]);
    if (!chat || !chat.data.members.includes(current.uid) || original?.data.senderId !== current.uid
        || original.data.kind !== "nudge" || !visible(original.data, chat.data, current.uid, now)
        || now - current.createdAt > 15 * 60000 || !await pessoaNudgeReaction(tx, chat.data, current.uid, current.messageId)) {
      const {nextAt, leaseUntil, lease, ...rest} = current; tx.set(path, {...rest, finishedAt: now}, true); return null;
    }
    const claimed = {...current, lease: crypto.randomUUID(), leaseUntil: new Date(now.getTime() + 30000), nextAt: new Date(now.getTime() + 30000)};
    tx.set(path, claimed, true);
    tx.set(original.path, {...original.data, deliveredAt: original.data.deliveredAt || now, readAt: original.data.readAt || now,
      reactions: {...original.data.reactions, [PESSOA_UID]: current.emoji}}, true);
    if (chat.data.lastMessageId === current.messageId) tx.set(chat.path, {...chat.data, lastDeliveredAt: original.data.deliveredAt || now, lastReadAt: now}, true);
    // Do not replace another response's live typing indicator.
    if (!typing?.data.active || typing.data.updatedAt < new Date(now.getTime() - 8000))
      tx.set(typingPath(current), {active: true, updatedAt: now, jobId: path});
    tx.set(presencePath(current), {active: true, updatedAt: now, jobId: path});
    return claimed;
  });
  if (!job) return;
  let delivered = false, finished = false;
  try {
    await timing.wait(job.typingMs);
    const result = await persistMessage(db, PESSOA_UID, {chatId: job.chatId, messageId: job.replyId, text: job.text}, async (tx, chat) => {
      const [original, current] = await tx.getAll([originalPath(job), path]);
      if (current?.data.lease !== job.lease || !visible(original?.data, chat, job.uid, timing.now())
          || !await pessoaNudgeReaction(tx, chat, job.uid, job.messageId)) throw new ApiError(409, "pessoa-nudge-cancelled");
    });
    delivered = true; await settle(db, path, job, true, timing.now()); finished = true;
    await push(db, env, "notificationOutbox/" + result.jobId);
  } catch (error) {
    if (["pessoa-nudge-cancelled", "permission-denied", "not-found"].includes(error.code)) {
      await settle(db, path, job, true, timing.now()); finished = true;
    } else throw error;
  } finally {
    if (!finished) await settle(db, path, job, delivered, timing.now());
  }
}
export async function drainPessoaNudges(db, env) {
  const now = new Date();
  const jobs = await db.query("pessoaNudgeJobs", [["nextAt", "LESS_THAN_OR_EQUAL", now]], "nextAt", 1);
  for (const job of jobs) await processPessoaNudge(db, env, job.path).catch(() => console.warn("pessoa_nudge_reply_pending"));
  if (jobs.length) return true;
  const old = await db.query("pessoaNudgeJobs", [["finishedAt", "LESS_THAN_OR_EQUAL", new Date(now - 7 * 86400000)]], "finishedAt", 2);
  if (old.length) await db.commit(old.map(job => db.remove(job.path)));
  return false;
}
