import { describe, expect, it } from "vitest";
import type { Efeito } from "../cenario/tipos";
import { criarElementosDoEfeito, type ElementoDeEfeito } from "./efeitos";

const PONTO = { x: 0.4, y: 0.55 };

const resumo = (elementos: readonly ElementoDeEfeito[]) =>
  elementos.map(({ camada, el }) => ({
    camada,
    classe: el.className,
    efeito: el.dataset.efeito,
    peca: el.dataset.peca,
  }));

describe("criarElementosDoEfeito", () => {
  it("brilhoPisoVaiParaOPisoComDataEfeito", () => {
    const elementos = criarElementosDoEfeito({ tipo: "brilho-piso", largura: 1.2 }, "lanterna", PONTO);

    expect(resumo(elementos)).toEqual([
      { camada: "piso", classe: "brilho-piso", efeito: "brilho-piso", peca: "lanterna" },
    ]);
  });

  it("haloVaiParaAFrente", () => {
    const elementos = criarElementosDoEfeito({ tipo: "halo", alturaProjetada: 1, largura: 0.75 }, "lanterna", PONTO);

    expect(resumo(elementos)).toEqual([{ camada: "frente", classe: "halo", efeito: "halo", peca: "lanterna" }]);
  });

  it.each<[Efeito, "piso" | "frente"]>([
    [{ tipo: "brilho-piso", largura: 2.4 }, "piso"],
    [{ tipo: "halo", alturaProjetada: 0.35, largura: 0.75 }, "frente"],
    [{ tipo: "brilho", cor: "#f2bd70", largura: 1.6 }, "piso"],
    [{ tipo: "vapor" }, "frente"],
    [{ tipo: "tremular" }, "frente"],
    [{ tipo: "brasas" }, "frente"],
  ])("cadaTipoCriaSeuElemento: %o vai para a camada %s", (efeito, camada) => {
    const elementos = criarElementosDoEfeito(efeito, "peca", PONTO);

    expect(resumo(elementos)).toEqual([{ camada, classe: efeito.tipo, efeito: efeito.tipo, peca: "peca" }]);
    expect(elementos.map(({ el }) => el.getAttribute("aria-hidden"))).toEqual(["true"]);
  });

  it.each<Efeito>([{ tipo: "meteoros" }, { tipo: "ondas" }, { tipo: "notas", som: "radio-notas", volume: 0.4 }])(
    "meteorosOndasENotasNaoCriamElemento: %o",
    (efeito) => {
      expect(criarElementosDoEfeito(efeito, "peca", PONTO)).toEqual([]);
    },
  );

  it.each<Efeito>([{ tipo: "halo", alturaProjetada: 0.35, largura: 0.75 }, { tipo: "vapor" }, { tipo: "tremular" }])(
    "efeitoErguidoFicaAcimaDoPontoNaMesmaVertical: %o",
    (efeito) => {
      const [noPiso] = criarElementosDoEfeito({ tipo: "brilho-piso", largura: 1 }, "peca", PONTO);
      const [erguido] = criarElementosDoEfeito(efeito, "peca", PONTO);

      expect(erguido?.el.style.left).toBe(noPiso?.el.style.left);
      expect(Number.parseFloat(erguido?.el.style.top ?? "")).toBeLessThan(
        Number.parseFloat(noPiso?.el.style.top ?? ""),
      );
    },
  );

  it("brilhoUsaACorPorCssom", () => {
    const [elemento] = criarElementosDoEfeito({ tipo: "brilho", cor: "#7a2a3c", largura: 1.2 }, "manta", PONTO);

    expect(elemento?.el.style.getPropertyValue("--cor-efeito")).toBe("#7a2a3c");
  });
});
