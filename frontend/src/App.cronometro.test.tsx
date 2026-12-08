import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { App } from "./App";
import { cenarioDoTerraco } from "./teste/cenarioDoTerraco";
import { prepararRespostas } from "./teste/respostasFalsas";

vi.mock("./motor3d/metricasCena", () => ({ registrarMetricaCena: () => {} }));

const VISAO = {
  encontroId: "enc-tempo",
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

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(new Date("2026-12-01T15:00:00Z"));
  vi.stubGlobal("matchMedia", (media: string) => ({
    media,
    matches: false,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

it("a conta só mostra o cronômetro após avisoFinal do servidor e anuncia uma vez sem roubar foco", async () => {
  const encontro = {
    id: "enc-tempo",
    terminaEm: "2026-12-01T15:05:00Z",
    avisoFinal: false,
    pedidoDeEncerrar: null,
  };
  prepararRespostas({
    "GET /api/encontro": [
      { status: 200, corpo: { ...VISAO, encontro } },
      { status: 200, corpo: { ...VISAO, encontro: { ...encontro, avisoFinal: true } } },
    ],
  });
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  await act(async () => vi.advanceTimersByTimeAsync(1));
  expect(screen.queryByRole("timer")).not.toBeInTheDocument();
  screen.getByRole("button", { name: "Sair" }).focus();

  await act(async () => vi.advanceTimersByTimeAsync(2_000));

  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 5 min");
  expect(screen.getByRole("status")).toHaveTextContent("Faltam 5 minutos.");
  expect(screen.getByRole("button", { name: "Sair" })).toHaveFocus();
  const anuncio = screen.getByRole("status").firstChild;
  await act(async () => vi.advanceTimersByTimeAsync(60_000));
  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 4 min");
  expect(screen.getByRole("status").firstChild).toBe(anuncio);
  expect(screen.getByRole("button", { name: "Sair" })).toHaveFocus();
});

it("metadados X→ausente→X sem encontroId não repetem o anúncio na conta", async () => {
  const encontro = {
    id: "enc-tempo",
    terminaEm: "2026-12-01T15:05:00Z",
    avisoFinal: true,
    pedidoDeEncerrar: null,
  };
  // A resposta é serializada em JSON: undefined omite o encontroId legado do HTTP.
  const visaoSemEncontroId = { ...VISAO, encontroId: undefined };
  const pedidos = prepararRespostas({
    "GET /api/encontro": [
      { status: 200, corpo: { ...visaoSemEncontroId, encontro } },
      { status: 200, corpo: visaoSemEncontroId },
      { status: 200, corpo: { ...visaoSemEncontroId, encontro } },
    ],
  });
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  const registros: MutationRecord[] = [];
  const observador = new MutationObserver((lista) => registros.push(...lista));
  observador.observe(screen.getByRole("status"), { childList: true, subtree: true, characterData: true });
  const anunciosEfetivos = () => {
    registros.push(...observador.takeRecords());
    return registros.filter(
      (registro) =>
        registro.type === "childList" &&
        Array.from(registro.addedNodes).some((no) => no.textContent === "Faltam 5 minutos."),
    );
  };
  try {
    await act(async () => vi.advanceTimersByTimeAsync(1));
    expect(screen.getByRole("timer")).toHaveTextContent("Faltam 5 min");
    expect(anunciosEfetivos()).toHaveLength(1);

    await act(async () => vi.advanceTimersByTimeAsync(2_000));
    expect(screen.queryByRole("timer")).not.toBeInTheDocument();
    expect(anunciosEfetivos()).toHaveLength(1);

    await act(async () => vi.advanceTimersByTimeAsync(2_000));
    expect(screen.getByRole("timer")).toHaveTextContent("Faltam 5 min");
    expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).toBeVisible();
    expect(pedidos.map((pedido) => pedido.chave)).toEqual([
      "GET /api/encontro",
      "GET /api/encontro",
      "GET /api/encontro",
    ]);
    expect(anunciosEfetivos()).toHaveLength(1);
  } finally {
    observador.disconnect();
  }
});

it("zero no clock local não encerra, navega nem envia ação por conta própria", async () => {
  const pedidos = prepararRespostas({
    "GET /api/encontro": {
      status: 200,
      corpo: {
        ...VISAO,
        encontro: { id: "enc-tempo", terminaEm: "2026-12-01T14:00:00Z", avisoFinal: true, pedidoDeEncerrar: null },
      },
    },
  });
  const caminho = location.href;
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  await act(async () => vi.advanceTimersByTimeAsync(3_000));
  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 0 min");
  expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).toBeVisible();
  expect(screen.queryByRole("heading", { name: "O encontro terminou." })).not.toBeInTheDocument();
  expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro", "GET /api/encontro"]);
  expect(location.href).toBe(caminho);
});

it("401 desmonta o cronômetro e não deixa ticks ou polling reabrirem a conta", async () => {
  const pedidos = prepararRespostas({
    "GET /api/encontro": [
      {
        status: 200,
        corpo: {
          ...VISAO,
          encontro: { id: "enc-tempo", terminaEm: "2026-12-01T15:05:00Z", avisoFinal: true, pedidoDeEncerrar: null },
        },
      },
      { status: 401, corpo: { codigo: "SEM_SESSAO" } },
    ],
  });
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  await act(async () => vi.advanceTimersByTimeAsync(1));
  expect(screen.getByRole("timer")).toBeVisible();

  await act(async () => vi.advanceTimersByTimeAsync(2_000));
  expect(screen.getByRole("heading", { name: "Sua sessão terminou." })).toHaveFocus();
  expect(screen.queryByRole("timer")).not.toBeInTheDocument();
  await act(async () => vi.advanceTimersByTimeAsync(30_000));
  expect(screen.queryByText("Faltam 5 minutos.")).not.toBeInTheDocument();
  expect(pedidos).toHaveLength(2);
});

it("a outra pessoa autenticada no mesmo encontro ganha um escopo de aviso próprio", async () => {
  const encontro = { id: "enc-tempo", terminaEm: "2026-12-01T15:05:00Z", avisoFinal: true, pedidoDeEncerrar: null };
  prepararRespostas({
    "GET /api/encontro": [
      { status: 200, corpo: { ...VISAO, encontro } },
      {
        status: 200,
        corpo: {
          ...VISAO,
          voce: { assento: "B", nome: "Bia" },
          parceiro: { assento: "A", nome: "Ana", conectado: true },
          pecas: [
            ...VISAO.pecas,
            { peca: "banco", assento: "B", lugar: "C2", lugaresPermitidos: ["C1"], bloqueio: null },
          ],
          encontro,
        },
      },
    ],
  });
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  await act(async () => vi.advanceTimersByTimeAsync(1));
  const primeiroAnuncio = screen.getByRole("status").firstChild;

  await act(async () => vi.advanceTimersByTimeAsync(2_000));

  expect(screen.getByRole("status")).toHaveTextContent("Faltam 5 minutos.");
  expect(screen.getByRole("status").firstChild).not.toBe(primeiroAnuncio);
  const segundoAnuncio = screen.getByRole("status").firstChild;
  await act(async () => vi.advanceTimersByTimeAsync(4_000));
  expect(screen.getByRole("status").firstChild).toBe(segundoAnuncio);
});

it("o legado ignora os metadados do encontro sem timer ou anúncio novo", async () => {
  prepararRespostas({
    "GET /api/sala": {
      status: 200,
      corpo: {
        ...VISAO,
        encontro: { id: "enc-tempo", terminaEm: "2026-12-01T15:05:00Z", avisoFinal: true, pedidoDeEncerrar: null },
      },
    },
    "GET /api/conta": { status: 204 },
  });
  render(<App convite={null} cenario={cenarioDoTerraco()} />);
  await act(async () => vi.advanceTimersByTimeAsync(1));
  expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).toBeVisible();
  expect(screen.queryByRole("timer")).not.toBeInTheDocument();
  expect(screen.queryByText("Faltam 5 minutos.")).not.toBeInTheDocument();
});

it.each([undefined, null, 3, "3", "2026-02-30T15:05:00Z"])(
  "terminaEm inválido no HTTP %s não cria conteúdo ou anúncio",
  async (terminaEm) => {
    prepararRespostas({
      "GET /api/encontro": {
        status: 200,
        corpo: { ...VISAO, encontro: { id: "enc-tempo", terminaEm, avisoFinal: true, pedidoDeEncerrar: null } },
      },
    });
    render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
    await act(async () => vi.advanceTimersByTimeAsync(1));
    expect(screen.queryByRole("timer")).not.toBeInTheDocument();
    expect(screen.queryByText("Faltam 5 minutos.")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).toBeVisible();
  },
);
