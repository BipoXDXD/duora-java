import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { acompanharNavegacao } from "../../rotas/navegacaoNoDocumento";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { EstadoNaFila, Movimento } from "../../api/fila";
import type { MeuPerfil, Pendencia } from "../../api/perfil";
import type { DadosDoEncontrar } from "../../rotas/rotas";
import { Encontrar } from "./Encontrar";
import { canalDaConexao } from "../../teste/conexao";

const PERFIL: MeuPerfil = {
  versao: 3,
  apelido: "Lua",
  pronomes: null,
  descricaoPronomes: null,
  intencoes: ["NAMORO"],
  bio: "",
  pausada: false,
  prontoParaFila: true,
  pendencias: [],
  foto: { aprovada: null, pendente: null, recusadaEm: null },
};

const NA_FILA: EstadoNaFila = {
  situacao: "AGUARDANDO_COMPATIVEL",
  desde: "2026-11-28T19:00:00Z",
  posicao: null,
  estimativaMinutos: null,
  encontroId: null,
  cenario: null,
};

const SEM_HORARIOS: Movimento = { esperaTipicaMinutos: null, horasDePico: [] };

interface Cenario {
  pausada?: boolean;
  pendencias?: Pendencia[];
  fila?: EstadoNaFila | null;
  movimento?: Movimento | null;
  /** Chegou por navegação na casca (não pela primeira carga). */
  chegouNavegando?: boolean;
}

function json(status: number, corpo: unknown, cabecalhos: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(corpo), {
    status,
    headers: { "Content-Type": "application/problem+json", ...cabecalhos },
  });
}

/** Troca o fetch: cada POST /api/fila recebe `resposta`; devolve o espião. */
function prepararFetch(resposta: () => Promise<Response>) {
  const espiao = vi.fn<typeof fetch>((entrada, opcoes) =>
    entrada === "/api/fila" && opcoes?.method === "POST"
      ? resposta()
      : Promise.reject(new Error(`pedido inesperado: ${typeof entrada === "string" ? entrada : ""}`)),
  );
  vi.stubGlobal("fetch", espiao);
  return espiao;
}

