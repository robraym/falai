import {ApiError, requireValue} from "./validation.js";
import {quota} from "./service.js";
import {PESSOA_ADMIN_EMAIL, PESSOA_UID, PESSOA_ZONE, pessoaAccount} from "./pessoa.js";
import {PESSOA_QUOTES} from "./pessoa-quotes.js";

const SETTINGS = "pessoaAdmin/about", ABOUT = `profileAbout/${PESSOA_UID}`;
const calendar = new Intl.DateTimeFormat("sv-SE", {timeZone: PESSOA_ZONE, year: "numeric", month: "2-digit", day: "2-digit"});
const initial = new Set(["mar-pena", "mar-dor", "infante-obra", "padrao-esforco", "padrao-alma", "horizonte-sonho",
  "henrique-comeco", "quinto-descontente", "sebastiao-eterno", "joao-dever", "fernando-alma", "mostrengo-leme"]);
const extra = new Set(["O poeta é um fingidor.", "Quem tem alma não tem calma.", "Viver não é necessário; o que é necessário é criar.",
  "Nada pequeno é justo e bom.", "Tudo depende do que não existe.", "Não te posso obrigar a amar.",
  "Não sei quantas almas tenho.", "Quem não fui é que é feliz.", "Meu coração é uma barca Que não sabe navegar.",
  "Cada flor é pequenina, Mas tudo junto é feliz.", "Ser feliz é o que importa, Não importa como o ser!",
  "Sei que nunca serás minha, Mas quero ver-te sorrir."]);
const quotes = PESSOA_QUOTES.filter(q => q.voice === "Fernando Pessoa" && (initial.has(q.id) || extra.has(q.text)));
export function pessoaAboutQuote(now = new Date()) {
  const day = calendar.format(now), number = Math.floor(Date.parse(day + "T00:00:00Z") / 86400000);
  return {day, quote: quotes[number % quotes.length]};
}
async function identity(tx) {
  const [account, bot] = await tx.getAll(["pessoaAdmin/account", `users/${PESSOA_UID}`]);
  if (account?.data.botUid !== PESSOA_UID || bot?.data.system !== "pessoa") return false;
  return (await tx.get(`users/${account.data.uid}`))?.data.email === PESSOA_ADMIN_EMAIL;
}
function writeAbout(tx, text, now) {
  if (text) tx.set(ABOUT, {text, updatedAt: now}); else tx.delete(ABOUT);
}
export async function syncPessoaAbout(db, now = new Date()) {
  const {day, quote} = pessoaAboutQuote(now);
  const setting = (await db.get(SETTINGS))?.data;
  if (setting?.automatic === false || setting?.lastAutoDay === day) return;
  await db.transaction(async tx => {
    const current = (await tx.get(SETTINGS))?.data;
    if (current?.automatic === false || current?.lastAutoDay === day || !await identity(tx)) return;
    writeAbout(tx, quote.text, now);
    tx.set(SETTINGS, {automatic: true, lastAutoDay: day, quoteId: quote.id, updatedAt: now});
  });
}
export async function getPessoaAboutSettings(db) {
  await syncPessoaAbout(db);
  const [setting, about] = await db.getAll([SETTINGS, ABOUT]);
  return {about: about?.data.text || "", aboutAutomatic: setting?.data.automatic !== false};
}
export async function setPessoaAbout(db, user, data, now = new Date()) {
  await pessoaAccount(db, user);
  requireValue(typeof data.automatic === "boolean");
  let text;
  if (!data.automatic) {
    requireValue(typeof data.text === "string");
    text = data.text.trim().replace(/\s+/g, " ");
    requireValue(text.length <= 139 && !/[\u0000-\u001f\u007f]/.test(text));
  }
  await quota(db, user.uid, "pessoaAbout", 1, 20);
  return db.transaction(async tx => {
    if (!await identity(tx)) throw new ApiError(403, "permission-denied");
    const {day, quote} = pessoaAboutQuote(now), value = data.automatic ? quote.text : text;
    writeAbout(tx, value, now);
    tx.set(SETTINGS, {automatic: data.automatic, updatedAt: now,
      ...(data.automatic ? {lastAutoDay: day, quoteId: quote.id} : {})});
    return {about: value, aboutAutomatic: data.automatic};
  });
}
