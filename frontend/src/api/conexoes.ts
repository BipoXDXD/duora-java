// Contratos privados de conexão. Eventos contêm referências; só o GET autorizado resolve conteúdo.
import * as v from "valibot";
import { requisitarHttp } from "./http";
import { lerResposta } from "./lerResposta";
import { INTENCOES } from "./perfil";

const Seq = v.pipe(v.number(), v.integer(), v.minValue(1));
const UrlDaFoto = v.nullable(v.pipe(v.string(), v.regex(/^\/api\/fotos\/[^/]+\/nitida$/)));
const Segmento = v.strictObject({
  tipo: v.picklist(["TEXTO", "LINK"]),
  texto: v.string(),
  url: v.nullable(v.pipe(v.string(), v.regex(/^https?:\/\//i))),
  dominio: v.nullable(v.string()),
});
const Mensagem = v.strictObject({
  id: v.string(),
  seq: Seq,
  minha: v.boolean(),
  tipo: v.picklist(["TEXTO", "CONVITE"]),
  segmentos: v.array(Segmento),
  encontroId: v.nullable(v.string()),
  criadaEm: v.string(),
});
const Historico = v.strictObject({ mensagens: v.array(Mensagem) });
const Resumo = v.strictObject({
  id: v.string(),
  apelido: v.string(),
  fotoUrl: UrlDaFoto,
  naoLidas: v.pipe(v.number(), v.integer(), v.minValue(0)),
  ultimaMensagemEm: v.nullable(v.string()),
  ultimaMensagem: v.nullable(v.string()),
  oculta: v.boolean(),
  avisos: v.boolean(),
  lembrete: v.nullable(v.string()),
});
const Perfil = v.strictObject({
  apelido: v.string(),
  idade: v.pipe(v.number(), v.integer(), v.minValue(18)),
  intencao: v.array(v.picklist(INTENCOES)),
  bio: v.string(),
  fotoUrl: UrlDaFoto,
  pronomes: v.nullable(v.string()),
  orientacao: v.nullable(v.string()),
  verificado: v.boolean(),
});
const Referencia = v.strictObject({ conexaoId: v.string(), mensagemId: v.string(), seq: Seq });
const Desfeita = v.strictObject({ conexaoId: v.string() });
const Leitura = v.strictObject({ conexaoId: v.string(), ate: Seq });

export type MensagemDaConexao = v.InferOutput<typeof Mensagem>;
export type ConexaoResumo = v.InferOutput<typeof Resumo>;
export type PerfilDaConexao = v.InferOutput<typeof Perfil>;
export type CursorDaConversa =
  { antes: number; depois?: never } | { depois: number; antes?: never } | { antes?: never; depois?: never };

function caminhoDaConexao(id: string): string {
  return `/conexoes/${encodeURIComponent(id)}`;
}

export async function listarConexoes(sinal?: AbortSignal): Promise<ConexaoResumo[]> {
  const resposta = await requisitarHttp("GET", "/conexoes", { sinal });
  return lerResposta(v.array(Resumo), resposta.status, resposta.dados);
}

export async function obterPerfilDaConexao(id: string, sinal?: AbortSignal): Promise<PerfilDaConexao> {
  const resposta = await requisitarHttp("GET", `${caminhoDaConexao(id)}/perfil`, { sinal });
  return lerResposta(Perfil, resposta.status, resposta.dados);
}

export async function listarMensagensDaConexao(
  id: string,
  cursor: CursorDaConversa = {},
  sinal?: AbortSignal,
): Promise<MensagemDaConexao[]> {
  const parametros =
    cursor.antes !== undefined
      ? `?antes=${String(cursor.antes)}`
      : cursor.depois !== undefined
        ? `?depois=${String(cursor.depois)}`
        : "";
  const resposta = await requisitarHttp("GET", `${caminhoDaConexao(id)}/mensagens${parametros}`, { sinal });
  return lerResposta(Historico, resposta.status, resposta.dados).mensagens;
}

export async function enviarMensagemDaConexao(
  id: string,
  texto: string,
  chave: string,
  sinal?: AbortSignal,
): Promise<MensagemDaConexao> {
  const resposta = await requisitarHttp("POST", `${caminhoDaConexao(id)}/mensagens`, {
    corpo: { texto },
    cabecalhos: { "Idempotency-Key": chave },
    sinal,
  });
  return lerResposta(Mensagem, resposta.status, resposta.dados);
}

export async function marcarMensagensDaConexao(id: string, ate: number, sinal?: AbortSignal): Promise<void> {
  await requisitarHttp("POST", `${caminhoDaConexao(id)}/lidas`, { corpo: { ate }, sinal });
}

export async function desfazerConexao(id: string, sinal?: AbortSignal): Promise<void> {
  await requisitarHttp("DELETE", caminhoDaConexao(id), { sinal });
}

export function analisarReferenciaDaConexao(dados: unknown): v.InferOutput<typeof Referencia> | null {
  const resultado = v.safeParse(Referencia, dados);
  return resultado.success ? resultado.output : null;
}
export function analisarConexaoDesfeita(dados: unknown): v.InferOutput<typeof Desfeita> | null {
  const resultado = v.safeParse(Desfeita, dados);
  return resultado.success ? resultado.output : null;
}
export function analisarLeituraDaConexao(dados: unknown): v.InferOutput<typeof Leitura> | null {
  const resultado = v.safeParse(Leitura, dados);
  return resultado.success ? resultado.output : null;
}
