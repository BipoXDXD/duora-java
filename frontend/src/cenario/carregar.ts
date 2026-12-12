import { idiomaDaPagina } from "../idioma/idioma";
import { lerCenario } from "./ler";
import { aplicarTextos } from "./textosDoCenario";
import { ErroCenario, type CenarioFront } from "./tipos";

/** O padrão inicial até a visão da sala informar outro cenário. */
export const CENARIO_PADRAO = "terraco";

/** Mesmo padrão dos ids de cenário no servidor: o id vira caminho de URL. */
const ID_VALIDO = /^[a-z0-9-]+$/;

/** Busca em paralelo o cenario.json e o cena3d.json do cenário `id`, e os textos em inglês quando for o caso. */
export async function carregarCenario(id: string, buscar: typeof fetch = fetch): Promise<CenarioFront> {
  if (!ID_VALIDO.test(id)) {
    throw new ErroCenario(`id de cenário inválido: ${JSON.stringify(id)}`);
  }
  const base = `/assets/cenarios/${id}`;
  const emIngles = idiomaDaPagina === "en";
  const [cenario, geometria, textos] = await Promise.all([
    buscarJson(`${base}/cenario.json`, id, buscar),
    buscarJson(`${base}/cena/cena3d.json`, id, buscar),
    emIngles ? buscarJson(`${base}/textos.en.json`, id, buscar) : undefined,
  ]);
  return lerCenario(emIngles ? aplicarTextos(cenario, textos) : cenario, geometria, id);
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
