import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import userEvent from "@testing-library/user-event";
import { StrictMode } from "react";
import type { Visao } from "./dominio/visao";
import { stubarFetch } from "./teste/fetchFalso";
import { App } from "./App";
import { cenarioDoTerraco } from "./teste/cenarioDoTerraco";
import { prepararRespostas } from "./teste/respostasFalsas";

beforeEach(() => {
  vi.stubGlobal("matchMedia", (media: string) => ({
    media,
    matches: false,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
});

afterEach(() => {
  vi.unstubAllGlobals();
  history.replaceState(null, "", "/");
});

it("204 no encontro oferece encontrar pessoas sem criação anônima", async () => {
  const pedidos = prepararRespostas({
    "GET /api/encontro": { status: 204 },
    "GET /api/sala": { status: 204 },
    "GET /api/conta": { status: 204 },
  });
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);

  expect(await screen.findByRole("heading", { name: "Você ainda não está em um encontro." })).toHaveFocus();
  expect(screen.getByRole("link", { name: "Encontrar pessoas" })).toHaveAttribute("href", "/encontrar");
  expect(screen.queryByRole("textbox", { name: "Seu apelido" })).not.toBeInTheDocument();
  expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro"]);
});

it("401 interrompe o encontro sem fallback, novas consultas ou formulário anônimo", async () => {
  vi.useFakeTimers();
  try {
    const pedidos = prepararRespostas({ "GET /api/encontro": { status: 401, corpo: { codigo: "SEM_SESSAO" } } });
    render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
    await act(async () => vi.advanceTimersByTimeAsync(1));
    expect(screen.getByRole("heading", { name: "Sua sessão terminou." })).toHaveFocus();
    expect(screen.getByRole("link", { name: "Entrar de novo" })).toHaveAttribute("href", "/entrar");
    history.replaceState(null, "", "/encontro#convite=antigo");
    window.dispatchEvent(new HashChangeEvent("hashchange"));
    await act(async () => vi.advanceTimersByTimeAsync(30_000));
    expect(screen.getByRole("heading", { name: "Sua sessão terminou." })).toBeVisible();
    expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro"]);
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Tentar de novo" })).not.toBeInTheDocument();
  } finally {
    vi.useRealTimers();
  }
});

it("falha transitória tem recuperação explícita e mantém o transporte autenticado", async () => {
  const pedidos = prepararRespostas({
    "GET /api/encontro": [{ status: 503, corpo: { codigo: "SERVIDOR" } }, { status: 204 }],
  });
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  expect(await screen.findByRole("heading", { name: "Não foi possível carregar o encontro." })).toHaveFocus();
  expect(screen.getByRole("status")).toHaveTextContent("Sem conexão com o servidor.");
  await userEvent.setup().click(screen.getByRole("button", { name: "Tentar de novo" }));
  expect(await screen.findByRole("link", { name: "Encontrar pessoas" })).toBeVisible();
  expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro", "GET /api/encontro"]);
});

const VISAO: Visao = {
  encontroId: "enc-1",
  fase: "MONTANDO",
  versao: 3,
  voce: { assento: "A", nome: "Ana" },
  parceiro: { assento: "B", nome: "Bia", conectado: true },
  convite: null,
  conviteDaSala: "resumo",
  abertura: null,
  ajuste: null,
  sinal: null,
  resultado: null,
  pecas: [{ peca: "telescopio", assento: "A", lugar: "C1", lugaresPermitidos: ["C2"], bloqueio: null }],
  prontos: { voce: false, parceiro: false },
  confirmacao: { podeConfirmar: true, faltam: 0 },
};

it("ações do par usam a sessão da conta e 401 remove os controles", async () => {
  const pedidos = prepararRespostas({
    "GET /api/encontro": { status: 200, corpo: VISAO },
    "POST /api/encontro/pronto": { status: 401, corpo: { codigo: "SEM_SESSAO" } },
  });
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  await userEvent.setup().click(await screen.findByRole("button", { name: "Pronto para olhar o céu" }));
  expect(await screen.findByRole("heading", { name: "Sua sessão terminou." })).toHaveFocus();
  expect(pedidos.find((pedido) => pedido.chave === "POST /api/encontro/pronto")?.corpo).toEqual({
    versao: 3,
    pronto: true,
  });
  expect(screen.queryByRole("button", { name: "Pronto para olhar o céu" })).not.toBeInTheDocument();
  expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
});

it("resposta de ação pendente não restaura o encontro depois de 401 no polling", async () => {
  vi.useFakeTimers();
  try {
    let leitura = 0;
    let concluir: (resposta: Response) => void = () => {};
    const pendente = new Promise<Response>((resolve) => {
      concluir = resolve;
    });
    const fetch = stubarFetch((url, opcoes) => {
      if (opcoes?.method === "POST") return pendente;
      if (url !== "/api/encontro") throw new Error("Consulta inesperada fora do encontro");
      leitura++;
      return Promise.resolve(
        new Response(JSON.stringify(leitura === 1 ? VISAO : { codigo: "SEM_SESSAO" }), {
          status: leitura === 1 ? 200 : 401,
          headers: { "Content-Type": "application/json" },
        }),
      );
    });
    render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
    await act(async () => vi.advanceTimersByTimeAsync(1));
    fireEvent.click(screen.getByRole("button", { name: "Pronto para olhar o céu" }));
    await act(async () => vi.advanceTimersByTimeAsync(2_000));
    expect(screen.getByRole("heading", { name: "Sua sessão terminou." })).toBeVisible();
    await act(async () => {
      concluir(
        new Response(JSON.stringify({ ...VISAO, versao: 4 }), {
          headers: { "Content-Type": "application/json" },
        }),
      );
      await pendente;
    });
    await act(async () => vi.advanceTimersByTimeAsync(30_000));
    expect(screen.getByRole("heading", { name: "Sua sessão terminou." })).toBeVisible();
    expect(screen.queryByRole("button", { name: "Pronto para olhar o céu" })).not.toBeInTheDocument();
    expect(fetch).toHaveBeenCalledTimes(3);
  } finally {
    vi.useRealTimers();
  }
});

it("StrictMode não cria sala nem pede assento ao retomar o encontro", async () => {
  const pedidos = prepararRespostas({ "GET /api/encontro": { status: 204 } });
  render(
    <StrictMode>
      <App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />
    </StrictMode>,
  );
  expect(await screen.findByRole("link", { name: "Encontrar pessoas" })).toBeVisible();
  expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro"]);
});

it.each([204, 401])("saída autenticada %s não volta à criação anônima", async (status) => {
  const pedidos = prepararRespostas({
    "GET /api/encontro": { status: 200, corpo: VISAO },
    "POST /api/encontro/sair": status === 204 ? { status } : { status, corpo: { codigo: "SEM_SESSAO" } },
  });
  const usuario = userEvent.setup();
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  await usuario.click(await screen.findByRole("button", { name: "Sair" }));
  await usuario.click(screen.getByRole("button", { name: "Encerrar para as duas pessoas" }));
  const titulo = status === 204 ? "O encontro terminou." : "Sua sessão terminou.";
  expect(await screen.findByRole("heading", { name: titulo })).toHaveFocus();
  expect(screen.queryByRole("button", { name: "Criar outro terraço" })).not.toBeInTheDocument();
  expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
  expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro", "POST /api/encontro/sair"]);
});
