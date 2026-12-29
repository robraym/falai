import {ApiError, requireValue, chatId} from "./validation.js";
import {verifyUser, serviceAccount} from "./google.js";
import {Firestore} from "./firestore.js";
import {registerProfile, discoverContacts, openChat, persistMessage, quota, MESSAGE_QUOTA_LIMIT, registerDevice, unregisterDevice, acknowledgeMessages, updateProfilePhoto, updateProfileAbout, sendNudge, uploadChatMedia, downloadChatMedia, deleteChatMedia} from "./service.js";
import {dispatchJob, drainOutbox, sendPush} from "./push.js";
import {changeMessage, deleteConversation, clearConversation, setMessageReaction} from "./mutations.js";
import {setDefaultTimer, setChatTimer, expireMessages} from "./timers.js";
import {archiveConversation} from "./archives.js";
import {receiveRelease, getAppUpdate, drainRelease} from "./releases.js";
import {PESSOA_UID, pessoaAccount, getPessoaSettings, getPessoaRecipients, setPessoaPhoto, savePessoaSchedule, deletePessoaSchedule, drainPessoa} from "./pessoa.js";
import {getPessoaAiSettings, setPessoaAi, queuePessoaReply, processPessoaReply, drainPessoaReplies} from "./pessoa-ai.js";
import {getPessoaAboutSettings, setPessoaAbout, syncPessoaAbout} from "./pessoa-about.js";
import {processPessoaNudge, drainPessoaNudges} from "./pessoa-nudge.js";
import {drainPessoaAttention} from "./pessoa-attention.js";
import {getUsage, reportUsage} from "./usage.js";
import {mirrorMessage, setPresence, getPresence, setTyping, getTyping, countCloudOp} from "./cloud.js";

