// Frases de relação da revelação: duas peças colocadas perto uma da outra ganham uma frase do cenário.

import type { Geometria3D, Posicao3D } from "../dominio/dados";
import type { PecaNoLugar, Relacao } from "./tipos";

const MAXIMO_DE_FRASES = 2;

/**
 * Frases dos pares (sem ordem) cujos lugares distam no máximo `raioPerto` metros no plano XZ do
 * cena3d.json, na ordem das relações, até duas. Peça fora da cena ou lugar sem ponto não forma par.
 */
export function frasesDeRelacao(
  relacoes: readonly Relacao[],
  raioPerto: number,
  g: Geometria3D,
  colocadas: readonly PecaNoLugar[],
): string[] {
  const lugarDa = new Map(colocadas.map((c) => [c.peca, c.lugar]));
  const frases: string[] = [];
  for (const { pecas, perto } of relacoes) {
    const a = ponto(g, lugarDa.get(pecas[0]));
    const b = ponto(g, lugarDa.get(pecas[1]));
    if (a && b && Math.hypot(a[0] - b[0], a[2] - b[2]) <= raioPerto) {
      frases.push(perto);
      if (frases.length === MAXIMO_DE_FRASES) {
        break;
      }
    }
  }
  return frases;
}

function ponto(g: Geometria3D, lugar: string | undefined): Posicao3D | undefined {
  return lugar !== undefined && Object.hasOwn(g.lugares, lugar) ? g.lugares[lugar]?.pos : undefined;
}
