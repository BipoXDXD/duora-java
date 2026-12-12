// Único ponto do front que conhece o formato do cenario.json e do cena3d.json (e o único que importa o
// valibot, guardado pelo ESLint). Valida os dois, confere um contra o outro e entrega o CenarioFront.

import * as v from "valibot";
import type { Geometria3D } from "../dominio/dados";
import { legenda } from "./legenda";
import { frasesDeRelacao } from "./relacoes";
import { ErroCenario, type CenarioFront } from "./tipos";

/** Nome-base de um arquivo ou identificador seguro: sem barra, ponto nem extensão. */
const NOME_BASE = /^[a-z0-9-]+$/;

const Posicao3DEsquema = v.tuple([v.number(), v.number(), v.number()]);
const PontoFallbackEsquema = v.strictObject({
  x: v.pipe(v.number(), v.minValue(0), v.maxValue(1)),
  y: v.pipe(v.number(), v.minValue(0), v.maxValue(1)),
});

const Camera3DEsquema = v.strictObject({
  pos: Posicao3DEsquema,
  alvo: Posicao3DEsquema,
  fov: v.pipe(v.number(), v.gtValue(0), v.ltValue(120)),
});

const EsquemaGeometria3D = v.strictObject({
  versao: v.literal(1),
  tema: v.pipe(v.string(), v.regex(NOME_BASE)),
  camera: v.strictObject({
    desktop: Camera3DEsquema,
    mobile: Camera3DEsquema,
    parallaxMax: v.tuple([v.number(), v.number()]),
  }),
  lugares: v.record(
    v.string(),
    v.strictObject({
      pos: Posicao3DEsquema,
      fallback: PontoFallbackEsquema,
    }),
  ),
  props: v.record(
    v.string(),
    v.strictObject({
      modelo: v.pipe(v.string(), v.regex(NOME_BASE)),
      escala: v.pipe(v.number(), v.gtValue(0)),
      rotacaoY: v.number(),
      alturaAncora: v.number(),
      rotacaoPorLugar: v.optional(v.record(v.string(), v.number())),
    }),
  ),
  posters: v.strictObject({
    crepusculo: v.pipe(v.string(), v.regex(/^posters\/[a-z0-9-]+\.webp$/)),
    noite: v.pipe(v.string(), v.regex(/^posters\/[a-z0-9-]+\.webp$/)),
  }),
});

const Volume = v.pipe(v.number(), v.minValue(0), v.maxValue(1));

const Som = v.strictObject({ volume: Volume });
const SomEvento = v.strictObject({ som: v.pipe(v.string(), v.regex(NOME_BASE)), volume: Volume });

