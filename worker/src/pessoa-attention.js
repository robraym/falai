import {PESSOA_UID} from "./pessoa.js";

const pendingPath = chatId => `pessoaAttention/${chatId}`;

// Automatic attention after an unanswered message is disabled. Remove any older
// pending reminder when the conversation changes, without affecting manual nudges.
export function updatePessoaAttention(tx, chatId, chat) {
  if (chat.members.includes(PESSOA_UID)) tx.delete(pendingPath(chatId));
}

// Discard jobs scheduled by an older deployment, including those already due.
export async function processPessoaAttention(db, env, path, push, now = new Date()) {
  await db.transaction(async tx => {
    const current = await tx.get(path);
    if (current && current.data.nextAt <= now) tx.delete(path);
  });
  return null;
}

export async function drainPessoaAttention(db, env) {
  const now = new Date();
  const due = await db.query("pessoaAttention", [["nextAt", "LESS_THAN_OR_EQUAL", now]], "nextAt", 1);
  for (const job of due) await processPessoaAttention(db, env, job.path, null, now).catch(() => console.warn("pessoa_attention_cleanup_pending"));
  return due.length > 0;
}
