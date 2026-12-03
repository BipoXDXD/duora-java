// Cliente do chat de texto do encontro em andamento (Etapa 5).
// Esquemas estritos com valibot: campos inesperados ou URL fora de http(s) viram RESPOSTA_INVALIDA.

import * as v from "valibot";
import { requisitarHttp } from "./http";
import { lerResposta } from "./lerResposta";

const EsquemaSegmento = v.strictObject({
  tipo: v.picklist(["TEXTO", "LINK"]),
  texto: v.string(),
  url: v.nullable(
    v.pipe(
      v.string(),
      v.check((valor) => /^https?:\/\//i.test(valor)),
    ),
  ),
  dominio: v.nullable(v.string()),
});

const UrlImagem = v.pipe(
  v.string(),
  v.check((valor) => valor.startsWith("/api/encontro/imagens/")),
);

const EsquemaImagem = v.strictObject({
  id: v.string(),
  urlBorrada: UrlImagem,
  urlNitida: UrlImagem,
  largura: v.number(),
  altura: v.number(),
});

const EsquemaMensagem = v.strictObject({
  id: v.string(),
  seq: v.number(),
  minha: v.boolean(),
  tipo: v.picklist(["TEXTO", "IMAGEM"]),
  segmentos: v.array(EsquemaSegmento),
  imagem: v.nullable(EsquemaImagem),
  criadaEm: v.string(),
});

const EsquemaMensagens = v.strictObject({
  mensagens: v.array(EsquemaMensagem),
});

const EsquemaConsentimento = v.object({
  imagens: v.strictObject({
    voce: v.boolean(),
    parceiro: v.boolean(),
    habilitadas: v.boolean(),
  }),
});

export type SegmentoMensagem = v.InferOutput<typeof EsquemaSegmento>;
export type ImagemMensagem = v.InferOutput<typeof EsquemaImagem>;
export type MensagemDoEncontro = v.InferOutput<typeof EsquemaMensagem>;
export type ConsentimentoImagens = v.InferOutput<typeof EsquemaConsentimento>["imagens"];

export async function listarMensagens(depois = 0, sinal?: AbortSignal): Promise<MensagemDoEncontro[]> {
  const resposta = await requisitarHttp("GET", `/encontro/mensagens?depois=${String(depois)}`, { sinal });
  return lerResposta(EsquemaMensagens, resposta.status, resposta.dados).mensagens;
}

export async function enviarMensagem(texto: string, chave: string): Promise<MensagemDoEncontro> {
  const resposta = await requisitarHttp("POST", "/encontro/mensagens", {
    corpo: { texto },
    cabecalhos: { "Idempotency-Key": chave },
  });
  return lerResposta(EsquemaMensagem, resposta.status, resposta.dados);
}

export async function consentirImagens(aceito: boolean): Promise<ConsentimentoImagens> {
  const resposta = await requisitarHttp("POST", "/encontro/imagens/consentimento", {
    corpo: { aceito },
  });
  return lerResposta(EsquemaConsentimento, resposta.status, resposta.dados).imagens;
}

export async function enviarImagemDoEncontro(arquivo: Blob): Promise<MensagemDoEncontro> {
  const formulario = new FormData();
  formulario.append("imagem", arquivo, "imagem");
  const resposta = await requisitarHttp("POST", "/encontro/imagens", { formulario });
  return lerResposta(EsquemaMensagem, resposta.status, resposta.dados);
}

export function analisarMensagemEvento(dados: unknown): MensagemDoEncontro | null {
  const resultado = v.safeParse(EsquemaMensagem, dados);
  return resultado.success ? resultado.output : null;
}
