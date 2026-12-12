import { beforeEach, describe, expect, it } from "vitest";
import mensagensDoServidor from "../../../src/main/resources/idioma/mensagens.en.json";
import type { CenarioFront } from "../cenario/tipos";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";
import type { Visao } from "./visao";

const importar = async () => ({
  ...(await import("./ajuste")),
  ...(await import("./apelido")),
  ...(await import("./artigos")),
  ...(await import("./mensagens")),
  ...(await import("../teste/cenariosEmIngles")),
});

const CENARIOS = [
  ["terraco", ["telescopio", "manta", "radio", "banco", "lanterna", "garrafa"], "terrace", "lanterns"],
  ["praia", ["cadeira", "guarda-sol", "violao", "fogueira", "cesta", "tocha"], "beach", "torches"],
] as const;
const LUGARES = ["C1", "C2", "L1", "L2", "R1", "R2"];
const CODIGOS = [
  "REDE",
  "SERVIDOR",
  "RESPOSTA_INVALIDA",
  "SEM_ASSENTO",
  "CONVITE_INVALIDO",
  "PECA_ALHEIA",
  "ORIGEM_RECUSADA",
  "LUGAR_OCUPADO",
  "VERSAO_OBSOLETA",
  "ESPERE_PRIMEIRA_PECA",
  "FASE_INVALIDA",
  "ACAO_DE_ENCONTRO_INVALIDA",
  "ABERTURA_EM_ANDAMENTO",
  "INCOMPLETA",
  "LUGAR_INVALIDO",
  "PECA_INVALIDA",
  "APELIDO_INVALIDO",
  "LIMITE_SALAS",
  "SALA_ENCERRADA",
  "SALA_INEXISTENTE",
  "TEAPOT",
];

const erro = (codigo: string) => ({ codigo, status: 418, motivo: null });

function visao(mudancas: Partial<Visao> = {}): Visao {
  return {
    fase: "MONTANDO",
    versao: 3,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bruno", conectado: true },
    convite: null,
    pecas: [],
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 0 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "resumo-da-sala",
    ...mudancas,
  };
}

let m: Awaited<ReturnType<typeof importar>>;
beforeEach(async () => {
  m = await importarEmIngles(importar);
});

it("os catálogos não têm português", async () => {
  const textos = textosDe(await importarEmIngles(() => import("./textos")));

  expect(textos.length).toBeGreaterThan(30);
  expect(textos.flatMap((texto) => portuguesEm(texto))).toEqual([]);
});

describe.each(CENARIOS)("%s em inglês", (id, pecas, local, itensDaAbertura) => {
  let c: CenarioFront;
  beforeEach(() => {
    c = id === "praia" ? m.praiaEmIngles() : m.terracoEmIngles();
  });

  it("todo código de erro sai em inglês, com e sem parceiro", () => {
    for (const codigo of CODIGOS) {
      for (const v of [visao(), null]) {
        expect(portuguesEm(m.mensagemDeErro(erro(codigo), v, c)), codigo).toEqual([]);
        expect(portuguesEm(m.textoRecusaDoSinal(erro(codigo), v, c)), codigo).toEqual([]);
      }
    }
  });

  it("as frases com o lugar e a abertura são as do cenário", () => {
    expect(m.mensagemDeErro(erro("PECA_ALHEIA"), visao(), c)).toBe(
      `This item belongs to Bruno. Tap it on the ${local} to suggest moving it.`,
    );
    expect(m.mensagemDeErro(erro("FASE_INVALIDA"), visao(), c)).toBe(
      `You can't do that at this stage. The ${local} has been updated.`,
    );
    expect(m.mensagemDeErro(erro("INCOMPLETA"), visao(), c)).toBe(
      `There are still items to place on the ${local} before you can confirm.`,
    );
    expect(m.mensagemDeErro(erro("ABERTURA_EM_ANDAMENTO"), visao(), c)).toBe(
      `Wait for the ${itensDaAbertura} to light up.`,
    );
    expect(m.localNoTexto(c)).toBe(`on the ${local}`);
    expect(m.aoLocalTexto(c)).toBe(`to the ${local}`);
  });

  it("colocar, mover e tirar formam a frase inteira com toda peça e todo lugar", () => {
    const com = (peca: string, lugar: string | null) => visao({ pecas: [{ peca, assento: "B", lugar }] });
    for (const peca of pecas) {
      const { artigo } = c.peca(peca);
      expect(artigo).toMatch(/^the [a-z ]+$/);
      expect(m.textoPecasDoParceiro(c, com(peca, "L1"), com(peca, null))).toBe(`Bruno took ${artigo} back.`);
      expect(m.porArtigo(artigo)).toBe(`for ${artigo}`);
      for (const lugar of LUGARES) {
        const outro = lugar === "L1" ? "R2" : "L1";
        const { nome } = c.lugar(lugar);
        expect(nome).toMatch(/^(center|back|front) (left|right)$/);
        expect(m.textoPecasDoParceiro(c, com(peca, null), com(peca, lugar))).toBe(
          `Bruno placed ${artigo} at the ${nome}.`,
        );
        expect(m.textoPecasDoParceiro(c, com(peca, outro), com(peca, lugar))).toBe(
          `Bruno moved ${artigo} to the ${nome}.`,
        );
      }
    }
  });

  it("a contagem do que falta tem singular e plural", () => {
    const faltam = (n: number) => visao({ confirmacao: { podeConfirmar: false, faltam: n } });

    expect(m.textoMotivoConfirmacao(faltam(1), c)).toBe(`1 item left to place on the ${local}.`);
    expect(m.textoMotivoConfirmacao(faltam(4), c)).toBe(`4 items left to place on the ${local}.`);
  });

  it("o resultado junta a legenda e as relações em inglês", () => {
    const revelada = visao({
      fase: "REVELADO",
      pecas: pecas.map((peca, i) => ({ peca, assento: i < 3 ? "A" : "B", lugar: "L1" })),
      resultado: {
        secundariaA: pecas[1],
        secundariaB: pecas[4],
        ladoTelescopio: "esquerdo",
        ladoCadeira: "esquerdo",
      },
    });

    const { titulo, texto } = m.textoResultado(c, revelada);
    expect(portuguesEm(`${titulo} ${texto}`)).toEqual([]);
  });
});

