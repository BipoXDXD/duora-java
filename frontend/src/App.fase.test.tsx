import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { App } from "./App";
import type { Visao } from "./dominio/visao";
import { cenarioDoTerraco } from "./teste/cenarioDoTerraco";
import { prepararRespostas } from "./teste/respostasFalsas";

vi.mock("./motor3d/metricasCena", () => ({ registrarMetricaCena: () => {} }));

const VISAO: Visao = {
  encontroId: "enc-fase",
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

// É uma resposta HTTP incompatível, não uma nova fase acrescentada ao tipo do jogo.
const FASE_DESCONHECIDA = { ...VISAO, fase: "FASE_FUTURA", versao: 8 };

beforeEach(() => {
  vi.useFakeTimers();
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

async function abrir(): Promise<void> {
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  await act(async () => vi.advanceTimersByTimeAsync(1));
}

function esperarFalhaFechada(): void {
  expect(screen.getByRole("heading", { name: "Não foi possível carregar o encontro." })).toHaveFocus();
  expect(screen.getByRole("button", { name: "Tentar de novo" })).toBeVisible();
  expect(screen.queryByRole("button", { name: "Pronto para olhar o céu" })).not.toBeInTheDocument();
  expect(screen.queryByRole("button", { name: /^Telescópio/ })).not.toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Sair" })).not.toBeInTheDocument();
  expect(screen.queryByRole("textbox", { name: "Seu apelido" })).not.toBeInTheDocument();
}

it.each([200, 503])(
  "fase desconhecida no GET %s não vira montagem e só recupera após nova consulta explícita válida",
  async (status) => {
    const pedidos = prepararRespostas({
      "GET /api/encontro": [
        {
          status,
          corpo: status === 200 ? FASE_DESCONHECIDA : { codigo: "INDISPONIVEL", visao: FASE_DESCONHECIDA },
        },
        { status: 200, corpo: VISAO },
      ],
      "POST /api/encontro/pronto": {
        status: 200,
        corpo: { ...VISAO, versao: 4, prontos: { voce: true, parceiro: false } },
      },
    });
    await abrir();

    esperarFalhaFechada();
    await act(async () => vi.advanceTimersByTimeAsync(30_000));
    expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro"]);

    fireEvent.click(screen.getByRole("button", { name: "Tentar de novo" }));
    await act(async () => vi.advanceTimersByTimeAsync(1));
    expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Telescópio de Ana, centro, à esquerda. Você colocou" })).toBeVisible();
    fireEvent.click(screen.getByRole("button", { name: "Pronto para olhar o céu" }));
    await act(async () => vi.advanceTimersByTimeAsync(1));
    expect(screen.getByRole("button", { name: "Voltar a ajustar" })).toBeVisible();
    expect(pedidos.map((pedido) => pedido.chave)).toEqual([
      "GET /api/encontro",
      "GET /api/encontro",
      "POST /api/encontro/pronto",
    ]);
    expect(pedidos[2]?.corpo).toEqual({ versao: 3, pronto: true });
  },
);

it("fase desconhecida no polling remove os controles da última visão e não continua consultando", async () => {
  const pedidos = prepararRespostas({
    "GET /api/encontro": [
      { status: 200, corpo: VISAO },
      { status: 200, corpo: FASE_DESCONHECIDA },
    ],
  });
  await abrir();
  const prontoAntigo = screen.getByRole("button", { name: "Pronto para olhar o céu" });

  await act(async () => vi.advanceTimersByTimeAsync(2_000));

  esperarFalhaFechada();
  fireEvent.click(prontoAntigo);
  await act(async () => vi.advanceTimersByTimeAsync(30_000));
  expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro", "GET /api/encontro"]);
});

it.each([200, 409])(
  "fase desconhecida na visão da ação %s não é aplicada nem tratada como recusa comum",
  async (status) => {
    const pedidos = prepararRespostas({
      "GET /api/encontro": { status: 200, corpo: VISAO },
      "POST /api/encontro/pronto": {
        status,
        corpo: status === 200 ? FASE_DESCONHECIDA : { codigo: "VERSAO_OBSOLETA", visao: FASE_DESCONHECIDA },
      },
    });
    await abrir();

    fireEvent.click(screen.getByRole("button", { name: "Pronto para olhar o céu" }));
    await act(async () => vi.advanceTimersByTimeAsync(1));

    esperarFalhaFechada();
    await act(async () => vi.advanceTimersByTimeAsync(30_000));
    expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro", "POST /api/encontro/pronto"]);
  },
);
