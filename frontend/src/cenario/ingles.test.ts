import { beforeEach, describe, expect, it, vi } from "vitest";
import { jsonsDoTerraco } from "../teste/cenarioDoTerraco";
import { importarEmIngles, portuguesEm } from "../teste/emIngles";
import type { CenarioFront } from "./tipos";

// Apelidos em português, inclusive igual a um lado: a pessoa escolhe o nome, e ele passa intacto.
const NOMES = { A: "direito", B: "Você" };
const DADOS = Object.values(NOMES);

const CENARIOS = [
  {
    id: "terraco",
    chaveDoLado: "ladoTelescopio",
    deA: ["manta", "radio"],
    deB: ["lanterna", "garrafa"],
    pecas: ["telescopio", "manta", "radio", "banco", "lanterna", "garrafa"],
  },
  {
    id: "praia",
    chaveDoLado: "ladoCadeira",
    deA: ["guarda-sol", "violao"],
    deB: ["cesta", "tocha"],
    pecas: ["cadeira", "guarda-sol", "violao", "fogueira", "cesta", "tocha"],
  },
];

describe.each(CENARIOS)("$id em inglês", ({ id, chaveDoLado, deA, deB, pecas }) => {
  let c: CenarioFront;
  beforeEach(async () => {
    const { terracoEmIngles, praiaEmIngles } = await importarEmIngles(() => import("../teste/cenariosEmIngles"));
    c = id === "praia" ? praiaEmIngles() : terracoEmIngles();
  });

  it("a legenda sai em inglês em todo desfecho", () => {
    for (const secundariaA of deA) {
      for (const secundariaB of deB) {
        for (const lado of ["esquerdo", "direito"]) {
          const { titulo, texto } = c.legenda({ secundariaA, secundariaB, [chaveDoLado]: lado }, NOMES);

          expect(portuguesEm(titulo)).toEqual([]);
          expect(portuguesEm(texto, DADOS)).toEqual([]);
          expect(texto).toContain(lado === "esquerdo" ? "the left side" : "the right side");
          expect(texto).toContain("direito brought the");
        }
      }
    }
  });

  it("cada frase de relação fala das duas peças do par", () => {
    const nomeCurto = (peca: string) => c.peca(peca).nome.toLowerCase().split(" ").at(-1) ?? "";
    let comFrase = 0;
    for (const [i, a] of pecas.entries()) {
      for (const b of pecas.slice(i + 1)) {
        for (const frase of c.frasesDeRelacao([
          { peca: a, lugar: "L1" },
          { peca: b, lugar: "L1" },
        ])) {
          comFrase += 1;
          expect(frase.toLowerCase()).toContain(nomeCurto(a));
          expect(frase.toLowerCase()).toContain(nomeCurto(b));
        }
      }
    }
    expect(comFrase).toBe(12);
  });
});

it("a legenda inteira do terraço e da praia", async () => {
  const { terracoEmIngles, praiaEmIngles } = await importarEmIngles(() => import("../teste/cenariosEmIngles"));
  const nomes = { A: "Ana", B: "Bruno" };

  expect(
    terracoEmIngles().legenda({ secundariaA: "manta", secundariaB: "garrafa", ladoTelescopio: "esquerdo" }, nomes),
  ).toEqual({
    titulo: "One night, a blanket, and a thermos",
    texto:
      "Ana's telescope points to the left side of the sky, and that's where the meteors cross. " +
      "Ana brought the blanket; Bruno brought the bench and the thermos.",
  });
  expect(
    praiaEmIngles().legenda({ secundariaA: "violao", secundariaB: "tocha", ladoCadeira: "direito" }, nomes),
  ).toEqual({
    titulo: "One sunset, a guitar, and a bamboo torch",
    texto:
      "Ana's chair faces the sea on the right side, where the waves break on the sand. " +
      "Ana brought the guitar; Bruno brought the bonfire and the bamboo torch.",
  });
});

describe("carregarCenario em inglês", () => {
  const buscarFalso = (textos: unknown) => {
    const { cenario, geometria } = jsonsDoTerraco();
    const respostas: Record<string, unknown> = {
      "/assets/cenarios/terraco/cenario.json": cenario,
      "/assets/cenarios/terraco/cena/cena3d.json": geometria,
      "/assets/cenarios/terraco/textos.en.json": textos,
    };
    return vi.fn<typeof fetch>((entrada) => {
      const corpo = typeof entrada === "string" ? respostas[entrada] : undefined;
      return Promise.resolve(
        corpo === undefined ? new Response(null, { status: 404 }) : new Response(JSON.stringify(corpo)),
      );
    });
  };

  it("busca os textos em paralelo com os outros dois e os aplica", async () => {
    const { carregarCenario, textosDoTerracoEmIngles } = await importarEmIngles(async () => ({
      ...(await import("./carregar")),
      ...(await import("../teste/cenariosEmIngles")),
    }));
    const buscar = buscarFalso(textosDoTerracoEmIngles());

    const carregando = carregarCenario("terraco", buscar);
    expect(buscar).toHaveBeenCalledTimes(3);

    expect((await carregando).nome).toBe("The Starlit Terrace");
  });

  it("sem o arquivo de textos, não mostra o cenário em português", async () => {
    const { carregarCenario } = await importarEmIngles(() => import("./carregar"));

    await expect(carregarCenario("terraco", buscarFalso(undefined))).rejects.toThrow("404");
  });
});
