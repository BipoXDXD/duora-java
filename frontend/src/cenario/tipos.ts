// Cenário do front: apresentação (cenario.json) e geometria 3D (cena3d.json) já conferidas por ler.ts.
// Nenhum consumidor lê o JSON cru; tudo passa pelos métodos de CenarioFront.

import type { Geometria3D, Momento } from "../dominio/dados";
import type { Assento } from "../dominio/visao";

/** cenario.json ou cena3d.json ausente, inválido ou incoerente com o outro. */
export class ErroCenario extends Error {
  override readonly name = "ErroCenario";
}

export type NomeSom = "ambiente" | "meteoro" | "revelacao";

/**
 * Efeito noturno de uma peça na revelação; medidas em metros. A cor é hexadecimal (#rrggbb) e o
 * som, um nome-base de arquivo de áudio do cenário (ex.: "radio-notas").
 */
export type Efeito =
  | { readonly tipo: "brilho-piso"; readonly largura: number }
  | { readonly tipo: "halo"; readonly alturaProjetada: number; readonly largura: number }
  | { readonly tipo: "meteoros" }
  | { readonly tipo: "ondas" }
  | { readonly tipo: "brilho"; readonly cor: string; readonly largura: number }
  | { readonly tipo: "vapor" }
  | { readonly tipo: "tremular" }
  | { readonly tipo: "brasas" }
  | { readonly tipo: "notas"; readonly som: string; readonly volume: number };

export interface PecaDoCenario {
  readonly nome: string;
  readonly artigo: string;
  readonly assento: Assento;
  readonly zona: string;
  readonly obrigatoria: boolean;
}

export interface LugarDoCenario {
  readonly nome: string;
}

/** Textos de uma zona; o checklist traz {nome} no lugar do nome da peça (vazio: sem item). */
export interface ZonaDoCenario {
  readonly descricao: string;
  readonly instrucao: string;
  readonly checklist: string;
}

export interface TextosDoCenario {
  readonly noLocal: string;
  readonly retirar: string;
  readonly tituloCena: string;
  readonly acaoAbertura: string;
  readonly pronto: string;
}

export interface Legenda {
  readonly titulo: string;
  readonly texto: string;
}

/** Uma peça já colocada e o lugar onde está. */
export interface PecaNoLugar {
  readonly peca: string;
  readonly lugar: string;
}

/** Par de peças (sem ordem) e a frase de quando ficam perto uma da outra. */
export interface Relacao {
  readonly pecas: readonly [string, string];
  readonly perto: string;
}

/**
 * A abertura "acender junto": uma lanterna/tocha por lado, no lugar do assento, com o modelo do
 * cena3d.json em escala menor. Os dois tocam a própria quase juntos para acendê-las.
 */
export interface AberturaDoCenario {
  readonly tipo: "acender-junto";
  readonly modelo: string;
  readonly escala: number;
  readonly lugares: Readonly<Record<Assento, string>>;
}

export interface SomDoCenario {
  readonly url: string;
  readonly volume: number;
}

export interface EventoSonoroDoCenario extends SomDoCenario {
  readonly som: string;
}

export interface CenarioFront {
  readonly id: string;
  readonly nome: string;
  readonly geometria: Geometria3D;
  readonly fundo: string;
  readonly textos: TextosDoCenario;
  /** Um id desconhecido é contrato quebrado: lança Error. */
  peca(id: string): PecaDoCenario;
  /** Um id desconhecido é contrato quebrado: lança Error. */
  lugar(id: string): LugarDoCenario;
  zona(id: string): ZonaDoCenario;
  urlModelo(nome: string): string;
  urlMiniatura(peca: string): string;
  urlPoster(momento: Momento): string;
  som(nome: NomeSom): SomDoCenario;
  eventoSonoro(): EventoSonoroDoCenario;
  /** URL de um som de efeito pelo nome-base (ex.: "radio-notas"), na mesma pasta do som(); outro nome lança Error. */
  audio(nome: string): string;
  /** Até duas frases dos pares de peças colocadas perto, na ordem do cenario.json. */
  frasesDeRelacao(colocadas: readonly PecaNoLugar[]): readonly string[];
  revelacao(peca: string): readonly Efeito[];
  /** A abertura da montagem; null quando o cenário não declara uma. */
  abertura(): AberturaDoCenario | null;
  legenda(resultado: Readonly<Record<string, string>>, nomes: Readonly<Record<Assento, string>>): Legenda;
}