const VERSION = "falai-worker-1";
let lastHealth;
function response(value, status = 200) {
  return new Response(JSON.stringify(value), {status, headers: {"Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff"}});
}
async function readBody(request) {
  if (Number(request.headers.get("content-length") || 0) > 32768) throw new ApiError(413, "request-too-large");
  const reader = request.body?.getReader(); if (!reader) throw new ApiError(400, "invalid-argument");
  const chunks = []; let size = 0;
  while (true) {
    const {done, value} = await reader.read(); if (done) break;
    size += value.length; if (size > 32768) { await reader.cancel(); throw new ApiError(413, "request-too-large"); } chunks.push(value);
  }
  const bytes = new Uint8Array(size); let offset = 0; for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.length; }
  try { const value = JSON.parse(new TextDecoder().decode(bytes)); requireValue(value && typeof value === "object" && !Array.isArray(value)); return value; }
  catch { throw new ApiError(400, "invalid-argument"); }
}
async function readMedia(request) {
  const maximum = 512 * 1024;
  if (Number(request.headers.get("content-length") || 0) > maximum) throw new ApiError(413, "request-too-large");
  const reader = request.body?.getReader(); if (!reader) throw new ApiError(400, "invalid-argument");
  const chunks = []; let size = 0;
  while (true) { const {done, value} = await reader.read(); if (done) break;
    size += value.length; if (size > maximum) { await reader.cancel(); throw new ApiError(413, "request-too-large"); } chunks.push(value); }
  const bytes = new Uint8Array(size); let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.length; }
  return bytes;
}
async function health(env, db) {
  if (lastHealth?.until > Date.now()) return lastHealth.value;
  serviceAccount(env);
  // Tests real OAuth, Firestore permission and readiness of the outbox composite index.
  await db.query("notificationOutbox", [["status", "EQUAL", "pending"], ["nextAttemptAt", "LESS_THAN_OR_EQUAL", new Date()]], "nextAttemptAt", 1);
  await sendPush(env, null, null, true); // validate_only: nothing is delivered to any device or topic.
  const value = {service: "Falaí", version: VERSION, database: "ok", fcmValidation: "ok"};
  lastHealth = {until: Date.now() + 300000, value}; return value;
}
export default {
  async fetch(request, env, context) {
    try {
      const url = new URL(request.url);
      const db = new Firestore(env);
      if (request.method === "POST" && url.pathname === "/hooks/github/releases") {
        const result = await receiveRelease(request, env, db);
        if (result.accepted && request.headers.get("x-github-event") === "release")
          context.waitUntil(drainRelease(db, env).catch(() => console.warn("release_push_pending")));
        return response(result);
      }
      if (request.method === "GET" && url.pathname === "/health") return response(await health(env, db));
      // Só percentuais/valores de consumo do dia (widget); nenhum dado de usuário.
      if (request.method === "GET" && url.pathname === "/v1/usage") return response(await getUsage(env));
      // Reporte de consumo de cliente/vigia autenticado (estimativa; teto por reporte).
      if (request.method === "POST" && url.pathname === "/v1/usage/report") {
        const auth = request.headers.get("Authorization") || "";
        if (!auth.startsWith("Bearer ")) throw new ApiError(401, "unauthenticated");
        await verifyUser(auth.slice(7), env.FIREBASE_PROJECT_ID);
        return response(reportUsage(await readBody(request)));
      }
      if (request.method !== "POST" || !url.pathname.startsWith("/v1/")) return response({error: "not-found"}, 404);
      const action = url.pathname.slice(4);
      const handlers = {registerProfile, discoverContacts, openChat, registerDevice, unregisterDevice, acknowledgeMessages, updateProfilePhoto, updateProfileAbout, sendNudge, getAppUpdate,
        deleteChatMedia,
        setPresence: (db, user, data) => setPresence(env, user.uid, String(data.deviceId || "app"), data.active, db),
        getPresence: (db, user, data) => getPresence(env, String(data.uid || ""), db),
        setTyping: (db, user, data) => setTyping(env, String(data.chatId || ""), user.uid, data.active, db),
        getTyping: (db, user, data) => getTyping(env, String(data.chatId || ""), String(data.uid || ""), db),
        getPessoaSettings: async (db, user) => ({...await getPessoaSettings(db, user), ...await getPessoaAiSettings(db, user), ...await getPessoaAboutSettings(db)}),
        getPessoaAiUsage: async (db, user) => { await pessoaAccount(db, user); return getPessoaAiSettings(db, user); },
        getPessoaRecipients, setPessoaPhoto, savePessoaSchedule, deletePessoaSchedule, setPessoaAi, setPessoaAbout,
        editMessage: (db, user, data) => changeMessage(db, user, data, true), deleteMessage: changeMessage,
        deleteConversation, clearConversation, archiveConversation, setMessageReaction, setDefaultTimer, setChatTimer};
      if (!(Object.hasOwn(handlers, action) || ["sendMessage", "uploadChatMedia", "downloadChatMedia"].includes(action))) return response({error: "not-found"}, 404);
      const auth = request.headers.get("Authorization") || "";
      if (!auth.startsWith("Bearer ")) throw new ApiError(401, "unauthenticated");
      const user = await verifyUser(auth.slice(7), env.FIREBASE_PROJECT_ID);
      if (action === "uploadChatMedia") {
        const mime = request.headers.get("Content-Type");
        if (!["image/jpeg", "audio/aac"].includes(mime)) throw new ApiError(400, "invalid-argument");
        return response(await uploadChatMedia(db, user, request.headers.get("X-Chat-Id"), request.headers.get("X-Message-Id"), await readMedia(request), mime, env));
      }
      if (action === "downloadChatMedia") {
        const bytes = await downloadChatMedia(db, user, await readBody(request), env);
        return new Response(bytes, {headers: {"Content-Type": "application/octet-stream", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff"}});
      }
      const data = await readBody(request);
      if (action === "sendMessage") {
        await quota(db, user.uid, "messages", 1, MESSAGE_QUOTA_LIMIT, typeof data.chatId === "string" && typeof data.messageId === "string" ? `${data.chatId}_${data.messageId}` : undefined);
        const result = await persistMessage(db, user.uid, data);
        context.waitUntil(mirrorMessage(env, {chatId: data.chatId, messageId: data.messageId, senderId: user.uid, kind: data.kind, text: data.text}).catch(() => {}));
        context.waitUntil(countCloudOp(env, "workerRequests").catch(() => {}));
        // Retry can also nudge an existing pending job; no message or outbox is recreated.
        const pessoaChat = data.chatId === await chatId(user.uid, PESSOA_UID);
        if (!pessoaChat) context.waitUntil(dispatchJob(db, env, "notificationOutbox/" + result.jobId).catch(() => console.warn("push_pending")));
        // Queue durably before replying to the client; a generation failure never rejects the sent message.
        const pessoaJob = await queuePessoaReply(db, user, data).catch(() => { console.warn("pessoa_ai_queue_pending"); return null; });
        if (pessoaJob) context.waitUntil(processPessoaReply(db, env, pessoaJob).catch(() => console.warn("pessoa_ai_reply_pending")));
        return response({messageId: result.messageId});
      }
      const result = await handlers[action](db, user, data);
      if (result.pessoaNudgeJob) context.waitUntil(processPessoaNudge(db, env, result.pessoaNudgeJob).catch(() => console.warn("pessoa_nudge_reply_pending")));
      if (result.jobId) context.waitUntil(dispatchJob(db, env, "notificationOutbox/" + result.jobId).catch(() => console.warn("push_pending")));
      return response(result);
    } catch (error) {
      return response({error: error instanceof ApiError ? error.code : "unavailable"}, error instanceof ApiError ? error.status : 503);
    }
  },
  async scheduled(controller, env, context) {
    context.waitUntil((async () => {
      const db = new Firestore(env);
      if (await drainPessoaNudges(db, env).catch(() => { console.warn("pessoa_nudge_drain_pending"); return false; })) return;
      if (await drainPessoaAttention(db, env).catch(() => { console.warn("pessoa_attention_drain_pending"); return false; })) return;
      if (await drainPessoaReplies(db, env).catch(() => { console.warn("pessoa_ai_drain_pending"); return false; })) return;
      await syncPessoaAbout(db).catch(() => console.warn("pessoa_about_pending"));
      await drainPessoa(db).catch(() => console.warn("pessoa_schedule_pending"));
      await drainOutbox(db, env).catch(() => console.warn("outbox_retry_failed"));
      await expireMessages(db).catch(() => console.warn("message_expiry_failed"));
      await drainRelease(db, env).catch(() => console.warn("release_push_pending"));
    })());
  }
};
