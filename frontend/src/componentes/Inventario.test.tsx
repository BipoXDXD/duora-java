import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { Visao, VisaoPeca } from "../dominio/visao";
import { cenarioDaPraia } from "../teste/cenarioDaPraia";
import { CENARIO_MINIMO } from "../teste/cenarioMinimo";
import { renderComCenario } from "../teste/comCenario";
import { Inventario } from "./Inventario";

function peca(peca: string, lugar: string | null, bloqueio: string | null = null): VisaoPeca {
  return { peca, assento: "A", lugar, lugaresPermitidos: [], bloqueio };
}

function visao(pecas: VisaoPeca[]): Visao {
  return {
    fase: "MONTANDO",
    versao: 3,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bruno", conectado: true },
    convite: null,
    pecas: [...pecas, { peca: "banco", assento: "B", lugar: null }],
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 2 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "resumo-da-sala",
  };
}

const MONTANDO = visao([peca("telescopio", "C1"), peca("manta", "L1"), peca("radio", null)]);

/** As ações da sessão que o inventário usa, ligadas a espiões: a peça escolhida, o "Tirar do terraço" e o "Mover …". */
function acoesEspiadas() {
  const aoEscolher = vi.fn<(peca: string) => void>();
  const aoRetirar = vi.fn<() => void>();
  const aoMoverPara = vi.fn<(peca: string, lugar: string) => void>();
  const acoes = {
    escolherPeca: (peca: string) => {
      aoEscolher(peca);
      return Promise.resolve();
    },
    retirar: () => {
      aoRetirar();
      return Promise.resolve();
    },
    moverPara: (peca: string, lugar: string) => {
      aoMoverPara(peca, lugar);
      return Promise.resolve();
    },
  };
  return { acoes, aoEscolher, aoRetirar, aoMoverPara };
}

function renderizar(v: Visao, mudancas: Partial<Parameters<typeof Inventario>[0]> = {}) {
  const { acoes, aoEscolher, aoRetirar, aoMoverPara } = acoesEspiadas();
  const props = { visao: v, selecionada: null, enviando: null, acoes, ...mudancas };
  renderComCenario(<Inventario {...props} />);
  return { ...props, aoEscolher, aoRetirar, aoMoverPara };
}

const item = (nome: RegExp) => screen.getByRole("button", { name: nome });

