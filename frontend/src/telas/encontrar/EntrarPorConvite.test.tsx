import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { acompanharNavegacao } from "../../rotas/navegacaoNoDocumento";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Conta } from "../../api/estadoDaConta";
import type { DadosDoConvite } from "../../rotas/rotas";
import { EM_VOO, pedidosDe, prepararRespostas, SEM_REDE, type RespostaFalsa } from "../../teste/respostasFalsas";
import { EntrarPorConvite } from "./EntrarPorConvite";

const ATIVA: Conta = { estado: "ATIVA", cadastroConcluido: true, verificada: true };
const PENDENTE: Conta = { estado: "PENDENTE", cadastroConcluido: false, verificada: false };

const ENTRAR = "POST /api/encontros/privados/entrar";
const ASSENTO = "POST /api/encontros/enc-1/assento";

const ENTROU: RespostaFalsa = { status: 200, corpo: { encontroId: "enc-1", cenario: "terraco" } };

function erro(status: number, codigo: string, cabecalhos: Record<string, string> = {}): RespostaFalsa {
  return { status, corpo: { codigo, mensagem: "Mensagem do servidor." }, cabecalhos };
}

/** Abre a tela com o que o loader de /convite entregaria. */
function abrir(
  dados: DadosDoConvite,
  opcoesDoUsuario: Parameters<typeof userEvent.setup>[0] = {},
  chegouNavegando = false,
) {
  const navegarParaPagina = vi.fn<(url: string) => void>();
  const roteador = createMemoryRouter(
    [
      {
        path: "/convite",
        loader: () => dados,
        HydrateFallback: () => null,
        element: <EntrarPorConvite navegarParaPagina={navegarParaPagina} />,
      },
      { path: "/origem", element: <p>Tela anterior</p> },
    ],
    { initialEntries: [chegouNavegando ? "/origem" : "/convite"] },
  );
  acompanharNavegacao(roteador);
  const cliente = new QueryClient({ defaultOptions: { mutations: { retry: false } } });
  render(
    <QueryClientProvider client={cliente}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
  // A chegada por navegação: o teste aguarda antes de conferir o foco.
  const chegada = chegouNavegando ? act(() => roteador.navigate("/convite")) : Promise.resolve();
  return { usuario: userEvent.setup(opcoesDoUsuario), navegarParaPagina, chegada };
}

function botaoEntrar(): HTMLElement {
  return screen.getByRole("button", { name: /Entrar no encontro|Entrando…/ });
}

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("EntrarPorConvite", () => {
  it("chegadaPorNavegacaoLevaOFocoAoTitulo", async () => {
    prepararRespostas({});

    await abrir({ conta: ATIVA, convite: "tok" }, {}, true).chegada;

    expect(await screen.findByRole("heading", { level: 1, name: "Convite para um encontro" })).toHaveFocus();
  });

  it("abrirNaoGastaOConvite", async () => {
    const pedidos = prepararRespostas({ [ENTRAR]: ENTROU });

    abrir({ conta: ATIVA, convite: "tok" });

    expect(await screen.findByText("Alguém chamou você para um encontro privado no Duora.")).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 1, name: "Convite para um encontro" })).toBeInTheDocument();
    expect(botaoEntrar()).toHaveTextContent("Entrar no encontro");
    expect(pedidosDe(pedidos, ENTRAR)).toHaveLength(0);
  });

  it("cliqueDuploEntraUmaVez", async () => {
    const pedidos = prepararRespostas({ [ENTRAR]: EM_VOO });
    const { usuario } = abrir({ conta: ATIVA, convite: "tok" });

    await usuario.dblClick(await screen.findByRole("button", { name: "Entrar no encontro" }));

    expect(botaoEntrar()).toHaveTextContent("Entrando…");
    expect(botaoEntrar()).toHaveAttribute("aria-disabled", "true");
    expect(pedidosDe(pedidos, ENTRAR)).toHaveLength(1);
  });

  it("novaTentativaUsaAMesmaChave", async () => {
    const pedidos = prepararRespostas({ [ENTRAR]: [SEM_REDE, ENTROU], [ASSENTO]: { status: 200 } });
    const { usuario } = abrir({ conta: ATIVA, convite: "tok" });

    await usuario.click(await screen.findByRole("button", { name: "Entrar no encontro" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Não conseguimos entrar agora. Confira a conexão e tente de novo.",
    );
    await usuario.click(botaoEntrar());

    await vi.waitFor(() => {
      expect(pedidosDe(pedidos, ENTRAR)).toHaveLength(2);
    });
    const [primeira, segunda] = pedidosDe(pedidos, ENTRAR).map((pedido) => pedido.cabecalhos["Idempotency-Key"]);
    expect(primeira).toMatch(/^[A-Za-z0-9-]{8,64}$/);
    expect(segunda).toBe(primeira);
  });

  it("entrouPedeAssentoEVaiAoEncontro", async () => {
    const pedidos = prepararRespostas({ [ENTRAR]: ENTROU, [ASSENTO]: { status: 200 } });
    const { usuario, navegarParaPagina } = abrir({ conta: ATIVA, convite: "tok" });

    await usuario.click(await screen.findByRole("button", { name: "Entrar no encontro" }));

    await vi.waitFor(() => {
      expect(navegarParaPagina).toHaveBeenCalledExactlyOnceWith("/encontro");
    });
    expect(pedidos.map((pedido) => pedido.chave)).toEqual([ENTRAR]);
    expect(pedidosDe(pedidos, ENTRAR)[0]?.corpo).toEqual({ convite: "tok" });
  });

  it("conviteInvalidoComTextoExato", async () => {
    prepararRespostas({ [ENTRAR]: erro(404, "CONVITE_INVALIDO") });
    const { usuario } = abrir({ conta: ATIVA, convite: "tok" });

    await usuario.click(await screen.findByRole("button", { name: "Entrar no encontro" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Este convite não vale mais. Peça um novo a quem chamou você.",
    );
  });

  it("capacidadeCheiaEsperaORetryAfter", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    prepararRespostas({ [ENTRAR]: erro(503, "CAPACIDADE_CHEIA", { "Retry-After": "60" }) });
    const { usuario } = abrir({ conta: ATIVA, convite: "tok" }, { advanceTimers: vi.advanceTimersByTime });

    await usuario.click(await screen.findByRole("button", { name: "Entrar no encontro" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Todos os encontros estão ocupados. O convite continua valendo. Tente de novo em 1 minuto.",
    );

    act(() => {
      vi.advanceTimersByTime(59_000);
    });
    expect(botaoEntrar()).toHaveAttribute("aria-disabled", "true");

    act(() => {
      vi.advanceTimersByTime(1_000);
    });
    expect(botaoEntrar()).not.toHaveAttribute("aria-disabled");
  });

  it("anonimoOfereceEntrar", async () => {
    prepararRespostas({});

    abrir({ conta: null, convite: "tok" });

    expect(await screen.findByText("Para entrar no encontro, entre na sua conta.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Entrar" })).toHaveAttribute("href", "/entrar");
    expect(screen.getByText("O convite fica guardado neste aparelho por 1 hora.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Entrar no encontro" })).toBeNull();
  });

  it("pendenteOfereceContinuarCadastro", async () => {
    prepararRespostas({});

    abrir({ conta: PENDENTE, convite: "tok" });

    expect(await screen.findByText("Termine seu cadastro para usar o convite.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Continuar cadastro" })).toHaveAttribute("href", "/cadastro");
  });

  it("semTokenExplica", async () => {
    prepararRespostas({});

    abrir({ conta: ATIVA, convite: null });

    expect(await screen.findByText("Não encontramos o convite nesta página. Abra o link de novo.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Entrar no encontro" })).toBeNull();
  });
});

