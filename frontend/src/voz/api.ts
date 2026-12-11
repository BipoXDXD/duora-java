// Cliente HTTP e validadores estritos sobre unknown para voz (sem valibot/casca no módulo).

import { ErroHttp, requisitarHttp } from "../api/http";
import { clienteDoDocumento } from "../eventos/clienteDoDocumento";
import type {
  AcaoDaChamada,
  ContextoDeVoz,
  CredenciaisTurn,
  EstadoDaChamada,
  Participacao,
  ReferenciaDaChamada,
  ServidorIce,
  SinalDeVoz,
  SinalRecebido,
  VisaoDaChamada,
} from "./tipos";

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ESTADOS_CHAMADA: ReadonlySet<string> = new Set<EstadoDaChamada>([
  "TOCANDO",
  "ATIVA",
  "ENCERRADA",
  "RECUSADA",
  "EXPIRADA",
]);
const PARTICIPACOES: ReadonlySet<string> = new Set<Participacao>(["PROPRIA", "OUTRO_APARELHO", "AINDA_NAO_ENTROU"]);

function ehObjeto(valor: unknown): valor is Record<string, unknown> {
  return typeof valor === "object" && valor !== null && !Array.isArray(valor);
}

function ehUuid(valor: unknown): valor is string {
  return typeof valor === "string" && UUID_REGEX.test(valor);
}

function ehInteiroNaoNegativo(valor: unknown): valor is number {
  return typeof valor === "number" && Number.isSafeInteger(valor) && valor >= 0;
}

function analisarContexto(valor: unknown): ContextoDeVoz | null {
  if (!ehObjeto(valor)) return null;
  if ((valor.tipo !== "ENCONTRO" && valor.tipo !== "CONEXAO") || typeof valor.id !== "string" || valor.id === "") {
    return null;
  }
  return { tipo: valor.tipo, id: valor.id };
}

export function analisarVisaoDaChamada(dados: unknown): VisaoDaChamada | null {
  if (!ehObjeto(dados)) return null;
  const contexto = analisarContexto(dados.contexto);
  if (
    !ehUuid(dados.chamadaId) ||
    contexto === null ||
    typeof dados.estado !== "string" ||
    !ESTADOS_CHAMADA.has(dados.estado) ||
    typeof dados.educado !== "boolean" ||
    !ehInteiroNaoNegativo(dados.versao) ||
    !ehInteiroNaoNegativo(dados.negociacao) ||
    (dados.toqueAte !== null && typeof dados.toqueAte !== "string") ||
    typeof dados.participacao !== "string" ||
    !PARTICIPACOES.has(dados.participacao) ||
    typeof dados.meuMicrofone !== "boolean" ||
    typeof dados.microfoneDoOutro !== "boolean"
  ) {
    return null;
  }
  return {
    chamadaId: dados.chamadaId,
    contexto,
    estado: dados.estado as EstadoDaChamada,
    educado: dados.educado,
    versao: dados.versao,
    negociacao: dados.negociacao,
    toqueAte: dados.toqueAte,
    participacao: dados.participacao as Participacao,
    meuMicrofone: dados.meuMicrofone,
    microfoneDoOutro: dados.microfoneDoOutro,
  };
}

function analisarServidorIce(valor: unknown): ServidorIce | null {
  if (!ehObjeto(valor)) return null;
  const urls = Array.isArray(valor.urls)
    ? valor.urls.every((item) => typeof item === "string" && item.length > 0)
      ? (valor.urls as string[])
      : null
    : typeof valor.urls === "string" && valor.urls.length > 0
      ? [valor.urls]
      : null;
  if (
    urls === null ||
    urls.length === 0 ||
    typeof valor.username !== "string" ||
    typeof valor.credential !== "string"
  ) {
    return null;
  }
  return { urls, username: valor.username, credential: valor.credential };
}

export function analisarCredenciaisTurn(dados: unknown): CredenciaisTurn | null {
  if (
    !ehObjeto(dados) ||
    !Array.isArray(dados.iceServers) ||
    !ehInteiroNaoNegativo(dados.ttlSegundos) ||
    typeof dados.somenteRelay !== "boolean"
  ) {
    return null;
  }
  const iceServers: ServidorIce[] = [];
  for (const item of dados.iceServers) {
    const servidor = analisarServidorIce(item);
    if (servidor === null) return null;
    iceServers.push(servidor);
  }
  return { iceServers, ttlSegundos: dados.ttlSegundos, somenteRelay: dados.somenteRelay };
}

export function analisarReferenciaDaChamada(dados: unknown): ReferenciaDaChamada | null {
  if (!ehObjeto(dados)) return null;
  if (!ehUuid(dados.chamadaId) || !ehInteiroNaoNegativo(dados.versao)) {
    return null;
  }
  return { chamadaId: dados.chamadaId, versao: dados.versao };
}

function analisarCandidato(valor: unknown): RTCIceCandidateInit | null | undefined {
  if (valor === null) return null;
  if (!ehObjeto(valor) || typeof valor.candidate !== "string") return undefined;
  const sdpMid = valor.sdpMid ?? null;
  if (sdpMid !== null && typeof sdpMid !== "string") return undefined;
  const sdpMLineIndex = valor.sdpMLineIndex ?? null;
  if (sdpMLineIndex !== null && (typeof sdpMLineIndex !== "number" || !Number.isInteger(sdpMLineIndex))) {
    return undefined;
  }
  const usernameFragment = valor.usernameFragment ?? null;
  if (usernameFragment !== null && typeof usernameFragment !== "string") return undefined;
  return {
    candidate: valor.candidate,
    sdpMid,
    sdpMLineIndex,
    usernameFragment,
  };
}

