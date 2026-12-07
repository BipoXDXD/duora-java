import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createRef } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Visao, VisaoAbertura } from "../dominio/visao";
import type { AcoesDaSessao } from "../sessao/sessao";
import type { EstadoDaSessao } from "../sessao/tipos";
import { renderComCenario } from "../teste/comCenario";
import { linkDoConvite, Painel } from "./Painel";
import { stubarFetch } from "../teste/fetchFalso";

const ENCERRADO: EstadoDaSessao = {
  tela: "encerrado",
  titulo: "Você saiu do terraço",
  texto: "O encontro terminou para as duas pessoas.",
  enviando: null,
  cenaVazia: true,
  confirmandoSaida: false,
  somLigado: false,
  momento: "crepusculo",
  ladoTelescopio: null,
};

function acoesFalsas(): AcoesDaSessao {
  return {
    escolherPeca: vi.fn(),
    moverPara: vi.fn(),
    retirar: vi.fn(),
    confirmar: vi.fn(),
    pedirAjuste: vi.fn(),
    recusarAjuste: vi.fn(),
    tocarAbertura: vi.fn(),
    pedirEncerramento: vi.fn(),
    responderEncerramento: vi.fn(),
    encerrar: vi.fn(),
    criarOutro: vi.fn(),
    tentarDeNovo: vi.fn(),
    enviarApelido: vi.fn(),
    limparErroApelido: vi.fn(),
    continuarNoTerraco: vi.fn(),
  };
}

/** Ana na montagem do terraço, com a abertura dada. */
function montagem(abertura: VisaoAbertura | null): EstadoDaSessao {
  const visao: Visao = {
    fase: "MONTANDO",
    versao: 1,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bruno", conectado: true },
    convite: null,
    pecas: [
      { peca: "telescopio", assento: "A", lugar: null, lugaresPermitidos: [], bloqueio: null },
      { peca: "manta", assento: "A", lugar: null, lugaresPermitidos: [], bloqueio: null },
      { peca: "banco", assento: "B", lugar: null },
    ],
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 4 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura,
    conviteDaSala: "resumo-da-sala",
  };
  return {
    ...ENCERRADO,
    tela: "montagem",
    visao,
    selecionada: null,
    sugerindo: null,
    destaques: [],
    instrucao: "",
    cenaVazia: false,
  };
}

function desenharMontagem(abertura: VisaoAbertura | null) {
  return renderComCenario(
    <Painel
      estado={montagem(abertura)}
      refAviso={createRef()}
      acoes={acoesFalsas()}
      aoCopiarConvite={vi.fn()}
      aoAlternarSom={vi.fn()}
    />,
  );
}

