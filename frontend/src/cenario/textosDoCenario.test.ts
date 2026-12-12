import { describe, expect, it } from "vitest";
import { jsonsDaPraia } from "../teste/cenarioDaPraia";
import { jsonsDoTerraco } from "../teste/cenarioDoTerraco";
import { textosDaPraiaEmIngles, textosDoTerracoEmIngles } from "../teste/cenariosEmIngles";
import { portuguesEm, textosDe } from "../teste/emIngles";
import { aplicarTextos } from "./textosDoCenario";
import { ErroCenario } from "./tipos";

const CENARIO = {
  id: "minimo",
  nome: "Mínimo",
  textos: { pronto: "Pronto" },
  zonas: { unica: { descricao: "Vai aqui", checklist: "" } },
  lugares: { P1: { nome: "primeiro" } },
  pecas: { pedra: { nome: "Pedra", artigo: "a pedra", zona: "unica", obrigatoria: true } },
  sons: { evento: { som: "onda", volume: 0.5 } },
  legenda: { titulo: "Fim" },
  relacoes: [{ pecas: ["pedra", "folha"], perto: "Juntas." }],
};

const TEXTOS = {
  nome: "Minimal",
  textos: { pronto: "Ready" },
  zonas: { unica: { descricao: "Goes here", checklist: "" } },
  lugares: { P1: { nome: "first" } },
  pecas: { pedra: { nome: "Stone", artigo: "the stone" } },
  legenda: { titulo: "The end" },
  relacoes: [{ perto: "Together." }],
};

describe("aplicarTextos", () => {
  it("troca só os textos e não mexe no cenário recebido", () => {
    const original = structuredClone(CENARIO);

    expect(aplicarTextos(CENARIO, TEXTOS)).toEqual({
      id: "minimo",
      nome: "Minimal",
      textos: { pronto: "Ready" },
      zonas: { unica: { descricao: "Goes here", checklist: "" } },
      lugares: { P1: { nome: "first" } },
      pecas: { pedra: { nome: "Stone", artigo: "the stone", zona: "unica", obrigatoria: true } },
      sons: { evento: { som: "onda", volume: 0.5 } },
      legenda: { titulo: "The end" },
      relacoes: [{ pecas: ["pedra", "folha"], perto: "Together." }],
    });
    expect(CENARIO).toEqual(original);
  });

  it.each([
    ["pecas.pedra.artigo", { ...TEXTOS, pecas: { pedra: { nome: "Stone" } } }],
    ["relacoes.0.perto", { ...TEXTOS, relacoes: [] }],
    ["zonas.unica.checklist", { ...TEXTOS, zonas: { unica: { descricao: "Goes here" } } }],
    ["nome", null],
  ])("texto faltando em %s lança ErroCenario", (caminho, textos) => {
    const aplicar = () => aplicarTextos(CENARIO, textos);

    expect(aplicar).toThrow(ErroCenario);
    expect(aplicar).toThrow(caminho);
  });

  it.each([
    ["pecas.folha.nome", { ...TEXTOS, pecas: { ...TEXTOS.pecas, folha: { nome: "Leaf" } } }],
    ["relacoes.1.perto", { ...TEXTOS, relacoes: [...TEXTOS.relacoes, { perto: "Again." }] }],
    // Só texto: o arquivo em inglês não troca id, zona nem volume.
    ["pecas.pedra.zona", { ...TEXTOS, pecas: { pedra: { ...TEXTOS.pecas.pedra, zona: "outra" } } }],
    ["sons.evento.volume", { ...TEXTOS, sons: { evento: { volume: 1 } } }],
  ])("texto sobrando em %s lança ErroCenario", (caminho, textos) => {
    const aplicar = () => aplicarTextos(CENARIO, textos);

    expect(aplicar).toThrow(ErroCenario);
    expect(aplicar).toThrow(caminho);
  });
});

describe.each([
  ["terraco", jsonsDoTerraco, textosDoTerracoEmIngles],
  ["praia", jsonsDaPraia, textosDaPraiaEmIngles],
])("textos.en.json de %s", (_id, jsons, textosEmIngles) => {
  it("cobre exatamente os textos do cenario.json", () => {
    expect(() => aplicarTextos(jsons().cenario, textosEmIngles())).not.toThrow();
  });

  it("não tem português", () => {
    // Os marcadores {secundariaA.nomeMinusculo} são nomes de campo, não texto.
    const textos = textosDe(textosEmIngles()).map((texto) => texto.replace(/\{[^}]*\}/g, ""));

    expect(textos.flatMap((texto) => portuguesEm(texto))).toEqual([]);
  });

  it("só deixa vazio o texto que é vazio em português", () => {
    const vazios = (json: unknown) =>
      textosDe(aplicarTextos(jsons().cenario, json)).filter((texto) => texto.trim() === "").length;
    const emPortugues = textosDe(jsons().cenario).filter((texto) => texto === "").length;

    expect(vazios(textosEmIngles())).toBe(emPortugues);
  });
});
