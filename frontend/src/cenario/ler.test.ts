import { describe, expect, it } from "vitest";
import {
  cenarioDoTerraco,
  cenarioDoTerracoComAbertura,
  jsonsDoTerraco,
  jsonsDoTerracoComAbertura,
} from "../teste/cenarioDoTerraco";
import { CENARIO_MINIMO } from "../teste/cenarioMinimo";
import { lerCenario } from "./ler";
import { ErroCenario } from "./tipos";

/** O objeto no caminho dado de um JSON lido, para os testes o alterarem. */
function em(raiz: unknown, ...caminho: string[]): Record<string, unknown> {
  let atual = raiz;
  for (const chave of caminho) {
    atual = (atual as Record<string, unknown>)[chave];
  }
  return atual as Record<string, unknown>;
}

/** Mensagem do ErroCenario da leitura; qualquer outro desfecho falha o teste. */
function erroAoLer(cenario: unknown, geometria: unknown, id = "terraco"): string {
  try {
    lerCenario(cenario, geometria, id);
  } catch (erro) {
    if (erro instanceof ErroCenario) {
      return erro.message;
    }
    throw erro;
  }
  throw new Error("A leitura deveria ter lançado ErroCenario");
}

describe("lerCenario: validação", () => {
  it("o cenário do terraço é válido", () => {
    const c = cenarioDoTerraco();

    expect(c.id).toBe("terraco");
    expect(c.nome).toBe("Terraço das Estrelas Cadentes");
  });

  it("bate com as peças e os lugares do terraço", () => {
    const c = cenarioDoTerraco();

    expect(c.peca("telescopio")).toEqual({
      nome: "Telescópio",
      artigo: "o telescópio",
      assento: "A",
      zona: "centro",
      obrigatoria: true,
    });
    expect(c.peca("manta")).toEqual({
      nome: "Manta",
      artigo: "a manta",
      assento: "A",
      zona: "lateral",
      obrigatoria: false,
    });
    expect(c.peca("radio")).toEqual({
      nome: "Rádio",
      artigo: "o rádio",
      assento: "A",
      zona: "lateral",
      obrigatoria: false,
    });
    expect(c.peca("banco")).toEqual({
      nome: "Banco",
      artigo: "o banco",
      assento: "B",
      zona: "centro",
      obrigatoria: true,
    });
    expect(c.peca("lanterna")).toEqual({
      nome: "Lanterna",
      artigo: "a lanterna",
      assento: "B",
      zona: "lateral",
      obrigatoria: false,
    });
    expect(c.peca("garrafa")).toEqual({
      nome: "Garrafa térmica",
      artigo: "a garrafa térmica",
      assento: "B",
      zona: "lateral",
      obrigatoria: false,
    });
    expect(["C1", "C2", "L1", "L2", "R1", "R2"].map((id) => c.lugar(id).nome)).toEqual([
      "centro, à esquerda",
      "centro, à direita",
      "fundo, à esquerda",
      "frente, à esquerda",
      "fundo, à direita",
      "frente, à direita",
    ]);
  });

  it("falta de artigo aponta o caminho", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    delete em(cenario, "pecas", "manta").artigo;

    expect(erroAoLer(cenario, geometria)).toContain("pecas.manta.artigo");
  });

  it("chave desconhecida é recusada", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    em(cenario, "pecas", "manta").cor = "azul";

    expect(erroAoLer(cenario, geometria)).toContain("pecas.manta");
  });

  it("modelo de peça ausente em props é recusado", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    delete em(geometria, "props").telescopio;

    expect(erroAoLer(cenario, geometria)).toContain("telescopio");
  });

  it("lugar sem posição 3D de 3 coordenadas no cena3d.json é recusado", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    em(geometria, "lugares", "C1").pos = [1, 2];

    expect(erroAoLer(cenario, geometria)).toContain("lugares.C1.pos");
  });

  it("lugar sem ponto no cena3d.json é recusado", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    delete em(geometria, "lugares").C1;

    expect(erroAoLer(cenario, geometria)).toContain("C1");
  });

  it("zona inexistente é recusada", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    em(cenario, "pecas", "manta").zona = "teto";

    expect(erroAoLer(cenario, geometria)).toContain("pecas.manta.zona");
  });

  it("id diferente do pedido é recusado", () => {
    const { cenario, geometria } = jsonsDoTerraco();

    expect(erroAoLer(cenario, geometria, "minimo")).toContain('id: esperado "minimo", veio "terraco"');
  });

  it("relação com peça inexistente é recusada", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    (em(cenario).relacoes as unknown[]).push({ pecas: ["vaso", "banco"], perto: "Perto." });

    expect(erroAoLer(cenario, geometria)).toContain("vaso");
  });

  it("relação com peças iguais é recusada", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    (em(cenario).relacoes as unknown[]).push({ pecas: ["banco", "banco"], perto: "Perto." });

    expect(erroAoLer(cenario, geometria)).toContain("relacoes.12");
  });

  it("relações sem raioPerto são recusadas", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    delete em(cenario).raioPerto;

    expect(erroAoLer(cenario, geometria)).toContain("raioPerto");
  });

  it("corForaDoFormatoRecusada", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    em(cenario, "revelacao").banco = [{ tipo: "brilho", cor: "vinho", largura: 1.6 }];

    expect(erroAoLer(cenario, geometria)).toContain("revelacao.banco.0.cor");
  });

  it("somDeNotasComBarraRecusado", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    em(cenario, "revelacao").radio = [{ tipo: "notas", som: "../x", volume: 0.4 }];

    expect(erroAoLer(cenario, geometria)).toContain("revelacao.radio.0.som");
  });

  it("somDeNotasComExtensaoRecusado", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    em(cenario, "revelacao").radio = [{ tipo: "notas", som: "radio-notas.mp3", volume: 0.4 }];

    expect(erroAoLer(cenario, geometria)).toContain("revelacao.radio.0.som");
  });

  it("aberturaComLugarInexistenteRecusada", () => {
    const { cenario, geometria } = jsonsDoTerracoComAbertura();
    em(cenario, "abertura", "lugares").A = "Z9";

    expect(erroAoLer(cenario, geometria)).toContain("abertura.lugares.A");
  });

  it("aberturaComModeloSemPropsRecusada", () => {
    const { cenario, geometria } = jsonsDoTerracoComAbertura();
    em(cenario, "abertura").modelo = "lampiao";

    expect(erroAoLer(cenario, geometria)).toContain("abertura.modelo");
  });

  it.each([0, -0.5])("aberturaComEscalaSemTamanhoRecusada: %d", (escala) => {
    const { cenario, geometria } = jsonsDoTerracoComAbertura();
    em(cenario, "abertura").escala = escala;

    expect(erroAoLer(cenario, geometria)).toContain("abertura.escala");
  });

  it("aberturaDeTipoDesconhecidoRecusada", () => {
    const { cenario, geometria } = jsonsDoTerracoComAbertura();
    em(cenario, "abertura").tipo = "soprar-junto";

    expect(erroAoLer(cenario, geometria)).toContain("abertura.tipo");
  });

  it("cenário sem relações continua válido", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    delete em(cenario).raioPerto;
    delete em(cenario).relacoes;

    expect(
      lerCenario(cenario, geometria, "terraco").frasesDeRelacao([
        { peca: "telescopio", lugar: "C1" },
        { peca: "lanterna", lugar: "L2" },
      ]),
    ).toEqual([]);
  });

  it("o cenário mínimo é lido", () => {
    expect(CENARIO_MINIMO.id).toBe("minimo");
    expect(CENARIO_MINIMO.peca("pedra")).toEqual({
      nome: "Pedra",
      artigo: "a pedra",
      assento: "A",
      zona: "unica",
      obrigatoria: true,
    });
    expect(CENARIO_MINIMO.lugar("P2")).toEqual({ nome: "segundo lugar" });
  });
});