it("entrada concluída depois da desmontagem não navega", async () => {
  let concluir: (resposta: Response) => void = () => {};
  const pendente = new Promise<Response>((resolve) => {
    concluir = resolve;
  });
  vi.stubGlobal("fetch", () => pendente);
  const { usuario, navegarParaPagina } = abrir({ conta: ATIVA, convite: "tok" });
  await usuario.click(await screen.findByRole("button", { name: "Entrar no encontro" }));
  cleanup();
  await act(async () => {
    concluir(
      new Response(JSON.stringify({ encontroId: "enc-1", cenario: "terraco" }), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    );
    await pendente;
  });
  expect(navegarParaPagina).not.toHaveBeenCalled();
});

it("401 na entrada exige login e impede novos envios", async () => {
  const pedidos = prepararRespostas({ [ENTRAR]: erro(401, "SEM_SESSAO") });
  const { usuario, navegarParaPagina } = abrir({ conta: ATIVA, convite: "tok" });
  await usuario.click(await screen.findByRole("button", { name: "Entrar no encontro" }));
  expect(await screen.findByRole("link", { name: "Entrar de novo" })).toHaveAttribute("href", "/entrar");
  await usuario.click(screen.getByRole("button", { name: "Entrar no encontro" }));
  expect(pedidos.map((pedido) => pedido.chave)).toEqual([ENTRAR]);
  expect(navegarParaPagina).not.toHaveBeenCalled();
});