const Efeito = v.variant("tipo", [
  v.strictObject({ tipo: v.literal("brilho-piso"), largura: v.number() }),
  v.strictObject({ tipo: v.literal("halo"), alturaProjetada: v.number(), largura: v.number() }),
  v.strictObject({ tipo: v.literal("meteoros") }),
  v.strictObject({ tipo: v.literal("ondas") }),
  v.strictObject({
    tipo: v.literal("brilho"),
    cor: v.pipe(v.string(), v.regex(/^#[0-9a-f]{6}$/i)),
    largura: v.number(),
  }),
  v.strictObject({ tipo: v.literal("vapor") }),
  v.strictObject({ tipo: v.literal("tremular") }),
  v.strictObject({ tipo: v.literal("brasas") }),
  // Nome-base, sem barra nem extensão: a URL sai do audio(nome), nunca de um caminho no JSON.
  v.strictObject({ tipo: v.literal("notas"), som: v.pipe(v.string(), v.regex(NOME_BASE)), volume: Volume }),
]);

const EsquemaCenario = v.strictObject({
  id: v.string(),
  nome: v.string(),
  fundo: v.string(),
  textos: v.strictObject({
    noLocal: v.string(),
    retirar: v.string(),
    tituloCena: v.string(),
    acaoAbertura: v.string(),
    pronto: v.string(),
  }),
  zonas: v.record(v.string(), v.strictObject({ descricao: v.string(), instrucao: v.string(), checklist: v.string() })),
  lugares: v.record(v.string(), v.strictObject({ nome: v.string() })),
  pecas: v.record(
    v.string(),
    v.strictObject({
      nome: v.string(),
      artigo: v.string(),
      assento: v.picklist(["A", "B"]),
      zona: v.string(),
      obrigatoria: v.boolean(),
    }),
  ),
  revelacao: v.optional(v.record(v.string(), v.array(Efeito)), {}),
  sons: v.strictObject({
    ambiente: Som,
    meteoro: v.optional(Som),
    evento: v.optional(SomEvento),
    revelacao: Som,
  }),
  legenda: v.strictObject({ titulo: v.string(), texto: v.string() }),
  raioPerto: v.optional(v.pipe(v.number(), v.minValue(0))),
  relacoes: v.optional(v.array(v.strictObject({ pecas: v.tuple([v.string(), v.string()]), perto: v.string() })), []),
  abertura: v.optional(
    v.strictObject({
      tipo: v.picklist(["acender-junto"]),
      modelo: v.pipe(v.string(), v.regex(NOME_BASE)),
      escala: v.pipe(v.number(), v.gtValue(0)),
      lugares: v.strictObject({ A: v.string(), B: v.string() }),
    }),
  ),
});

type CenarioLido = v.InferOutput<typeof EsquemaCenario>;

/**
 * Lê e confere o cenário `id` a partir do cenario.json e do cena3d.json já decodificados.
 * Qualquer problema vira ErroCenario com o caminho pontuado do primeiro deles.
 */
export function lerCenario(cenario: unknown, geometria: unknown, id: string): CenarioFront {
  const c = validar(EsquemaCenario, cenario, "cenario.json");
  const g: Geometria3D = validar(EsquemaGeometria3D, geometria, "cena3d.json");
  conferir(c, g, id);

  const eventoConfig = c.sons.evento ?? { som: "meteoro", volume: c.sons.meteoro?.volume ?? 0.5 };

  const front: CenarioFront = Object.freeze({
    id: c.id,
    nome: c.nome,
    geometria: g,
    fundo: c.fundo,
    textos: c.textos,
    peca(peca: string) {
      const dados = entrada(c.pecas, peca);
      if (dados === undefined) {
        throw new Error(`Peça desconhecida: ${peca}`);
      }
      return dados;
    },
    lugar(lugar: string) {
      const dados = entrada(c.lugares, lugar);
      if (dados === undefined) {
        throw new Error(`Lugar desconhecido: ${lugar}`);
      }
      return dados;
    },
    zona(zona: string) {
      const dados = entrada(c.zonas, zona);
      if (dados === undefined) {
        throw new Error(`Zona desconhecida: ${zona}`);
      }
      return dados;
    },
    urlModelo(nome: string) {
      if (!NOME_BASE.test(nome)) {
        throw new Error(`Modelo "${nome}" não é um nome-base`);
      }
      return `/assets/cenarios/${c.id}/modelos/${nome}.glb`;
    },
    urlMiniatura(peca: string) {
      if (!NOME_BASE.test(peca)) {
        throw new Error(`Peça "${peca}" não é um nome-base`);
      }
      return `/assets/cenarios/${c.id}/miniaturas/${peca}.webp`;
    },
    urlPoster(momento) {
      return `/assets/cenarios/${c.id}/${g.posters[momento]}`;
    },
    som(nome) {
      if (nome === "meteoro") {
        return {
          url: `/assets/cenarios/${c.id}/audio/${eventoConfig.som}.mp3`,
          volume: c.sons.meteoro?.volume ?? eventoConfig.volume,
        };
      }
      return { url: `/assets/cenarios/${c.id}/audio/${nome}.mp3`, volume: c.sons[nome].volume };
    },
    eventoSonoro() {
      return {
        som: eventoConfig.som,
        url: `/assets/cenarios/${c.id}/audio/${eventoConfig.som}.mp3`,
        volume: eventoConfig.volume,
      };
    },
    audio(nome: string) {
      // Contrato quebrado como um id desconhecido: o nome nunca vira caminho fora da pasta de áudio.
      if (!NOME_BASE.test(nome)) {
        throw new Error(`Som "${nome}" não é um nome-base`);
      }
      return `/assets/cenarios/${c.id}/audio/${nome}.mp3`;
    },
    frasesDeRelacao(colocadas) {
      return frasesDeRelacao(c.relacoes, c.raioPerto ?? 0, g, colocadas);
    },
    revelacao(peca: string) {
      return entrada(c.revelacao, peca) ?? [];
    },
    abertura() {
      return c.abertura ?? null;
    },
    legenda(resultado, nomes) {
      return legenda(c.legenda, resultado, nomes, front);
    },
  } satisfies CenarioFront);
  return front;
}

function validar<E extends v.GenericSchema>(esquema: E, valor: unknown, arquivo: string): v.InferOutput<E> {
  const resultado = v.safeParse(esquema, valor);
  if (!resultado.success) {
    const [problema] = resultado.issues;
    throw new ErroCenario(`${arquivo} inválido em ${v.getDotPath(problema) ?? "(raiz)"}: ${problema.message}`);
  }
  return resultado.output;
}

/** Coerência entre as partes do cenario.json e dele com o cena3d.json. */
function conferir(c: CenarioLido, g: Geometria3D, id: string): void {
  if (c.id !== id) {
    throw new ErroCenario(`cenario.json inválido em id: esperado "${id}", veio "${c.id}"`);
  }
  if (c.sons.evento === undefined && c.sons.meteoro === undefined) {
    throw new ErroCenario("cenario.json inválido em sons: precisa de sons.evento ou sons.meteoro");
  }
  for (const [peca, dados] of Object.entries(c.pecas)) {
    if (!Object.hasOwn(c.zonas, dados.zona)) {
      throw new ErroCenario(`cenario.json inválido em pecas.${peca}.zona: a zona "${dados.zona}" não está em zonas`);
    }
    if (!Object.hasOwn(g.props, peca)) {
      throw new ErroCenario(
        `cenario.json inválido em pecas.${peca}: a peça "${peca}" não tem prop no cena3d.json (props.${peca})`,
      );
    }
  }
  for (const peca of Object.keys(c.revelacao)) {
    if (!Object.hasOwn(c.pecas, peca)) {
      throw new ErroCenario(`cenario.json inválido em revelacao.${peca}: não é uma peça`);
    }
  }
  conferirRelacoes(c);
  conferirAbertura(c, g);
  for (const lugar of Object.keys(c.lugares)) {
    if (!Object.hasOwn(g.lugares, lugar)) {
      throw new ErroCenario(`cenario.json inválido em lugares.${lugar}: sem ponto no cena3d.json (lugares.${lugar})`);
    }
  }
}

/** Cada relação liga duas peças diferentes do cenário, e relações exigem o raioPerto. */
function conferirRelacoes(c: CenarioLido): void {
  if (c.relacoes.length > 0 && c.raioPerto === undefined) {
    throw new ErroCenario("cenario.json inválido em raioPerto: obrigatório quando há relacoes");
  }
  c.relacoes.forEach(({ pecas }, i) => {
    for (const [j, peca] of pecas.entries()) {
      if (!Object.hasOwn(c.pecas, peca)) {
        throw new ErroCenario(
          `cenario.json inválido em relacoes.${String(i)}.pecas.${String(j)}: "${peca}" não é uma peça`,
        );
      }
    }
    if (pecas[0] === pecas[1]) {
      throw new ErroCenario(`cenario.json inválido em relacoes.${String(i)}.pecas: as duas peças são iguais`);
    }
  });
}

/** A peça de abertura de cada lado fica num lugar do cenário e tem prop no cena3d.json. */
function conferirAbertura(c: CenarioLido, g: Geometria3D): void {
  if (c.abertura === undefined) {
    return;
  }
  if (!Object.hasOwn(g.props, c.abertura.modelo)) {
    throw new ErroCenario(
      `cenario.json inválido em abertura.modelo: o modelo "${c.abertura.modelo}" não tem entrada em props no cena3d.json`,
    );
  }
  for (const [assento, lugar] of Object.entries(c.abertura.lugares)) {
    if (!Object.hasOwn(c.lugares, lugar)) {
      throw new ErroCenario(`cenario.json inválido em abertura.lugares.${assento}: "${lugar}" não é um lugar`);
    }
  }
}

/** Só chaves próprias: "toString" ou "__proto__" não são peças. */
function entrada<T>(registro: Readonly<Record<string, T>>, chave: string): T | undefined {
  return Object.hasOwn(registro, chave) ? registro[chave] : undefined;
}
