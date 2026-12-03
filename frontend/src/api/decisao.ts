// Cliente da decisão privada pós-encontro e do evento conexao.criada.
// Esquemas estritos com valibot: campos inesperados viram ErroHttp RESPOSTA_INVALIDA.

import * as v from "valibot";
import { requisitarHttp } from "./http";
import { lerResposta } from "./lerResposta";

export type RespostaDecisao = "SIM" | "NAO" | "OUTRO_ENCONTRO";

const EsquemaEstadoDecisao = v.strictObject({
  minhaResposta: v.nullable(v.picklist(["SIM", "NAO", "OUTRO_ENCONTRO"])),
  prazo: v.string(),
});

const EsquemaDecisaoRegistrada = v.strictObject({
  registrada: v.literal(true),
});

const EsquemaConexaoCriada = v.strictObject({
  conexaoId: v.string(),
  apelido: v.string(),
  fotoBorradaUrl: v.nullable(v.string()),
});

export type EstadoDecisao = v.InferOutput<typeof EsquemaEstadoDecisao>;
export type ConexaoCriada = v.InferOutput<typeof EsquemaConexaoCriada>;

export async function obterDecisao(encontroId: string): Promise<EstadoDecisao> {
  const resposta = await requisitarHttp("GET", `/encontros/${encodeURIComponent(encontroId)}/decisao`);
  return lerResposta(EsquemaEstadoDecisao, resposta.status, resposta.dados);
}

export async function enviarDecisao(encontroId: string, resposta: RespostaDecisao, chave: string): Promise<void> {
  const res = await requisitarHttp("POST", `/encontros/${encodeURIComponent(encontroId)}/decisao`, {
    corpo: { resposta },
    cabecalhos: { "Idempotency-Key": chave },
  });
  lerResposta(EsquemaDecisaoRegistrada, res.status, res.dados);
}

export function analisarConexaoCriada(dados: unknown): ConexaoCriada | null {
  const res = v.safeParse(EsquemaConexaoCriada, dados);
  return res.success ? res.output : null;
}
