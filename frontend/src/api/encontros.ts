// Cliente do encontro privado por convite e do assento (Etapa 4) sobre o transporte de http.ts.
// Esquemas estritos: fora do formato vira ErroHttp RESPOSTA_INVALIDA, sem o corpo junto. Criar e
// entrar devolvem só JSON; o cookie do assento vem de pedirAssento.

import * as v from "valibot";
import { ErroHttp, requisitarHttp } from "./http";
import { lerResposta } from "./lerResposta";

const EsquemaCenario = v.strictObject({ id: v.string(), nome: v.string() });

const EsquemaCenarios = v.strictObject({ cenarios: v.array(EsquemaCenario) });

const EsquemaConviteCriado = v.strictObject({ encontroId: v.string(), convite: v.string(), cenario: v.string() });

const EsquemaEntradaPorConvite = v.strictObject({ encontroId: v.string(), cenario: v.string() });

export type CenarioDoConvite = v.InferOutput<typeof EsquemaCenario>;
export type ConviteCriado = v.InferOutput<typeof EsquemaConviteCriado>;
export type EntradaPorConvite = v.InferOutput<typeof EsquemaEntradaPorConvite>;

export async function obterCenariosDoConvite(): Promise<CenarioDoConvite[]> {
  const resposta = await requisitarHttp("GET", "/encontros/privados/cenarios");
  return lerResposta(EsquemaCenarios, resposta.status, resposta.dados).cenarios;
}

/** `cenario` nulo deixa o servidor sortear. A mesma `chave` repete a criação sem abrir outro convite. */
export async function criarConvite(cenario: string | null, chave: string): Promise<ConviteCriado> {
  const resposta = await requisitarHttp("POST", "/encontros/privados", {
    corpo: { cenario },
    cabecalhos: { "Idempotency-Key": chave },
  });
  return lerResposta(EsquemaConviteCriado, resposta.status, resposta.dados);
}

/** A mesma `chave` repete a entrada sem gastar o convite de novo. */
export async function entrarPorConvite(convite: string, chave: string): Promise<EntradaPorConvite> {
  const resposta = await requisitarHttp("POST", "/encontros/privados/entrar", {
    corpo: { convite },
    cabecalhos: { "Idempotency-Key": chave },
  });
  return lerResposta(EsquemaEntradaPorConvite, resposta.status, resposta.dados);
}

/**
 * Quanto o pedido do assento espera: numa conexão meio aberta (troca de antena) ele ficaria preso
 * por minutos, e o par se desfaz aos 60 s. O cancelamento é uma falha como outra: quem pediu tenta de
 * novo.
 */
const PRAZO_DO_ASSENTO_MS = 10_000;

/** Pede o cookie duora_assento; a Visao do corpo é ignorada (a sala lê a sua). */
export async function pedirAssento(encontroId: string): Promise<void> {
  await requisitarHttp("POST", `/encontros/${encodeURIComponent(encontroId)}/assento`, {
    sinal: AbortSignal.timeout(PRAZO_DO_ASSENTO_MS),
  });
}

/** Confere a sessão e o par atual antes de abrir o documento, sem emitir cookie de assento. */
export async function conferirEncontro(encontroId: string): Promise<void> {
  const resposta = await requisitarHttp("GET", "/encontro", {
    sinal: AbortSignal.timeout(PRAZO_DO_ASSENTO_MS),
  });
  const dados = resposta.dados as { encontroId?: unknown } | null;
  if (resposta.status !== 200 || dados?.encontroId !== encontroId) {
    throw new ErroHttp({ status: 404, codigo: "FORA_DE_ENCONTRO" });
  }
}
