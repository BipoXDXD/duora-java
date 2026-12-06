// Cliente público de pedido de revisão (recurso) de conta banida, sem sessão.

import { ErroHttp, requisitarHttp } from "./http";

export interface RespostaRecurso {
  mensagem: string;
}

function ehRespostaRecurso(dados: unknown): dados is RespostaRecurso {
  if (typeof dados !== "object" || dados === null) {
    return false;
  }
  const mensagem = (dados as Partial<Record<keyof RespostaRecurso, unknown>>).mensagem;
  return typeof mensagem === "string" && mensagem !== "";
}

/** Envia um pedido de revisão público usando o token de uso único recebido por e-mail. */
export async function enviarRecurso(token: string, texto: string): Promise<RespostaRecurso> {
  const resposta = await requisitarHttp("POST", "/recursos", {
    corpo: { token, texto },
  });
  if (!ehRespostaRecurso(resposta.dados)) {
    throw new ErroHttp({ status: resposta.status, codigo: "RESPOSTA_INVALIDA" });
  }
  return { mensagem: resposta.dados.mensagem };
}
