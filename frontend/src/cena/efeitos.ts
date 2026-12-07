// Os elementos de cada efeito noturno da revelação no overlay/fallback, sem tocar no DOM da cena:
// o overlay põe a camada "piso" antes do botão da peça e a "frente" depois. Decorativos: aria-hidden.

import type { Efeito } from "../cenario/tipos";
import type { Ponto } from "../dominio/dados";

export type CamadaDoEfeito = "piso" | "frente";

export interface ElementoDeEfeito {
  readonly camada: CamadaDoEfeito;
  readonly el: HTMLElement;
}

/** Largura de referência do palco 3D em metros para converter larguras de efeito em %. */
const LARGURA_PALCO_METROS = 8.95;

/** Deslocamentos normalizados dos efeitos elevados acima da âncora no fallback. */
const ALTURA_VAPOR = 0.09;
const ALTURA_TREMULAR = 0.04;
const LARGURA_VAPOR = 0.45;
const LARGURA_TREMULAR = 1.5;

const pct = (fracao: number) => `${(fracao * 100).toFixed(3)}%`;

function criarDiv(tipo: Efeito["tipo"], peca: string, centro: Ponto, larguraMetros: number): HTMLDivElement {
  const div = document.createElement("div");
  div.className = tipo;
  div.dataset.efeito = tipo;
  div.dataset.peca = peca;
  div.setAttribute("aria-hidden", "true");
  div.style.left = pct(centro.x);
  div.style.top = pct(centro.y);
  div.style.width = pct(larguraMetros / LARGURA_PALCO_METROS);
  return div;
}

/** Fábrica pura: os elementos do efeito no overlay, centrados no ponto normalizado da peça. */
export function criarElementosDoEfeito(efeito: Efeito, peca: string, ponto: Ponto): readonly ElementoDeEfeito[] {
  const acima = (deltaY: number): Ponto => ({ x: ponto.x, y: Math.max(0.02, ponto.y - deltaY) });
  switch (efeito.tipo) {
    case "brilho-piso": {
      return [{ camada: "piso", el: criarDiv(efeito.tipo, peca, ponto, efeito.largura) }];
    }
    case "halo": {
      return [
        { camada: "frente", el: criarDiv(efeito.tipo, peca, acima(efeito.alturaProjetada * 0.11), efeito.largura) },
      ];
    }
    case "brilho": {
      const el = criarDiv(efeito.tipo, peca, ponto, efeito.largura);
      el.style.setProperty("--cor-efeito", efeito.cor);
      return [{ camada: "piso", el }];
    }
    case "vapor": {
      return [{ camada: "frente", el: criarDiv(efeito.tipo, peca, acima(ALTURA_VAPOR), LARGURA_VAPOR) }];
    }
    case "tremular": {
      return [{ camada: "frente", el: criarDiv(efeito.tipo, peca, acima(ALTURA_TREMULAR), LARGURA_TREMULAR) }];
    }
    case "brasas": {
      return [{ camada: "frente", el: criarDiv(efeito.tipo, peca, acima(ALTURA_TREMULAR), LARGURA_TREMULAR) }];
    }
    case "meteoros":
    case "ondas":
    case "notas": {
      return [];
    }
  }
}