describe("Inventario", () => {
  it("a segunda peça lateral mostra a troca", () => {
    renderizar(MONTANDO);

    expect(within(item(/^Rádio/)).getByText("Troca a manta pelo rádio")).toBeInTheDocument();
  });

  it("a troca contrai o artigo feminino em pela", () => {
    const pecaB = (p: string, lugar: string | null): VisaoPeca => ({ ...peca(p, lugar), assento: "B" });
    renderizar({
      ...MONTANDO,
      voce: { assento: "B", nome: "Bruno" },
      pecas: [pecaB("banco", "C2"), pecaB("lanterna", "R1"), pecaB("garrafa", null)],
    });

    expect(within(item(/^Garrafa/)).getByText("Troca a lanterna pela garrafa térmica")).toBeInTheDocument();
  });

  it("item bloqueado tem aria-disabled, diz o motivo e ignora o clique", async () => {
    const props = renderizar(visao([peca("telescopio", null, "ESPERE_PRIMEIRA_PECA"), peca("manta", null)]));

    const telescopio = item(/^Telescópio/);
    await userEvent.click(telescopio);

    expect(telescopio).toHaveAttribute("aria-disabled", "true");
    expect(telescopio).toHaveTextContent("Espere Bruno colocar a primeira peça.");
    expect(props.aoEscolher).not.toHaveBeenCalled();
  });

  it("cada peça diz onde está ou para onde vai, com o aviso antes das laterais", () => {
    renderizar(visao([peca("telescopio", "C1"), peca("manta", null), peca("radio", null)]));

    const lista = screen.getByRole("region", { name: "Suas peças" });
    expect(
      within(lista)
        .getAllByRole("listitem")
        .map((li) => li.textContent),
    ).toEqual([
      "TelescópioNo terraço: centro, à esquerda",
      "Escolha uma destas para as laterais:",
      "MantaVai em um dos lugares laterais",
      "RádioVai em um dos lugares laterais",
    ]);
  });

  it("clicar num item livre escolhe a peça e marca aria-pressed só na selecionada", async () => {
    const props = renderizar(MONTANDO, { selecionada: "manta" });

    await userEvent.click(item(/^Rádio/));

    expect(props.aoEscolher).toHaveBeenCalledExactlyOnceWith("radio");
    expect(item(/^Manta/)).toHaveAttribute("aria-pressed", "true");
    expect(item(/^Rádio/)).toHaveAttribute("aria-pressed", "false");
  });

  it("a miniatura usa o webp estático do cenário", () => {
    renderizar(MONTANDO);

    const miniatura = item(/^Telescópio/).querySelector("img.miniatura");
    expect(miniatura).toHaveAttribute("src", "/assets/cenarios/terraco/miniaturas/telescopio.webp");
    expect(miniatura).toHaveAttribute("alt", "");
  });

  it("Tirar do terraço só aparece com uma lateral colocada e selecionada", () => {
    renderizar(MONTANDO, { selecionada: "manta" });

    expect(screen.getByRole("button", { name: "Tirar do terraço" })).toBeVisible();
  });

  it("a peça central selecionada não pode ser tirada", () => {
    renderizar(MONTANDO, { selecionada: "telescopio" });

    expect(screen.queryByRole("button", { name: "Tirar do terraço" })).not.toBeInTheDocument();
  });

  it("durante o envio da retirada, o botão diz Enviando… e os itens ficam indisponíveis", async () => {
    const props = renderizar(MONTANDO, { selecionada: "manta", enviando: "retirar" });

    await userEvent.click(screen.getByRole("button", { name: "Enviando…" }));
    await userEvent.click(item(/^Rádio/));

    expect(props.aoRetirar).not.toHaveBeenCalled();
    expect(props.aoEscolher).not.toHaveBeenCalled();
    expect(item(/^Rádio/)).toHaveAttribute("aria-disabled", "true");
  });

  it("itemSinalizadoTemBotaoMover", async () => {
    const comSinal: Visao = {
      ...visao([peca("lanterna", "R2")]),
      sinal: { peca: "lanterna", deAssento: "B", lugar: "R1" },
    };
    const props = renderizar(comSinal);

    await userEvent.click(screen.getByRole("button", { name: "Mover a lanterna: fundo, à direita" }));

    expect(props.aoMoverPara).toHaveBeenCalledExactlyOnceWith("lanterna", "R1");
  });

  it("o próprio sinal não põe o botão Mover no inventário", () => {
    const meuSinal: Visao = {
      ...visao([peca("lanterna", "R2")]),
      sinal: { peca: "banco", deAssento: "A", lugar: "C1" },
    };

    renderizar(meuSinal);

    expect(screen.queryByRole("button", { name: /^Mover/ })).not.toBeInTheDocument();
  });

  it("durante um envio, o botão Mover fica indisponível", async () => {
    const comSinal: Visao = {
      ...visao([peca("lanterna", "R2")]),
      sinal: { peca: "lanterna", deAssento: "B", lugar: "R1" },
    };
    const props = renderizar(comSinal, { enviando: "pronto" });

    const mover = screen.getByRole("button", { name: "Mover a lanterna: fundo, à direita" });
    await userEvent.click(mover);

    expect(mover).toHaveAttribute("aria-disabled", "true");
    expect(props.aoMoverPara).not.toHaveBeenCalled();
  });

  it("cenário mínimo usa os nomes dele", () => {
    const minimo: Visao = {
      ...visao([]),
      pecas: [
        { peca: "pedra", assento: "A", lugar: null, lugaresPermitidos: [], bloqueio: null },
        { peca: "folha", assento: "B", lugar: null },
      ],
    };

    renderComCenario(
      <Inventario visao={minimo} selecionada={null} enviando={null} acoes={acoesEspiadas().acoes} />,
      CENARIO_MINIMO,
    );

    expect(within(item(/^Pedra/)).getByText("Vai em qualquer lugar")).toBeInTheDocument();
  });

  it("na praia usa textos do cenario.textos (Na praia e Tirar da praia)", () => {
    const praia: Visao = {
      ...visao([]),
      pecas: [
        { peca: "cadeira", assento: "A", lugar: "C1", lugaresPermitidos: [], bloqueio: null },
        { peca: "violao", assento: "A", lugar: "L1", lugaresPermitidos: [], bloqueio: null },
        { peca: "fogueira", assento: "B", lugar: null },
      ],
    };

    renderComCenario(
      <Inventario visao={praia} selecionada="violao" enviando={null} acoes={acoesEspiadas().acoes} />,
      cenarioDaPraia(),
    );

    expect(within(item(/^Cadeira/)).getByText("Na praia: centro, à esquerda")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Tirar da praia" })).toBeVisible();
  });
});
