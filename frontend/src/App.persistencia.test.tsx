import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { App } from "./App";
import type { Visao } from "./dominio/visao";
import { cenarioDoTerraco } from "./teste/cenarioDoTerraco";
import { pedidosDe, prepararRespostas } from "./teste/respostasFalsas";

vi.mock("./motor3d/metricasCena", () => ({ registrarMetricaCena: () => {} }));

const VISAO: Visao = {
  encontroId: "enc-persistencia",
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

const VISAO_RELIDA: Visao = {
  ...VISAO,
  versao: 8,
  pecas: [{ peca: "telescopio", assento: "A", lugar: "C2", lugaresPermitidos: ["C1"], bloqueio: null }],
  prontos: { voce: true, parceiro: false },
};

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

async function abrirEncontro(): Promise<void> {
  render(<App convite={null} cenario={cenarioDoTerraco()} acesso="conta" />);
  await act(async () => vi.advanceTimersByTimeAsync(1));
}

async function clicar(nome: string): Promise<void> {
  const botao = screen.getByRole("button", { name: nome });
  botao.focus();
  fireEvent.click(botao);
  await act(async () => vi.advanceTimersByTimeAsync(1));
}

it("503 na ação mantém a última visão, anuncia a recusa e só repete por decisão da pessoa", async () => {
  // Task 3, contrato do servidor ainda por implementar: falha ao persistir não publica o retrato.
  const pedidos = prepararRespostas({
    "GET /api/encontro": { status: 200, corpo: VISAO },
    "POST /api/encontro/pronto": [
      { status: 503, corpo: { codigo: "INDISPONIVEL" } },
      { status: 200, corpo: { ...VISAO, versao: 4, prontos: { voce: true, parceiro: false } } },
    ],
  });
  await abrirEncontro();

  await clicar("Pronto para olhar o céu");

  expect(screen.getByRole("status")).toHaveTextContent("O servidor não aceitou o pedido (503). Tente de novo.");
  expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).toHaveFocus();
  expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).not.toHaveAttribute("aria-disabled");
  expect(screen.getByRole("button", { name: "Telescópio de Ana, centro, à esquerda. Você colocou" })).toBeVisible();
  expect(screen.queryByRole("button", { name: "Voltar a ajustar" })).not.toBeInTheDocument();
  expect(screen.queryByRole("heading", { name: "Não foi possível carregar o encontro." })).not.toBeInTheDocument();

  await act(async () => vi.advanceTimersByTimeAsync(8_000));
  expect(pedidosDe(pedidos, "POST /api/encontro/pronto")).toHaveLength(1);
  expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).toBeVisible();
  expect(pedidosDe(pedidos, "GET /api/encontro")).toHaveLength(5);

  await clicar("Pronto para olhar o céu");

  expect(screen.getByRole("button", { name: "Voltar a ajustar" })).toHaveFocus();
  expect(pedidosDe(pedidos, "POST /api/encontro/pronto").map((pedido) => pedido.corpo)).toEqual([
    { versao: 3, pronto: true },
    { versao: 3, pronto: true },
  ]);
  expect(pedidos.every((pedido) => ["GET /api/encontro", "POST /api/encontro/pronto"].includes(pedido.chave))).toBe(
    true,
  );
  expect(screen.queryByRole("textbox", { name: "Seu apelido" })).not.toBeInTheDocument();
});

it("409 com visão relida aplica o estado do servidor e a próxima ação usa sua versão", async () => {
  const pedidos = prepararRespostas({
    "GET /api/encontro": { status: 200, corpo: VISAO },
    "POST /api/encontro/pronto": [
      { status: 409, corpo: { codigo: "VERSAO_OBSOLETA", visao: VISAO_RELIDA } },
      { status: 200, corpo: { ...VISAO_RELIDA, versao: 9, prontos: { voce: false, parceiro: false } } },
    ],
  });
  await abrirEncontro();

  await clicar("Pronto para olhar o céu");

  expect(screen.getByRole("status")).toHaveTextContent("A composição mudou; veja a versão atual.");
  expect(screen.getByRole("button", { name: "Telescópio de Ana, centro, à direita. Você colocou" })).toBeVisible();
  expect(screen.getByRole("button", { name: "Voltar a ajustar" })).toHaveFocus();
  await act(async () => vi.advanceTimersByTimeAsync(100));
  expect(pedidos.map((pedido) => pedido.chave)).toEqual(["GET /api/encontro", "POST /api/encontro/pronto"]);

  await clicar("Voltar a ajustar");

  expect(screen.getByRole("button", { name: "Pronto para olhar o céu" })).toHaveFocus();
  expect(pedidosDe(pedidos, "POST /api/encontro/pronto").map((pedido) => pedido.corpo)).toEqual([
    { versao: 3, pronto: true },
    { versao: 8, pronto: false },
  ]);
  expect(pedidos.map((pedido) => pedido.chave)).toEqual([
    "GET /api/encontro",
    "POST /api/encontro/pronto",
    "POST /api/encontro/pronto",
  ]);
});

it("409 sem visão consulta o encontro autenticado uma vez e não repete a mutação", async () => {
  const pedidos = prepararRespostas({
    "GET /api/encontro": [
      { status: 200, corpo: VISAO },
      { status: 200, corpo: VISAO_RELIDA },
    ],
    "POST /api/encontro/pronto": [
      { status: 409, corpo: { codigo: "VERSAO_OBSOLETA" } },
      { status: 200, corpo: { ...VISAO_RELIDA, versao: 9, prontos: { voce: false, parceiro: false } } },
    ],
  });
  await abrirEncontro();

  await clicar("Pronto para olhar o céu");

  expect(screen.getByRole("button", { name: "Telescópio de Ana, centro, à direita. Você colocou" })).toBeVisible();
  expect(screen.getByRole("button", { name: "Voltar a ajustar" })).toHaveFocus();
  await act(async () => vi.advanceTimersByTimeAsync(100));
  expect(pedidos.map((pedido) => pedido.chave)).toEqual([
    "GET /api/encontro",
    "POST /api/encontro/pronto",
    "GET /api/encontro",
  ]);

  await clicar("Voltar a ajustar");

  expect(pedidosDe(pedidos, "POST /api/encontro/pronto").map((pedido) => pedido.corpo)).toEqual([
    { versao: 3, pronto: true },
    { versao: 8, pronto: false },
  ]);
  expect(pedidosDe(pedidos, "GET /api/encontro")).toHaveLength(2);
});