export function analisarSinalRecebido(dados: unknown): SinalRecebido | null {
  if (!ehObjeto(dados)) return null;
  if (!ehUuid(dados.chamadaId) || !ehInteiroNaoNegativo(dados.negociacao)) {
    return null;
  }
  const temDescricao = dados.descricao !== undefined && dados.descricao !== null;
  const temCandidato = "candidato" in dados && dados.candidato !== undefined;
  if (temDescricao && temCandidato) {
    // Se descricao estiver presente, candidato não pode estar presente (exceto se fosse omitido).
    return null;
  }
  if (temDescricao) {
    if (!ehObjeto(dados.descricao)) return null;
    const { type, sdp } = dados.descricao;
    if ((type !== "offer" && type !== "answer") || typeof sdp !== "string") {
      return null;
    }
    return {
      chamadaId: dados.chamadaId,
      negociacao: dados.negociacao,
      descricao: { type, sdp },
    };
  }
  if (temCandidato) {
    const candidato = analisarCandidato(dados.candidato);
    if (candidato === undefined) return null;
    return {
      chamadaId: dados.chamadaId,
      negociacao: dados.negociacao,
      candidato,
    };
  }
  return null;
}

function exigirVisao(status: number, dados: unknown): VisaoDaChamada {
  const visao = analisarVisaoDaChamada(dados);
  if (visao === null) {
    throw new ErroHttp({ status, codigo: "RESPOSTA_INVALIDA" });
  }
  return visao;
}

export async function abrirChamada(contexto: ContextoDeVoz, sinal?: AbortSignal): Promise<VisaoDaChamada> {
  const resposta = await requisitarHttp("POST", "/voz/chamadas", {
    corpo: { contexto, clienteId: clienteDoDocumento() },
    sinal,
  });
  return exigirVisao(resposta.status, resposta.dados);
}

export async function obterChamadaAtual(sinal?: AbortSignal): Promise<VisaoDaChamada | null> {
  try {
    const clienteId = encodeURIComponent(clienteDoDocumento());
    const resposta = await requisitarHttp("GET", `/voz/chamadas/atual?clienteId=${clienteId}`, { sinal });
    return exigirVisao(resposta.status, resposta.dados);
  } catch (erro) {
    if (erro instanceof ErroHttp && erro.status === 404) {
      return null;
    }
    throw erro;
  }
}

export async function obterChamadaPorId(chamadaId: string, sinal?: AbortSignal): Promise<VisaoDaChamada | null> {
  try {
    const clienteId = encodeURIComponent(clienteDoDocumento());
    const resposta = await requisitarHttp(
      "GET",
      `/voz/chamadas/${encodeURIComponent(chamadaId)}?clienteId=${clienteId}`,
      { sinal },
    );
    return exigirVisao(resposta.status, resposta.dados);
  } catch (erro) {
    if (erro instanceof ErroHttp && erro.status === 404) {
      return null;
    }
    throw erro;
  }
}

export async function executarAcaoDaChamada(
  chamadaId: string,
  acao: AcaoDaChamada,
  negociacao: number,
  sinal?: AbortSignal,
): Promise<VisaoDaChamada> {
  const resposta = await requisitarHttp("POST", `/voz/chamadas/${encodeURIComponent(chamadaId)}/${acao}`, {
    corpo: { clienteId: clienteDoDocumento(), negociacao },
    sinal,
  });
  return exigirVisao(resposta.status, resposta.dados);
}

export async function retomarChamada(
  chamadaId: string,
  substituir: boolean,
  sinal?: AbortSignal,
): Promise<VisaoDaChamada> {
  const resposta = await requisitarHttp("POST", `/voz/chamadas/${encodeURIComponent(chamadaId)}/retomar`, {
    corpo: { clienteId: clienteDoDocumento(), substituir },
    sinal,
  });
  return exigirVisao(resposta.status, resposta.dados);
}

export async function atualizarMicrofone(
  chamadaId: string,
  negociacao: number,
  ligado: boolean,
  sinal?: AbortSignal,
): Promise<void> {
  await requisitarHttp("PUT", `/voz/chamadas/${encodeURIComponent(chamadaId)}/microfone`, {
    corpo: { clienteId: clienteDoDocumento(), negociacao, ligado },
    sinal,
  });
}

export async function sinalizarChamada(
  chamadaId: string,
  negociacao: number,
  conteudo: SinalDeVoz,
  sinal?: AbortSignal,
): Promise<void> {
  const corpo =
    "descricao" in conteudo && conteudo.descricao !== undefined
      ? { clienteId: clienteDoDocumento(), negociacao, descricao: conteudo.descricao }
      : { clienteId: clienteDoDocumento(), negociacao, candidato: conteudo.candidato ?? null };
  await requisitarHttp("POST", `/voz/chamadas/${encodeURIComponent(chamadaId)}/sinal`, {
    corpo,
    sinal,
  });
}

export async function obterCredenciaisTurn(
  chamadaId: string,
  negociacao: number,
  sinal?: AbortSignal,
): Promise<CredenciaisTurn> {
  const resposta = await requisitarHttp("POST", `/voz/chamadas/${encodeURIComponent(chamadaId)}/credenciais`, {
    corpo: { clienteId: clienteDoDocumento(), negociacao },
    sinal,
  });
  const credenciais = analisarCredenciaisTurn(resposta.dados);
  if (credenciais === null) {
    throw new ErroHttp({ status: resposta.status, codigo: "RESPOSTA_INVALIDA" });
  }
  return credenciais;
}
