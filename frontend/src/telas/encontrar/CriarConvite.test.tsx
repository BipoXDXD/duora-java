import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { acompanharNavegacao } from "../../rotas/navegacaoNoDocumento";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { CenarioDoConvite } from "../../api/encontros";
import { pedidosDe, prepararRespostas, type RespostaFalsa } from "../../teste/respostasFalsas";
import { CriarConvite } from "./CriarConvite";

const TERRACO: CenarioDoConvite = { id: "terraco", nome: "Terraço" };
const PRAIA: CenarioDoConvite = { id: "praia", nome: "Praia" };

const CRIAR = "POST /api/encontros/privados";
const CENARIOS = "GET /api/encontros/privados/cenarios";
const ASSENTO = "POST /api/encontros/enc-1/assento";

const CRIADO: RespostaFalsa = { status: 201, corpo: { encontroId: "enc-1", convite: "tok", cenario: "terraco" } };

function erro(status: number, codigo: string, mensagem = "Mensagem do servidor."): RespostaFalsa {
  return { status, corpo: { codigo, mensagem } };
}

/** Abre a tela com a lista de cenários que o loader da rota deixaria no cache. */
function abrir(cenarios: CenarioDoConvite[], chegouNavegando = false) {
  const cliente = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  cliente.setQueryData(["encontros", "cenarios"], cenarios);
  const navegarParaPagina = vi.fn<(url: string) => void>();
  const roteador = createMemoryRouter(
    [
      { path: "/encontrar/convite", element: <CriarConvite navegarParaPagina={navegarParaPagina} /> },
      { path: "/origem", element: <p>Tela anterior</p> },
    ],
    { initialEntries: [chegouNavegando ? "/origem" : "/encontrar/convite"] },
  );
  acompanharNavegacao(roteador);
  render(
    <QueryClientProvider client={cliente}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
  // A chegada por navegação: o teste aguarda antes de conferir o foco.
  const chegada = chegouNavegando ? act(() => roteador.navigate("/encontrar/convite")) : Promise.resolve();
  return { usuario: userEvent.setup(), navegarParaPagina, chegada };
}

function botaoCriar(): HTMLElement {
  return screen.getByRole("button", { name: /Criar convite|Criando…/ });
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("CriarConvite", () => {
  it("chegadaPorNavegacaoLevaOFocoAoTitulo", async () => {
    prepararRespostas({});

    await abrir([TERRACO], true).chegada;

    expect(await screen.findByRole("heading", { level: 1, name: "Criar convite" })).toHaveFocus();
  });

  it("umCenarioSoNaoMostraRadio", async () => {
    prepararRespostas({});

    abrir([TERRACO]);

    expect(await screen.findByRole("heading", { level: 1, name: "Criar convite" })).toBeInTheDocument();
    expect(screen.getByText("Cenário: Terraço.")).toBeInTheDocument();
    expect(screen.queryByRole("radio")).toBeNull();
    expect(screen.queryByRole("group", { name: "Cenário" })).toBeNull();
  });

  it("sortearMandaCenarioNull", async () => {
    const pedidos = prepararRespostas({ [CRIAR]: CRIADO, [ASSENTO]: { status: 200 } });
    const { usuario } = abrir([TERRACO, PRAIA]);

    expect(await screen.findByRole("radio", { name: "Sortear" })).toBeChecked();
    await usuario.click(botaoCriar());

    await vi.waitFor(() => {
      expect(pedidosDe(pedidos, CRIAR)).toHaveLength(1);
    });
    expect(pedidosDe(pedidos, CRIAR)[0]?.corpo).toEqual({ cenario: null });
  });

  it("escolhidoMandaOId", async () => {
    const pedidos = prepararRespostas({ [CRIAR]: CRIADO, [ASSENTO]: { status: 200 } });
    const { usuario } = abrir([TERRACO, PRAIA]);

    await usuario.click(await screen.findByRole("radio", { name: "Praia" }));
    await usuario.click(botaoCriar());

    await vi.waitFor(() => {
      expect(pedidosDe(pedidos, CRIAR)).toHaveLength(1);
    });
    expect(pedidosDe(pedidos, CRIAR)[0]?.corpo).toEqual({ cenario: "praia" });
  });

  it("limiteDeContaNovaComTextoExato", async () => {
    prepararRespostas({ [CRIAR]: erro(429, "LIMITE_DE_CONTA_NOVA") });
    const { usuario } = abrir([TERRACO]);

    await usuario.click(await screen.findByRole("button", { name: "Criar convite" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Contas novas criam até 3 convites por dia. Tente de novo amanhã.",
    );
  });

  it("cenarioInvalidoRecarregaALista", async () => {
    const pedidos = prepararRespostas({
      [CRIAR]: erro(422, "CENARIO_INVALIDO"),
      [CENARIOS]: { status: 200, corpo: { cenarios: [TERRACO] } },
    });
    const { usuario } = abrir([TERRACO, PRAIA]);

    await usuario.click(await screen.findByRole("radio", { name: "Praia" }));
    await usuario.click(botaoCriar());

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Esse cenário não está disponível agora. Escolha outro.",
    );
    expect(await screen.findByText("Cenário: Terraço.")).toBeInTheDocument();
    expect(pedidosDe(pedidos, CENARIOS)).toHaveLength(1);
  });

  it("criadoAbreEncontroAutenticadoSemPedirAssento", async () => {
    const pedidos = prepararRespostas({ [CRIAR]: CRIADO, [ASSENTO]: { status: 200 } });
    const { usuario, navegarParaPagina } = abrir([TERRACO]);

    await usuario.click(await screen.findByRole("button", { name: "Criar convite" }));

    await vi.waitFor(() => {
      expect(navegarParaPagina).toHaveBeenCalledExactlyOnceWith("/encontro");
    });
    expect(pedidos.map((pedido) => pedido.chave)).toEqual([CRIAR]);
  });
});

it("tituloDaAbaCoincideComOTituloDaTela", async () => {
  prepararRespostas({});
  abrir([TERRACO]);
  expect(await screen.findByRole("heading", { level: 1, name: "Criar convite" })).toBeVisible();
  expect(document.title).toBe("Criar convite · Duora");
});

it("criação concluída depois da desmontagem não navega", async () => {
  let concluir: (resposta: Response) => void = () => {};
  const pendente = new Promise<Response>((resolve) => {
    concluir = resolve;
  });
  vi.stubGlobal("fetch", () => pendente);
  const { usuario, navegarParaPagina } = abrir([TERRACO]);
  await usuario.click(await screen.findByRole("button", { name: "Criar convite" }));
  cleanup();
  await act(async () => {
    concluir(
      new Response(JSON.stringify(CRIADO.corpo), {
        status: 201,
        headers: { "Content-Type": "application/json" },
      }),
    );
    await pendente;
  });
  expect(navegarParaPagina).not.toHaveBeenCalled();
});

it("401 na criação exige entrar novamente sem permitir reenvio", async () => {
  const pedidos = prepararRespostas({ [CRIAR]: erro(401, "SEM_SESSAO") });
  const { usuario, navegarParaPagina } = abrir([TERRACO]);
  await usuario.click(await screen.findByRole("button", { name: "Criar convite" }));
  expect(await screen.findByRole("link", { name: "Entrar de novo" })).toHaveAttribute("href", "/entrar");
  await usuario.click(botaoCriar());
  expect(pedidos.map((pedido) => pedido.chave)).toEqual([CRIAR]);
  expect(navegarParaPagina).not.toHaveBeenCalled();
});
