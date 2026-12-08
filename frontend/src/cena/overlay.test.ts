import { afterEach, describe, expect, it } from "vitest";
import type { CenarioFront } from "../cenario/tipos";
import type { Visao, VisaoPeca } from "../dominio/visao";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { CENARIO_MINIMO } from "../teste/cenarioMinimo";
import { criarOverlay } from "./overlay";

function visao(pecas: VisaoPeca[]): Visao {
  return {
    fase: "MONTANDO",
    versao: 1,
    voce: { assento: "B", nome: "Ana" },
    parceiro: { assento: "A", nome: "Bruno", conectado: true },
    convite: null,
    pecas,
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 2 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "resumo-da-sala",
  };
}

function montarOverlay(cenario: CenarioFront, pecas: VisaoPeca[]) {
  const palco = document.createElement("div");
  palco.id = "palco";
  const camadaPecas = document.createElement("div");
  const camadaLugares = document.createElement("div");
  palco.append(camadaPecas, camadaLugares);
  document.body.append(palco);
  const overlay = criarOverlay({
    palco,
    camadaPecas,
    camadaLugares,
    cenario,
    aoEscolherPeca: () => {},
    aoEscolherLugar: () => {},
    aoTocarAbertura: () => {},
  });
  overlay.desenhar(visao(pecas), { selecionada: null, sugerindo: null, destaques: [] });
  return { palco, overlay };
}

afterEach(() => {
  document.body.replaceChildren();
});

describe("criarOverlay", () => {
  it("lanterna ganha brilho antes e halo depois do botão", () => {
    const c = cenarioDoTerraco();
    const { palco } = montarOverlay(c, [{ peca: "lanterna", assento: "B", lugar: "R1" }]);

    const ordem = [...palco.querySelectorAll(".brilho-piso, button[data-peca='lanterna'], .halo")];
    expect(ordem.map((el) => el.className)).toEqual(["brilho-piso", "peca", "halo"]);
  });

  it("usa miniatura do cenário no botão de fallback", () => {
    const c = cenarioDoTerraco();
    const { palco } = montarOverlay(c, [{ peca: "banco", assento: "B", lugar: "C2" }]);

    expect(palco.querySelector<HTMLImageElement>("button[data-peca='banco'] .sprite-fallback")?.src).toMatch(
      /\/assets\/cenarios\/terraco\/miniaturas\/banco\.webp$/,
    );
  });

  it("reposicionar atualiza coordenadas projetadas dos elementos", () => {
    const c = cenarioDoTerraco();
    const { palco, overlay } = montarOverlay(c, [{ peca: "banco", assento: "B", lugar: "C2" }]);

    overlay.reposicionar({ C2: { x: 0.625, y: 0.44 } });

    const botao = palco.querySelector<HTMLElement>("button[data-peca='banco']");
    expect(botao?.style.left).toBe("62.5%");
    expect(botao?.style.top).toBe("44%");
  });

  it("focarPecaFocaOBotaoDaPecaNaoOsEfeitos", () => {
    const { palco, overlay } = montarOverlay(cenarioDoTerraco(), [{ peca: "lanterna", assento: "B", lugar: "R1" }]);

    expect(overlay.focarPeca("lanterna")).toBe(true);
    expect(document.activeElement).toBe(palco.querySelector("button[data-peca='lanterna']"));
  });

  it("focarPecaForaDaCenaDizQueNaoHa", () => {
    const { overlay } = montarOverlay(cenarioDoTerraco(), []);

    expect(overlay.focarPeca("lanterna")).toBe(false);
  });

  it("peça sem efeito não ganha brilho", () => {
    const { palco } = montarOverlay(CENARIO_MINIMO, [{ peca: "pedra", assento: "B", lugar: "P1" }]);

    expect(palco.querySelector("button[data-peca='pedra']")).not.toBeNull();
    expect(palco.querySelector(".brilho-piso")).toBeNull();
    expect(palco.querySelector(".halo")).toBeNull();
  });
});