// O rodapé da entrada pede o contato ao servidor: o fetch falso responde.
beforeEach(() => {
  stubarFetch();
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("Painel", () => {
  it("montagemSemRodape", () => {
    desenharMontagem({ ativa: false, voceTocou: false, outroTocou: false, acesa: true });

    expect(screen.getByRole("heading", { name: "Suas peças" })).toBeVisible();
    expect(screen.queryByRole("link", { name: "Termos de uso" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Privacidade" })).not.toBeInTheDocument();
  });

  it("entradaComConviteDizRecebeu", () => {
    renderComCenario(
      <Painel
        estado={{ ...ENCERRADO, tela: "entrada", comConvite: true, trocaDeSala: false, erroApelido: "", apelido: "" }}
        refAviso={createRef()}
        acoes={acoesFalsas()}
        aoCopiarConvite={vi.fn()}
        aoAlternarSom={vi.fn()}
      />,
    );

    expect(
      screen.getByText("Você recebeu um convite para montar um terraço a dois. Escolha seu apelido."),
    ).toBeInTheDocument();
  });

  it("naTrocaComUmaAcaoDaSalaEmVooOBotaoDeEntrarDizEnviando", () => {
    renderComCenario(
      <Painel
        estado={{
          ...ENCERRADO,
          tela: "entrada",
          comConvite: true,
          trocaDeSala: true,
          erroApelido: "",
          apelido: "Ana",
          enviando: "pronto",
        }}
        refAviso={createRef()}
        acoes={acoesFalsas()}
        aoCopiarConvite={vi.fn()}
        aoAlternarSom={vi.fn()}
      />,
    );

    expect(screen.getByRole("button", { name: "Enviando…" })).toHaveAttribute("aria-disabled", "true");
    expect(screen.getByLabelText("Seu apelido")).toHaveValue("Ana");
  });

  it("painelEscondeInventarioDuranteAbertura", () => {
    const { container } = desenharMontagem({ ativa: true, voceTocou: false, outroTocou: false, acesa: false });

    expect(screen.getByRole("heading", { name: "Suas peças", hidden: true }).closest("section")).toHaveAttribute(
      "hidden",
    );
    expect(screen.getByRole("heading", { name: "O que falta", hidden: true }).closest("section")).toHaveAttribute(
      "hidden",
    );
    expect(container.querySelector(".acoes")).toHaveAttribute("hidden");
  });

  it("depoisDaAberturaOPainelMostraAsPecas", () => {
    desenharMontagem({ ativa: false, voceTocou: false, outroTocou: false, acesa: true });

    expect(screen.getByRole("heading", { name: "Suas peças" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).toBeVisible();
  });

  it("fora da montagem o botão de som continua na página, oculto e com o estado do som", () => {
    const { container } = renderComCenario(
      <Painel
        estado={ENCERRADO}
        refAviso={createRef()}
        acoes={acoesFalsas()}
        aoCopiarConvite={vi.fn()}
        aoAlternarSom={vi.fn()}
      />,
    );

    const som = container.querySelector("#som");
    expect(som).not.toBeVisible();
    expect(som).toHaveAttribute("aria-pressed", "false");
  });

  it("na conta aciona pedirEncerramento, mostra PedidoDeEncerrar e confirma SairDoEncontro", async () => {
    const base = montagem(null);
    const acoes = acoesFalsas();
    const { rerender } = renderComCenario(
      <Painel
        acesso="conta"
        estado={base}
        refAviso={createRef()}
        acoes={acoes}
        aoCopiarConvite={vi.fn()}
        aoAlternarSom={vi.fn()}
      />,
    );

    const pedir = screen.getByRole("button", { name: "Pedir para encerrar" });
    await userEvent.click(pedir);
    expect(acoes.pedirEncerramento).toHaveBeenCalledOnce();

    rerender(
      <Painel
        acesso="conta"
        estado={{ ...base, enviando: "pedir-encerramento" }}
        refAviso={createRef()}
        acoes={acoes}
        aoCopiarConvite={vi.fn()}
        aoAlternarSom={vi.fn()}
      />,
    );
    expect(screen.getByRole("button", { name: "Enviando…" })).toHaveAttribute("aria-disabled", "true");

    if (base.tela !== "montagem") throw new Error("montagem esperada");
    rerender(
      <Painel
        acesso="conta"
        estado={{
          ...base,
          visao: {
            ...base.visao,
            encontro: { id: "enc-1", terminaEm: null, avisoFinal: false, pedidoDeEncerrar: { deVoce: false } },
          },
        }}
        refAviso={createRef()}
        acoes={acoes}
        aoCopiarConvite={vi.fn()}
        aoAlternarSom={vi.fn()}
      />,
    );
    expect(screen.queryByRole("button", { name: "Pedir para encerrar" })).not.toBeInTheDocument();
    expect(screen.getByText("Bruno quer encerrar o encontro agora.")).toBeVisible();
    await userEvent.click(screen.getByRole("button", { name: "Encerrar" }));
    await userEvent.click(screen.getByRole("button", { name: "Continuar" }));
    expect(acoes.responderEncerramento).toHaveBeenNthCalledWith(1, true);
    expect(acoes.responderEncerramento).toHaveBeenNthCalledWith(2, false);

    await userEvent.click(screen.getByRole("button", { name: "Sair" }));
    await userEvent.click(screen.getByRole("button", { name: "Sair agora" }));
    expect(acoes.encerrar).toHaveBeenCalledOnce();
  });

  it("no legado não exibe Pedir para encerrar nem SairDoEncontro", () => {
    renderComCenario(
      <Painel
        estado={montagem(null)}
        refAviso={createRef()}
        acoes={acoesFalsas()}
        aoCopiarConvite={vi.fn()}
        aoAlternarSom={vi.fn()}
      />,
    );

    expect(screen.queryByRole("button", { name: "Pedir para encerrar" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Sair" })).not.toBeInTheDocument();
  });
});

describe("linkDoConvite", () => {
  it("linkDoConviteAnonimoUsaARaiz", () => {
    expect(linkDoConvite("abc", null, "https://meetduora.com")).toBe("https://meetduora.com/#convite=abc");
  });

  it("linkDoConvitePrivadoUsaConvite", () => {
    expect(linkDoConvite("abc", "enc-1", "https://meetduora.com")).toBe("https://meetduora.com/convite#convite=abc");
  });
});
