import { afterEach, describe, expect, it } from "vitest";
import type { Visao, VisaoPeca } from "../dominio/visao";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";
import type { MarcasDaCena } from "./overlay";

const CENARIOS = [
  ["terraco", ["telescopio", "manta", "radio"], ["banco", "lanterna", "garrafa"], "Light your lantern"],
  ["praia", ["cadeira", "guarda-sol", "violao"], ["fogueira", "cesta", "tocha"], "Light your torch"],
] as const;
const LUGARES = ["C1", "L1", "R1", "C2", "L2", "R2"];

function visao(mudancas: Partial<Visao>): Visao {
  return {
    fase: "MONTANDO",
    versao: 1,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "João", conectado: true },
    convite: null,
    pecas: [],
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 2 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "resumo-da-sala",
    ...mudancas,
  };
}

async function montar(id: string) {
  const { criarOverlay, terracoEmIngles, praiaEmIngles } = await importarEmIngles(async () => ({
    ...(await import("./overlay")),
    ...(await import("../teste/cenariosEmIngles")),
  }));
  const palco = document.createElement("div");
  const camadaPecas = document.createElement("div");
  const camadaLugares = document.createElement("div");
  palco.append(camadaPecas, camadaLugares);
  document.body.append(palco);
  const bloqueios: (string | null)[] = [];
  const overlay = criarOverlay({
    palco,
    camadaPecas,
    camadaLugares,
    cenario: id === "praia" ? praiaEmIngles() : terracoEmIngles(),
    aoEscolherPeca: () => {},
    aoEscolherLugar: (_lugar, bloqueio) => bloqueios.push(bloqueio),
    aoTocarAbertura: () => {},
  });
  const rotulos = () => [...palco.querySelectorAll("button")].map((botao) => botao.getAttribute("aria-label") ?? "");
  return {
    palco,
    bloqueios,
    rotulos,
    desenhar: (v: Visao, marcas: Partial<MarcasDaCena> = {}) => {
      overlay.desenhar(v, { selecionada: null, sugerindo: null, destaques: [], ...marcas });
    },
    /** Todo texto que a cena mostra ou lê em voz alta. */
    textos: () => [
      palco.textContent,
      ...rotulos(),
      ...[...palco.querySelectorAll<HTMLElement>("[title]")].map((el) => el.title),
    ],
  };
}

const semPortugues = (textos: string[]) => {
  expect(textos.flatMap((texto) => portuguesEm(texto, ["João"]))).toEqual([]);
};

afterEach(() => {
  document.body.replaceChildren();
});

it("o catálogo da cena não tem português", async () => {
  const { CENA } = await importarEmIngles(() => import("./textos"));

  // O nome da peça entra em minúsculas: só com texto de verdade, e não com os números do textosDe.
  semPortugues(textosDe({ ...CENA, pecaNoLugar: CENA.pecaNoLugar("Blanket", "João", "back left") }));
});

describe.each(CENARIOS)("overlay de %s em inglês", (id, minhas, dela, acender) => {
  it("toda peça colocada, com sinal e destaque", async () => {
    const cena = await montar(id);
    const pecas = [...minhas, ...dela].map((peca, i): VisaoPeca => ({
      peca,
      assento: i < 3 ? "A" : "B",
      lugar: LUGARES[i] ?? null,
      destinosSugeriveis: i < 3 ? undefined : ["L1"],
    }));
    cena.desenhar(visao({ pecas, sinal: { peca: dela[0], deAssento: "A", lugar: "L1" } }), {
      destaques: [dela[0]],
    });

    semPortugues(cena.textos());
    expect(cena.rotulos()).toHaveLength(6);
    expect(cena.palco.textContent).toContain("You");
    for (const rotulo of cena.rotulos()) {
      expect(rotulo).toMatch(/^(Ana|João)'s [a-z ]+, (center|back|front) (left|right)/);
    }
  });

  it("colocar e sugerir formam a frase inteira com toda peça", async () => {
    const cena = await montar(id);
    for (const peca of minhas) {
      cena.desenhar(visao({ pecas: [{ peca, assento: "A", lugar: null, lugaresPermitidos: LUGARES }] }), {
        selecionada: peca,
      });
      expect(cena.rotulos()).toHaveLength(6);
      for (const rotulo of cena.rotulos()) {
        expect(rotulo).toMatch(/^Place the [a-z ]+ at the (center|back|front) (left|right)$/);
      }
    }
    for (const peca of dela) {
      cena.desenhar(visao({ pecas: [{ peca, assento: "B", lugar: null, destinosSugeriveis: LUGARES }] }), {
        sugerindo: peca,
      });
      expect(cena.palco.textContent).toContain("How about here?");
      for (const rotulo of cena.rotulos()) {
        expect(rotulo).toMatch(/^How about here\? Suggest moving the [a-z ]+ to the (center|back|front) (left|right)$/);
      }
    }
  });

  it("o lugar ocupado diz por quem", async () => {
    const cena = await montar(id);
    cena.desenhar(
      visao({
        pecas: [
          { peca: minhas[0], assento: "A", lugar: null, lugaresPermitidos: [] },
          { peca: dela[0], assento: "B", lugar: "C2" },
        ],
      }),
      { selecionada: minhas[0] },
    );

    semPortugues(cena.textos());
    const ocupado = cena.palco.querySelector<HTMLButtonElement>(".lugar");
    expect(ocupado?.title).toBe("This spot is taken by João");
    expect(ocupado).toHaveAttribute("aria-label", "center right, taken by João");
    ocupado?.click();
    expect(cena.bloqueios).toEqual(["taken by João"]);
  });

  it("a abertura pede o gesto do cenário", async () => {
    const cena = await montar(id);
    cena.desenhar(visao({ abertura: { ativa: true, voceTocou: false, outroTocou: false, acesa: false } }));

    expect(cena.rotulos()).toEqual([acender]);
  });
});