describe("lerCenario: consultas", () => {
  const c = cenarioDoTerraco();

  it("peça desconhecida lança como hoje", () => {
    expect(() => c.peca("vaso")).toThrow("Peça desconhecida: vaso");
  });

  it("lugar desconhecido lança como hoje", () => {
    expect(() => c.lugar("Z9")).toThrow("Lugar desconhecido: Z9");
  });

  it("zona traz os textos do cenário", () => {
    expect(c.zona("centro")).toEqual({
      descricao: "Vai na área de observação, no centro",
      instrucao: "na área de observação, no centro",
      checklist: "{nome} no centro",
    });
  });

  it("urlModelo aponta para o modelo .glb do cenário", () => {
    expect(c.urlModelo("banco")).toBe("/assets/cenarios/terraco/modelos/banco.glb");
  });

  it("urlMiniatura aponta para a miniatura WebP do cenário", () => {
    expect(c.urlMiniatura("banco")).toBe("/assets/cenarios/terraco/miniaturas/banco.webp");
  });

  it("urlPoster aponta para o poster do momento", () => {
    expect(c.urlPoster("crepusculo")).toBe("/assets/cenarios/terraco/posters/poster-crepusculo.webp");
  });

  it("som traz url e volume", () => {
    expect(c.som("meteoro")).toEqual({ url: "/assets/cenarios/terraco/audio/meteoro.mp3", volume: 0.5 });
    expect(c.eventoSonoro()).toEqual({
      som: "meteoro",
      url: "/assets/cenarios/terraco/audio/meteoro.mp3",
      volume: 0.5,
    });
  });

  it("audio usa o nome-base", () => {
    expect(c.audio("radio-notas")).toBe("/assets/cenarios/terraco/audio/radio-notas.mp3");
  });

  it.each(["../cena/x", "radio-notas.mp3", "Radio", "", "a/b"])("audio recusa %j, que não é nome-base", (nome) => {
    expect(() => c.audio(nome)).toThrow(`Som "${nome}" não é um nome-base`);
  });

  it("revelação da lanterna traz os três efeitos", () => {
    expect(c.revelacao("lanterna")).toEqual([
      { tipo: "brilho-piso", largura: 2.4 },
      { tipo: "halo", alturaProjetada: 0.3464, largura: 0.75 },
      { tipo: "tremular" },
    ]);
  });

  it("aberturaTrazModeloEscalaELugares", () => {
    expect(cenarioDoTerracoComAbertura().abertura()).toEqual({
      tipo: "acender-junto",
      modelo: "lanterna",
      escala: 0.5,
      lugares: { A: "L2", B: "R2" },
    });
  });

  it("cenárioSemAberturaDevolveNull", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    delete em(cenario).abertura;

    expect(lerCenario(cenario, geometria, "terraco").abertura()).toBeNull();
  });

  it("peça sem efeitos não tem revelação", () => {
    const { cenario, geometria } = jsonsDoTerraco();
    delete em(cenario, "revelacao").banco;

    expect(lerCenario(cenario, geometria, "terraco").revelacao("banco")).toEqual([]);
  });
});
