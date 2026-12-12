// As notificações do Duora: o push traz tipo, referência opcional e idioma, e título, corpo, tag e
// destino são textos fixos daqui. Nenhum outro campo do payload chega à notificação: a tela bloqueada
// não mostra nada pessoal, e o clique nunca abre um endereço vindo de fora.

import { escolherTextos, type Idioma } from "../idioma/catalogo";

/** A mensagem que a página manda ao worker para saber se ele já trata push (resposta em ports[0]). */
export const MENSAGEM_DE_CAPACIDADES = "duora.capacidades";

const TITULO = "Duora";
const ICONE = "/assets/icones/icone-192.png";
const CHAVES = ["tipo", "conexaoId", "idioma"];
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

/** O renotify ainda vale no Chrome, mas saiu do NotificationOptions do TypeScript. */
export interface OpcoesDaNotificacao extends NotificationOptions {
  body: string;
  tag: string;
  renotify: boolean;
  icon: string;
  data: { url: string };
}

export interface NotificacaoDoDuora {
  titulo: string;
  opcoes: OpcoesDaNotificacao;
}

interface DestinoDoTipo {
  tag: string;
  url: string;
}

/** O worker não lê o cookie: o idioma é o da conta, que vem no payload. */
const textosEm = (idioma: Idioma) =>
  escolherTextos(idioma, {
    pt: {
      compativel: "Alguém compatível está esperando agora.",
      mensagem: "Você tem uma mensagem nova no Duora.",
      lembrete: "Uma conversa está esperando você no Duora.",
      chamada: "Abra o Duora para ver a novidade.",
      generica: "Abra o Duora para ver a novidade.",
    },
    en: {
      compativel: "Someone compatible is waiting right now.",
      mensagem: "You have a new message on Duora.",
      lembrete: "A conversation is waiting for you on Duora.",
      chamada: "Open Duora to see what's new.",
      generica: "Open Duora to see what's new.",
    },
  });

type TipoConhecido = Exclude<keyof ReturnType<typeof textosEm>, "generica">;

const DESTINOS: Readonly<Record<TipoConhecido, DestinoDoTipo>> = {
  compativel: { tag: "duora-compativel", url: "/encontrar" },
  mensagem: { tag: "duora-mensagem", url: "/conexoes" },
  lembrete: { tag: "duora-lembrete", url: "/conexoes" },
  chamada: { tag: "duora-chamada", url: "/conexoes" },
};

const DESTINO_GENERICO: DestinoDoTipo = { tag: "duora", url: "/" };

/** Monta a notificação a partir do texto do push; vazio, inválido ou tipo desconhecido vira a genérica. */
export function notificacaoDoPush(texto: string | null): NotificacaoDoDuora {
  const dados = lerPayload(texto);
  const tipo = tipoConhecido(dados?.tipo ?? null);
  const corpo = textosEm(dados?.idioma ?? "pt")[tipo ?? "generica"];
  const { tag, url: generica } = tipo === null ? DESTINO_GENERICO : DESTINOS[tipo];
  const url =
    dados !== null && (dados.tipo === "mensagem" || dados.tipo === "chamada") && dados.conexaoId !== null
      ? `/conexoes/${dados.conexaoId}`
      : generica;
  return { titulo: TITULO, opcoes: { body: corpo, tag, renotify: false, icon: ICONE, data: { url } } };
}

function lerPayload(texto: string | null): { tipo: string; conexaoId: string | null; idioma: Idioma } | null {
  if (!texto) {
    return null;
  }
  let dados: unknown;
  try {
    dados = JSON.parse(texto);
  } catch {
    return null;
  }
  if (typeof dados !== "object" || dados === null || !("tipo" in dados) || typeof dados.tipo !== "string") {
    return null;
  }
  const conexaoId = "conexaoId" in dados ? dados.conexaoId : null;
  const estrito = Object.keys(dados).every((chave) => CHAVES.includes(chave));
  return {
    tipo: dados.tipo,
    conexaoId: estrito && typeof conexaoId === "string" && UUID.test(conexaoId) ? conexaoId : null,
    idioma: "idioma" in dados && dados.idioma === "en" ? "en" : "pt",
  };
}

function tipoConhecido(tipo: string | null): TipoConhecido | null {
  return tipo !== null && Object.hasOwn(DESTINOS, tipo) ? (tipo as TipoConhecido) : null;
}

/**
 * Só um caminho desta origem: começa com "/" e não com "//" nem "/\" (endereço de outro host). Um
 * caractere de controle também recusa: o URL parser descarta tab e quebra de linha, e "/\t/x" viraria
 * "//x". O resto vira "/".
 */
export function urlSegura(url: unknown): string {
  if (typeof url !== "string" || !url.startsWith("/") || url.startsWith("//") || url.startsWith("/\\")) {
    return "/";
  }
  // eslint-disable-next-line no-control-regex -- recusar caracteres de controle é o objetivo
  return /[\u0000-\u001F\u007F]/.test(url) ? "/" : url;
}

/** A janela desta origem já no caminho de destino (a query não conta); outra janela não serve. */
export function janelaParaFocar<T extends { url: string }>(
  janelas: readonly T[],
  destino: string,
  origem: string,
): T | undefined {
  const caminho = new URL(destino, origem).pathname;
  return janelas.find((janela) => {
    const url = new URL(janela.url);
    return url.origin === origem && url.pathname === caminho;
  });
}

/** O corpo do PUT /api/push/inscricao (o mesmo de api/push.ts). */
export interface CorpoDaInscricao {
  endpoint: string;
  chaves: { p256dh: string; auth: string };
}

/** Converte o toJSON() da inscrição; sem endpoint ou sem as duas chaves, null. */
export function corpoDaInscricao(json: PushSubscriptionJSON): CorpoDaInscricao | null {
  const p256dh = json.keys?.["p256dh"];
  const auth = json.keys?.["auth"];
  if (!json.endpoint || !p256dh || !auth) {
    return null;
  }
  return { endpoint: json.endpoint, chaves: { p256dh, auth } };
}