function renderizar({
  pausada = false,
  pendencias = [],
  fila = null,
  movimento = SEM_HORARIOS,
  chegouNavegando = false,
}: Cenario = {}) {
  const dados: DadosDoEncontrar = {
    perfil: { ...PERFIL, pausada, pendencias, prontoParaFila: !pausada && pendencias.length === 0 },
    fila,
    movimento,
    localizacao: { consentida: false, atualizadaEm: null },
  };
  const cliente = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const roteador = createMemoryRouter(
    [
      { path: "/encontrar", loader: () => dados, element: <Encontrar canalEventos={canalDaConexao().canal} /> },
      { path: "/encontrar/fila", element: <h1>Tela da fila</h1> },
      { path: "/origem", element: <p>Tela anterior</p> },
    ],
    { initialEntries: [chegouNavegando ? "/origem" : "/encontrar"] },
  );
  acompanharNavegacao(roteador);
  render(
    <QueryClientProvider client={cliente}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
  // A chegada por navegação: o teste aguarda antes de conferir o foco.
  const chegada = chegouNavegando ? act(() => roteador.navigate("/encontrar")) : Promise.resolve();
  return { chegada };
}

function botaoEntrar(): Promise<HTMLElement> {
  return screen.findByRole("button", { name: "Entrar na fila" });
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("Encontrar", () => {
  it("chegadaPorNavegacaoLevaOFocoAoTitulo", async () => {
    await renderizar({ chegouNavegando: true }).chegada;

    expect(await screen.findByRole("heading", { level: 1, name: "Encontrar alguém" })).toHaveFocus();
  });

  it("entrarNaFilaNavegaParaAFila", async () => {
    prepararFetch(() => Promise.resolve(json(200, NA_FILA)));
    renderizar();

    await userEvent.click(await botaoEntrar());

    expect(await screen.findByRole("heading", { name: "Tela da fila" })).toBeInTheDocument();
  });

  it("pausadaBloqueiaSoOPublico", async () => {
    renderizar({ pausada: true });

    const botao = await botaoEntrar();

    expect([
      botao.getAttribute("aria-disabled"),
      screen.getByRole("link", { name: "Criar convite" }).getAttribute("href"),
    ]).toEqual(["true", "/encontrar/convite"]);
    expect(botao).toHaveAccessibleDescription(
      "Sua conta está pausada. Volte a aparecer em Meu perfil para entrar na fila. Meu perfil",
    );
  });

  it("pendenciaDeNamoroApontaParaDadosDeNamoro", async () => {
    renderizar({ pendencias: ["DADOS_DE_NAMORO"] });

    expect(await botaoEntrar()).toHaveAccessibleDescription(
      "Preencha os dados de namoro para entrar na fila. Dados de namoro",
    );
    expect(screen.getByRole("link", { name: "Dados de namoro" })).toHaveAttribute("href", "/perfil/namoro");
  });

  it("jaNaFilaMostraVoltar", async () => {
    renderizar({ fila: NA_FILA });

    expect(await screen.findByText("Você já está na fila.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Voltar para a fila" })).toHaveAttribute("href", "/encontrar/fila");
  });

  it("cliqueDuploEntraUmaVez", async () => {
    const espiao = prepararFetch(() => new Promise<Response>(() => {}));
    renderizar();
    const botao = await botaoEntrar();

    fireEvent.click(botao);
    fireEvent.click(botao);
    await screen.findByRole("button", { name: "Entrando…" });

    expect(espiao.mock.calls.filter(([url, opcoes]) => url === "/api/fila" && opcoes?.method === "POST")).toHaveLength(
      1,
    );
  });

  it("jaEmEncontroOfereceVoltar", async () => {
    prepararFetch(() =>
      Promise.resolve(json(409, { codigo: "JA_EM_ENCONTRO", mensagem: "Você já está num encontro." })),
    );
    renderizar();

    await userEvent.click(await botaoEntrar());

    const alerta = await screen.findByRole("alert");
    expect(await screen.findByRole("link", { name: "Voltar ao encontro" })).toHaveAttribute("href", "/");
    expect(alerta).toHaveFocus();
  });

  it("limiteMostraEspera", async () => {
    prepararFetch(() =>
      Promise.resolve(
        json(429, { codigo: "LIMITE_DE_TAXA", mensagem: "Muitas tentativas." }, { "Retry-After": "120" }),
      ),
    );
    renderizar();

    await userEvent.click(await botaoEntrar());

    expect(await screen.findByRole("alert")).toHaveTextContent("Muitas tentativas. Tente de novo em 2 minutos.");
  });

  it("redeCaidaPedeParaConferirAConexao", async () => {
    prepararFetch(() => Promise.reject(new TypeError("Failed to fetch")));
    renderizar();

    await userEvent.click(await botaoEntrar());

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Não conseguimos entrar na fila. Confira a conexão e tente de novo.",
    );
  });

  it("horariosSoComDado", async () => {
    renderizar({ movimento: { esperaTipicaMinutos: 4, horasDePico: [19, 20, 21] } });

    expect(await screen.findByText("Horários com mais gente: 19h, 20h e 21h.")).toBeInTheDocument();
  });

  it("semMovimentoNaoMostraHorarios", async () => {
    renderizar({ movimento: null });

    await botaoEntrar();

    expect(screen.queryByText(/Horários com mais gente/)).toBeNull();
  });

  it("abreConexoesPelaEncontrar", async () => {
    renderizar();
    expect(await screen.findByRole("link", { name: "Minhas conexões" })).toHaveAttribute("href", "/conexoes");
  });

  it("contadorPrincipalExcluiOcultasMesmoSeServidorMisturarSecoes", async () => {
    const resumo = {
      id: "11111111-1111-4111-8111-111111111111",
      apelido: "Lua",
      fotoUrl: null,
      naoLidas: 3,
      ultimaMensagemEm: null,
      ultimaMensagem: null,
      oculta: false,
      avisos: true,
      lembrete: null,
    };
    vi.stubGlobal(
      "fetch",
      vi.fn(() =>
        Promise.resolve(
          json(200, [resumo, { ...resumo, id: "22222222-2222-4222-8222-222222222222", oculta: true, naoLidas: 99 }]),
        ),
      ),
    );
    renderizar();
    expect(await screen.findByRole("link", { name: "Minhas conexões, 3 mensagens não lidas" })).toHaveAttribute(
      "href",
      "/conexoes",
    );
    expect(screen.queryByText("102")).not.toBeInTheDocument();
  });
});
