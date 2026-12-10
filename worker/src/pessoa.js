import {ApiError, validUid, chatId, requireValue} from "./validation.js";
import {validatePhoto} from "./photo.js";
import {quota} from "./service.js";
import {addUnread} from "./unread.js";
import {expiration, applyLatestAccountTimer} from "./timers.js";
import {PESSOA_QUOTES, QUOTE_SOURCE, choosePessoaQuote, renderPessoaQuote} from "./pessoa-quotes.js";
import {PESSOA_INITIAL_PHOTO} from "./pessoa-photo.js";
import {updatePessoaAttention} from "./pessoa-attention.js";

export const PESSOA_ADMIN_EMAIL = "robson.raymundo@gmail.com";
export const PESSOA_UID = "falai_system_fernando_pessoa";
export const PESSOA_ZONE = "America/Sao_Paulo";
const NAME = "Fernando Pessoa", CONFIG = "pessoaAdmin/account";
const dateFormat = new Intl.DateTimeFormat("sv-SE", {timeZone: PESSOA_ZONE,
  year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hourCycle: "h23"});
function parts(date) { return Object.fromEntries(dateFormat.formatToParts(date).filter(p => p.type !== "literal").map(p => [p.type, Number(p.value)])); }
function localInstant(year, month, day, hour, minute) {
  const wall = Date.UTC(year, month - 1, day, hour, minute); let guess = wall;
  for (let i = 0; i < 4; i++) {
    const p = parts(new Date(guess));
    const delta = wall - Date.UTC(p.year, p.month - 1, p.day, p.hour, p.minute);
    guess += delta; if (!delta) break;
  }
  const p = parts(new Date(guess));
  return p.year === year && p.month === month && p.day === day && p.hour === hour && p.minute === minute ? new Date(guess) : null;
}
export function nextPessoaTime(schedule, after) {
  const [hour, minute] = schedule.time.split(":").map(Number), today = parts(after);
  if (schedule.mode === "once") {
    const [year, month, day] = schedule.date.split("-").map(Number);
    const at = localInstant(year, month, day, hour, minute);
    return at && at > after ? at : null;
  }
  for (let offset = 0; offset <= 8; offset++) {
    const day = new Date(Date.UTC(today.year, today.month - 1, today.day + offset));
    if (!schedule.days.includes(day.getUTCDay())) continue;
    const at = localInstant(day.getUTCFullYear(), day.getUTCMonth() + 1, day.getUTCDate(), hour, minute);
    if (at && at > after) return at;
  }
  return null;
}
export function validatePessoaSchedule(data, now = new Date()) {
  requireValue(validUid(data.recipientId) && typeof data.enabled === "boolean"
    && ["weekly", "once"].includes(data.mode) && typeof data.time === "string"
    && /^(?:[01]\d|2[0-3]):[0-5]\d$/.test(data.time));
  const schedule = {recipientId: data.recipientId, enabled: data.enabled, mode: data.mode, time: data.time, timeZone: PESSOA_ZONE};
  if (data.mode === "weekly") {
    requireValue(Array.isArray(data.days) && data.days.length > 0 && data.days.length <= 7
      && data.days.every(day => Number.isInteger(day) && day >= 0 && day <= 6));
    schedule.days = [...new Set(data.days)].sort();
  } else {
    requireValue(typeof data.date === "string" && /^\d{4}-\d{2}-\d{2}$/.test(data.date));
    schedule.date = data.date;
    const next = nextPessoaTime(schedule, now);
    requireValue(next && next - now <= 366 * 86400000);
  }
  return schedule;
}
function admin(user) {
  if (user.email !== PESSOA_ADMIN_EMAIL || !validUid(user.uid)) throw new ApiError(403, "permission-denied");
}
export async function pessoaAccount(db, user) {
  admin(user);
  const config = await ensurePessoaIdentity(db, user.uid);
  await repairScheduleIdentity(db, config);
  return config;
}
async function ensurePessoaIdentity(db, requesterUid) {
  return db.transaction(async tx => {
    const current = await tx.get(CONFIG);
    const ownerUid = requesterUid || current?.data.uid;
    if (!ownerUid) return null;
    if (current && current.data.uid !== ownerUid) throw new ApiError(403, "permission-denied");
    const [owner, bot] = await tx.getAll([`users/${ownerUid}`, `users/${PESSOA_UID}`]);
    if (!owner || owner.data.email !== PESSOA_ADMIN_EMAIL) throw new ApiError(403, "permission-denied");
    if (bot && bot.data.system !== "pessoa") throw new ApiError(409, "pessoa-account-conflict");
    const result = {uid: ownerUid, botUid: PESSOA_UID, scheduleCount: current?.data.scheduleCount || 0,
      createdAt: current?.data.createdAt || new Date(), identityVersion: 2,
      schedulesVersion: !current ? 2 : current.data.botUid === PESSOA_UID ? current.data.schedulesVersion || 0 : 0};
    if (!current || current.data.identityVersion !== 2 || current.data.botUid !== PESSOA_UID) tx.set(CONFIG, result);
    if (!bot) {
      // A dedicated server-owned identity, with no Google account, email or directory entry.
      tx.set(`users/${PESSOA_UID}`, {name: NAME, system: "pessoa", createdAt: new Date()}, false);
      tx.set(`profileNames/${PESSOA_UID}`, {name: NAME});
      tx.set(`profilePhotos/${PESSOA_UID}`, {photo: PESSOA_INITIAL_PHOTO, updatedAt: new Date()});
    }
    return result;
  });
}
async function repairScheduleIdentity(db, config) {
  if (!config || config.schedulesVersion === 2) return;
  const schedules = await db.query("pessoaSchedules", [], undefined, 20);
  await db.transaction(async tx => {
    const [latest, ...records] = await tx.getAll([CONFIG, ...schedules.map(doc => doc.path)]);
    if (latest?.data.uid !== config.uid || latest.data.botUid !== PESSOA_UID) throw new ApiError(403, "permission-denied");
    for (const doc of records) if (doc && doc.data.ownerUid === config.uid && doc.data.botUid !== PESSOA_UID)
      tx.set(doc.path, {...doc.data, botUid: PESSOA_UID}, true);
    tx.set(CONFIG, {...latest.data, schedulesVersion: 2}, true);
  });
}
export async function getPessoaSettings(db, user) {
  const config = await pessoaAccount(db, user);
  const [schedules, users] = await Promise.all([
    db.query("pessoaSchedules", [], undefined, 20),
    db.list("users")
  ]);
  const history = await db.getAll(schedules.map(doc => `pessoaHistory/${doc.data.recipientId}`));
  const used = new Map(history.filter(Boolean).map(doc => [doc.path.split("/").pop(), doc.data.used || []]));
  const recipients = new Map(pessoaRecipients(users.documents, config.botUid, user.uid).map(recipient => [recipient.uid, recipient]));
  // Keep existing schedules editable even if the administrator archived/deleted the original conversation.
  for (const doc of schedules) if (!recipients.has(doc.data.recipientId)) recipients.set(doc.data.recipientId,
    {uid: doc.data.recipientId, name: doc.data.recipientName, self: doc.data.recipientId === user.uid});
  return {botUid: config.botUid, name: NAME, timeZone: PESSOA_ZONE, quoteCount: PESSOA_QUOTES.length, quotes: PESSOA_QUOTES,
    source: QUOTE_SOURCE, recipients: [...recipients.values()], recipientsNextPage: users.nextPageToken,
    schedules: schedules.map(doc => ({...doc.data, remaining: PESSOA_QUOTES.filter(q => !(used.get(doc.data.recipientId) || []).includes(q.id)).length}))};
}
function pessoaRecipients(documents, botUid, ownerUid) {
  return documents.map(doc => ({uid: doc.path.split("/").pop(), name: doc.data.name || "Contato"}))
    .filter(recipient => validUid(recipient.uid) && recipient.uid !== botUid)
    .map(recipient => ({...recipient, self: recipient.uid === ownerUid}));
}
export async function getPessoaRecipients(db, user, data) {
  const config = await pessoaAccount(db, user);
  requireValue(typeof data.pageToken === "string" && data.pageToken.length <= 8192);
  const result = await db.list("users", data.pageToken);
  return {recipients: pessoaRecipients(result.documents, config.botUid, user.uid), recipientsNextPage: result.nextPageToken};
}
export async function setPessoaPhoto(db, user, data) {
  const config = await pessoaAccount(db, user);
  const photo = data.photo === null ? null : validatePhoto(data.photo);
  await quota(db, user.uid, "pessoaPhoto", 1, 20);
  await db.commit([photo === null ? db.remove(`profilePhotos/${config.botUid}`)
    : db.write(`profilePhotos/${config.botUid}`, {photo, updatedAt: new Date()})]);
  return {ok: true, botUid: config.botUid};
}
export async function savePessoaSchedule(db, user, data) {
  const config = await pessoaAccount(db, user), now = new Date();
  const schedule = validatePessoaSchedule(data, now);
  requireValue(schedule.recipientId !== config.botUid);
  await quota(db, user.uid, "pessoaSchedule", 1, 60);
  return db.transaction(async tx => {
    const path = `pessoaSchedules/${schedule.recipientId}`;
    const [existing, recipient, counts, history] = await tx.getAll([path, `users/${schedule.recipientId}`, CONFIG, `pessoaHistory/${schedule.recipientId}`]);
    if (!recipient) throw new ApiError(404, "not-found");
    if (!existing && counts.data.scheduleCount >= 20) throw new ApiError(429, "resource-exhausted");
    const remaining = PESSOA_QUOTES.some(q => !(history?.data.used || []).includes(q.id));
    let nextAt = schedule.enabled && remaining ? nextPessoaTime(schedule, now) : null;
    const saved = {...schedule, ownerUid: user.uid, botUid: config.botUid, recipientName: recipient.data.name,
      status: !remaining ? "exhausted" : schedule.enabled ? "active" : "paused", updatedAt: now,
      ...(existing?.data.lastSentAt ? {lastSentAt: existing.data.lastSentAt} : {}), ...(nextAt ? {nextAt} : {})};
    if (!remaining) saved.enabled = false;
    tx.set(path, saved);
    if (!existing) tx.set(CONFIG, {...counts.data, scheduleCount: counts.data.scheduleCount + 1}, true);
    return {ok: true};
  });
}
export async function deletePessoaSchedule(db, user, data) {
  await pessoaAccount(db, user); requireValue(validUid(data.recipientId));
  return db.transaction(async tx => {
    const path = `pessoaSchedules/${data.recipientId}`, [schedule, config] = await tx.getAll([path, CONFIG]);
    if (schedule) { tx.delete(path); tx.set(CONFIG, {...config.data, scheduleCount: Math.max(0, config.data.scheduleCount - 1)}, true); }
    // Keep quote history so deleting and recreating a schedule cannot repeat a phrase.
    return {ok: true};
  });
}
export async function sendPessoaDue(db, recipientId, now = new Date()) {
  const messageId = crypto.randomUUID();
  return db.transaction(async tx => {
    const path = `pessoaSchedules/${recipientId}`, historyPath = `pessoaHistory/${recipientId}`;
    const [doc, history, config] = await tx.getAll([path, historyPath, CONFIG]);
    const schedule = doc?.data;
    if (!schedule?.enabled || !(schedule.nextAt instanceof Date) || schedule.nextAt > now) return null;
    if (!config || config.data.uid !== schedule.ownerUid || config.data.botUid !== PESSOA_UID || schedule.botUid !== PESSOA_UID) throw new ApiError(403, "permission-denied");
    const [bot, recipient, owner] = await tx.getAll([`users/${schedule.botUid}`, `users/${recipientId}`, `users/${schedule.ownerUid}`]);
    if (!bot || bot.data.system !== "pessoa" || !recipient || owner?.data.email !== PESSOA_ADMIN_EMAIL) {
      const {nextAt, ...paused} = schedule; tx.set(path, {...paused, enabled: false, status: "account-unavailable"}, true); return null;
    }
    const used = history?.data.used || [], available = PESSOA_QUOTES.filter(q => !used.includes(q.id));
    if (!available.length) {
      const {nextAt, ...paused} = schedule; tx.set(path, {...paused, enabled: false, status: "exhausted"}, true); return null;
    }
    const quote = choosePessoaQuote(available, used.length), quoteText = renderPessoaQuote(quote);
    const id = await chatId(schedule.botUid, recipientId), chatPath = `chats/${id}`;
    const [previous, botTimer, recipientTimer] = await tx.getAll([chatPath, `messageDefaults/${schedule.botUid}`, `messageDefaults/${recipientId}`]);
    const chat = previous?.data || {members: [schedule.botUid, recipientId].sort(), names: {[schedule.botUid]: NAME, [recipientId]: recipient.data.name}, timerHours: 0};
    if (!chat.members.includes(schedule.botUid) || !chat.members.includes(recipientId)) throw new ApiError(403, "permission-denied");
    chat.names = {...chat.names, [schedule.botUid]: NAME, [recipientId]: recipient.data.name};
    const changed = applyLatestAccountTimer(chat, [{uid: schedule.botUid, data: botTimer?.data}, {uid: recipientId, data: recipientTimer?.data}], now);
    const expiresAt = expiration(chat, now), jobId = `${id}_${messageId}`;
    addUnread(chat, recipientId, expiresAt);
    tx.set(`${chatPath}/messages/${messageId}`, {text: quoteText, senderId: schedule.botUid, createdAt: now, expiresAt, expired: false, unreadTracked: true}, false);
    updatePessoaAttention(tx, id, chat, schedule.botUid, messageId, "message", now);
    tx.set(chatPath, {...chat, lastText: quoteText, updatedAt: now, lastMessageId: messageId, lastSenderId: schedule.botUid,
      lastKind: "message", lastExpiresAt: expiresAt, lastExpired: false, lastDeliveredAt: null, lastReadAt: null, lastDeleted: false, previewHiddenFor: []});
    if (changed) tx.set(`${chatPath}/timerEvents/default-${messageId}`, {hours: chat.timerHours, changedBy: chat.timerChangedBy, createdAt: now, source: "account"}, false);
    tx.set(`notificationOutbox/${jobId}`, {chatId: id, messageId, recipientId, createdAt: now, expiresAt, nextAttemptAt: now, status: "pending", attempts: 0, sentDeviceIds: []}, false);
    if (expiresAt) tx.set(`messageExpiry/${jobId}`, {chatId: id, messageId, expiresAt}, false);
    tx.set(historyPath, {used: [...used, quote.id], lastQuote: quoteText, lastPoem: quote.poem, lastSentAt: now});
    // A scheduled send also counts as activity, without holding the identity online afterwards.
    tx.set(`presence/${PESSOA_UID}/sessions/scheduled`, {active: false, updatedAt: now});
    const {nextAt, ...saved} = schedule;
    const next = schedule.mode === "weekly" && available.length > 1 ? nextPessoaTime(schedule, now) : null;
    tx.set(path, {...saved, lastSentAt: now, enabled: !!next, status: available.length === 1 ? "exhausted" : next ? "active" : "finished", ...(next ? {nextAt: next} : {})}, true);
    return {jobId};
  });
}
export async function drainPessoa(db) {
  // One indexed query, two bounded atomic sends per minute. Never scans every user.
  const now = new Date();
  const due = await db.query("pessoaSchedules", [["nextAt", "LESS_THAN_OR_EQUAL", now]], "nextAt", 2);
  if (due.length) {
    const config = await ensurePessoaIdentity(db);
    if (!config) return;
    await repairScheduleIdentity(db, config);
  }
  for (const schedule of due) await sendPessoaDue(db, schedule.path.split("/").pop(), now);
}
