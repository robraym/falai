// Short excerpts of Mensagem (1934), Fernando Pessoa. Original text in the public domain.
// Spelling modernized; line breaks joined. Sources kept for the administration screen.
import extraQuotes from "./pessoa-extra-quotes.json" with {type: "json"};
export const QUOTE_SOURCE = "https://pt.wikisource.org/wiki/Anexo:Imprimir/Mensagem_(Fernando_Pessoa,_1934)";
const initialQuotes = [
  ["mar-pena", "Tudo vale a pena se a alma não é pequena.", "Mar Português"],
  ["mar-dor", "Quem quer passar além do Bojador tem que passar além da dor.", "Mar Português"],
  ["infante-obra", "Deus quer, o homem sonha, a obra nasce.", "O Infante"],
  ["padrao-esforco", "O esforço é grande e o homem é pequeno.", "Padrão"],
  ["padrao-alma", "A alma é divina e a obra é imperfeita.", "Padrão"],
  ["horizonte-sonho", "O sonho é ver as formas invisíveis.", "Horizonte"],
  ["henrique-comeco", "Todo começo é involuntário.", "O Conde D. Henrique"],
  ["tereja-mundo", "Cada uma é todo o mundo a sós.", "D. Tareja"],
  ["joao-hora", "O homem e a hora são um só quando Deus faz e a história é feita.", "D. João, o Primeiro"],
  ["quinto-descontente", "Ser descontente é ser homem.", "O Quinto Império"],
  ["nau-hora", "Não sei a hora, mas sei que há a hora.", "A Última Nau"],
  ["sebastiao-eterno", "É o que eu me sonhei que eterno dura.", "D. Sebastião"],
  ["joao-dever", "Cumpri contra o Destino o meu dever.", "D. Duarte, Rei de Portugal"],
  ["pedro-palavra", "Fiel à palavra dada e à ideia tida.", "D. Pedro, Regente de Portugal"],
  ["fernando-alma", "Cheio de Deus, não temo o que virá.", "D. Fernando, Infante de Portugal"],
  ["mostrengo-leme", "Aqui ao leme sou mais do que eu.", "O Mostrengo"],
  ["timbre-mar", "Braços cruzados, fita além do mar.", "A Cabeça do Grifo"],
  ["horizonte-cores", "Mais perto, abre-se a terra em sons e cores.", "Horizonte"],
  ["prece-distancia", "E outra vez conquistemos a Distância.", "Prece"],
  ["mostrengo-vontade", "Manda a vontade, que me ata ao leme.", "O Mostrengo"]
].map(([id, text, poem]) => ({id, text, poem, voice: "Fernando Pessoa", source: QUOTE_SOURCE}));
const seen = new Set();
export const PESSOA_QUOTES = [...initialQuotes, ...extraQuotes].filter(quote => {
  const key = quote.text.normalize("NFKD").replace(/\p{M}/gu, "").replace(/[^\p{L}\p{N}]/gu, "").toLowerCase();
  if (seen.has(key)) return false;
  seen.add(key); return true;
});
export function renderPessoaQuote(quote) {
  return quote.voice === "Fernando Pessoa" ? quote.text : `${quote.text}\n— ${quote.voice}`;
}
export function choosePessoaQuote(available, sentCount) {
  const own = available.filter(quote => quote.voice === "Fernando Pessoa");
  const others = available.filter(quote => quote.voice !== "Fernando Pessoa");
  const pool = own.length && others.length ? sentCount % 4 === 3 ? others : own : available;
  return pool[crypto.getRandomValues(new Uint32Array(1))[0] % pool.length];
}