it("sem cenário, as frases falam do terraço", () => {
  expect(m.localNoTexto()).toBe("on the terrace");
  expect(m.aoLocalTexto()).toBe("to the terrace");
});

it("o parceiro ausente vira the other person, com maiúscula só no começo da frase", () => {
  expect(m.mensagemDeErro(erro("LUGAR_OCUPADO"), null)).toBe(
    "The other person just took this spot. Choose another one.",
  );
  expect(m.textoBloqueio("ESPERE_PRIMEIRA_PECA", null)).toBe(
    mensagensDoServidor["Espere a outra pessoa colocar a primeira peça."],
  );
});

it("a frase que também vem do servidor é a mesma", () => {
  const doServidor = (frase: keyof typeof mensagensDoServidor) => mensagensDoServidor[frase];

  expect(m.mensagemDeErro(erro("ACAO_DE_ENCONTRO_INVALIDA"), null)).toBe(
    doServidor("Essa ação não vale neste momento do encontro."),
  );
  expect(m.mensagemDeErro(erro("ABERTURA_EM_ANDAMENTO"), null)).toBe(doServidor("Espere as lanternas acenderem."));
  expect(m.mensagemDeErro(erro("CONVITE_INVALIDO"), null)).toContain(doServidor("Este convite não vale mais."));
  expect(m.mensagemDeErro(erro("SALA_INEXISTENTE"), null)).toContain(doServidor("Este terraço não existe mais."));
  expect(m.mensagemDeErro(erro("PECA_INVALIDA"), null)).toContain(doServidor("Peça desconhecida."));
  expect(m.textoEncerrado("CONTA_EXCLUIDA").texto).toBe(doServidor("A outra pessoa saiu do Duora."));
});

it("saída, encerramento e conexão em inglês; o apelido passa intacto", () => {
  const nome = "Você e João";
  const textos = [
    ...["SAIU", "VOCE_SAIU", "SEM_ENCONTRO", "CONTA_EXCLUIDA", "EXPIROU", "SALA_INEXISTENTE"].flatMap((motivo) =>
      textosDe([m.textoEncerrado(motivo, nome), m.textoEncerrado(motivo, null)]),
    ),
    ...textosDe([m.textoConfirmarSaida(nome), m.textoConfirmarSaida(null)]),
  ];
  expect(textos.flatMap((texto) => portuguesEm(texto, [nome]))).toEqual([]);
  expect(m.textoConfirmarSaida(nome).aviso).toBe(`This closes the terrace for ${nome} too.`);

  const conectado = (sim: boolean) => visao({ parceiro: { assento: "B", nome, conectado: sim } });
  expect(m.textoConexaoDoParceiro(conectado(true), conectado(false))).toBe(`${nome} lost connection.`);
  expect(m.textoConexaoDoParceiro(conectado(false), conectado(true))).toBe(`${nome} is back.`);
});

it("confirmação e pedido de ajuste em inglês", () => {
  expect(m.textoMotivoConfirmacao(visao({ prontos: { voce: true, parceiro: false } }))).toBe(
    "You confirmed. Waiting for Bruno.",
  );
  expect(m.textoMotivoConfirmacao(visao({ prontos: { voce: false, parceiro: true } }))).toBe(
    "Bruno already confirmed this scene.",
  );
  expect(m.textoDoPedido(visao({ ajuste: { deAssento: "A" } }))).toBe("Waiting for Bruno to accept.");
  expect(m.textoDoPedido(visao({ ajuste: { deAssento: "B" } }))).toBe("Bruno wants to adjust the scene.");
});

it.each(["", "a".repeat(21), "a\u0007"])("o erro do apelido %j sai em inglês", (apelido) => {
  const texto = m.validarApelido(apelido);

  expect(texto).not.toBe("");
  expect(portuguesEm(texto)).toEqual([]);
});
