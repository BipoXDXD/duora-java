// Cliente privado do feedback opcional pós-encontro.

import { ErroHttp, requisitarHttp } from "./http";

export type RespostaDeFeedback = "SIM" | "TALVEZ" | "NAO";

export interface SituacaoFeedback {
  pode: boolean;
}

function ehSituacaoFeedback(dados: unknown): dados is SituacaoFeedback {
  if (typeof dados !== "object" || dados === null) {
    return false;
  }
  const obj = dados as Record<string, unknown>;
  return typeof obj.pode === "boolean";
}

function ehFeedbackRegistrado(dados: unknown): dados is { registrado: true } {
  if (typeof dados !== "object" || dados === null) {
    return false;
  }
  const obj = dados as Record<string, unknown>;
  return obj.registrado === true;
}

/** Consulta se a pessoa autenticada ainda pode enviar feedback sobre o encontro encerrado. */
export async function obterSituacaoFeedback(encontroId: string, sinal?: AbortSignal): Promise<SituacaoFeedback> {
  const resposta = await requisitarHttp("GET", `/encontros/${encodeURIComponent(encontroId)}/feedback`, { sinal });
  if (!ehSituacaoFeedback(resposta.dados)) {
    throw new ErroHttp({ status: resposta.status, codigo: "RESPOSTA_INVALIDA" });
  }
  return { pode: resposta.dados.pode };
}

/** Registra uma única resposta de feedback opcional com comentário opcional (até 500 caracteres). */
export async function enviarFeedback(
  encontroId: string,
  resposta: RespostaDeFeedback,
  comentario?: string,
  chaveIdempotencia?: string,
): Promise<void> {
  const texto = comentario?.trim();
  const corpo = texto !== undefined && texto !== "" ? { resposta, comentario: texto } : { resposta };
  const cabecalhos =
    chaveIdempotencia !== undefined && chaveIdempotencia !== "" ? { "Idempotency-Key": chaveIdempotencia } : undefined;
  const res = await requisitarHttp("POST", `/encontros/${encodeURIComponent(encontroId)}/feedback`, {
    corpo,
    cabecalhos,
  });
  if (!ehFeedbackRegistrado(res.dados)) {
    throw new ErroHttp({ status: res.status, codigo: "RESPOSTA_INVALIDA" });
  }
}
