import { idiomaDaPagina } from "../idioma/idioma";
import { ErroCenario, type CenarioFront } from "./tipos";

/** O padrão inicial até a visão da sala informar outro cenário. */
export const CENARIO_PADRAO = "terraco";

/** Mesmo padrão dos ids de cenário no servidor: o id vira caminho de URL. */
const ID_VALIDO = /^[a-z0-9-]+$/;

/**
 * Busca em paralelo o cenario.json e o cena3d.json do cenário `id`, e os textos em inglês quando for o caso.
 * O leitor vem junto com eles: traz o valibot, que assim fica fora do JS inicial sem atrasar a tela.
 */
export async function carregarCenario(id: string, buscar: typeof fetch = fetch): Promise<CenarioFront> {
  if (!ID_VALIDO.test(id)) {
    throw new ErroCenario(`id de cenário inválido: ${JSON.stringify(id)}`);
  }
  const base = `/assets/cenarios/${id}`;
  const [cenario, geometria, { lerCenario }, traduzir] = await Promise.all([
    buscarJson(`${base}/cenario.json`, id, buscar),
    buscarJson(`${base}/cena/cena3d.json`, id, buscar),
    import("./ler"),
    idiomaDaPagina === "en" ? tradutor(`${base}/textos.en.json`, id, buscar) : undefined,
  ]);
  return lerCenario(traduzir ? traduzir(cenario) : cenario, geometria, id);
}

/** O módulo que aplica os textos só baixa em inglês: fica fora do JS inicial, que tem teto. */
async function tradutor(url: string, id: string, buscar: typeof fetch): Promise<(cenario: unknown) => unknown> {
  const [textos, { aplicarTextos }] = await Promise.all([buscarJson(url, id, buscar), import("./textosDoCenario")]);
  return (cenario) => aplicarTextos(cenario, textos);
}

async function buscarJson(url: string, id: string, buscar: typeof fetch): Promise<unknown> {
  const resposta = await buscar(url);
  if (!resposta.ok) {
    throw new ErroCenario(`cenário ${id} indisponível (${String(resposta.status)})`);
  }
  try {
    return (await resposta.json()) as unknown;
  } catch (erro) {
    throw new ErroCenario(`cenário ${id}: ${url} não é um JSON válido`, { cause: erro });
  }
}
