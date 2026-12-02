import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { ApiDoCenario } from "../api/cliente";
import type { MensagemDoEncontro } from "../api/chat";
import type { Visao } from "../dominio/visao";
import type { Canal } from "../eventos/canal";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { TelaDoEncontro } from "./TelaDoEncontro";

vi.mock("../api/chat", async () => {
  const real = await vi.importActual<typeof import("../api/chat")>("../api/chat");
  return { ...real, listarMensagens: vi.fn().mockResolvedValue([]) };
});

function canalFalso() {
  const assinantes = new Map<string, Set<(dados: unknown) => void>>();
  const canal: Canal = {
    assinar: (nome, fn) => {
      const conjunto = assinantes.get(nome) ?? new Set();
      conjunto.add(fn as (dados: unknown) => void);
      assinantes.set(nome, conjunto);
      return () => {
        conjunto.delete(fn as (dados: unknown) => void);
      };
    },
    aoReconectar: () => () => undefined,
    aoMudarEstado: () => () => undefined,
    estado: () => "conectado",
    retomar: () => undefined,
  };
  return {
    canal,
    emitir: (nome: string, dados: unknown) => {
      for (const fn of assinantes.get(nome) ?? []) {
        fn(dados);
      }
    },
  };
}

const VISAO: Visao = {
  encontroId: "enc-1",
  fase: "MONTANDO",
  versao: 1,
  voce: { assento: "A", nome: "Ana" },
  parceiro: { assento: "B", nome: "Bia", conectado: true, fotoBorradaUrl: null },
  convite: null,
  pecas: [
    { peca: "telescopio", assento: "A", lugar: null, lugaresPermitidos: ["C1"] },
    { peca: "banco", assento: "B", lugar: null },
  ],
  prontos: { voce: false, parceiro: false },
  confirmacao: { podeConfirmar: false, faltam: 2 },
  sinal: null,
  resultado: null,
  ajuste: null,
  abertura: null,
  conviteDaSala: "hash-sala",
  encontro: { id: "enc-1", terminaEm: null, avisoFinal: false, pedidoDeEncerrar: null },
  imagens: { voce: false, parceiro: false, habilitadas: false },
};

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
  vi.clearAllMocks();
});

describe("TelaDoEncontro", () => {
  it("acoesEVozSempreVisiveisNoCelular", async () => {
    const usuario = userEvent.setup();
    const { canal, emitir } = canalFalso();
    const api: ApiDoCenario = {
      obterSala: vi.fn().mockResolvedValue({ naoMudou: false, visao: VISAO, etag: '"e1"' }),
      moverPeca: vi.fn(),
      sinalizar: vi.fn(),
      marcarPronto: vi.fn(),
      pedirAjuste: vi.fn(),
      recusarAjuste: vi.fn(),
      tocarAbertura: vi.fn(),
      sair: vi.fn(),
    };

    render(<TelaDoEncontro cenario={cenarioDoTerraco()} api={api} canalEventos={canal} />);

    expect(await screen.findByRole("button", { name: "Sair" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Denunciar" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Bloquear" })).toBeVisible();

    const msg: MensagemDoEncontro = {
      id: "msg-1",
      seq: 1,
      minha: false,
      tipo: "TEXTO",
      segmentos: [{ tipo: "TEXTO", texto: "oi", url: null, dominio: null }],
      imagem: null,
      criadaEm: "2026-11-22T12:00:00Z",
    };

    act(() => {
      emitir("chat.encontro.mensagem", msg);
    });
    const abaConversa = screen.getByRole("tab", { name: "Conversa (1)" });
    await usuario.click(abaConversa);
    expect(screen.getByRole("tab", { name: "Conversa" })).toHaveAttribute("aria-selected", "true");
    expect(screen.getByRole("button", { name: "Sair" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Denunciar" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Bloquear" })).toBeVisible();
  });

  it("anunciaNoNovoAvisoAposSairDeCarregando", async () => {
    const { canal, emitir } = canalFalso();
    let resolverSala!: (valor: Awaited<ReturnType<ApiDoCenario["obterSala"]>>) => void;
    const api: ApiDoCenario = {
      obterSala: vi.fn<ApiDoCenario["obterSala"]>(
        () =>
          new Promise((resolve) => {
            resolverSala = resolve;
          }),
      ),
      moverPeca: vi.fn(),
      sinalizar: vi.fn(),
      marcarPronto: vi.fn(),
      pedirAjuste: vi.fn(),
      recusarAjuste: vi.fn(),
      tocarAbertura: vi.fn(),
      sair: vi.fn(),
    };

    const { container } = render(<TelaDoEncontro cenario={cenarioDoTerraco()} api={api} canalEventos={canal} />);
    expect(screen.getByText("Procurando seu terraço…")).toBeVisible();
    const avisoInicial = container.querySelector("#aviso");
    expect(avisoInicial).not.toBeNull();

    await act(async () => {
      resolverSala({ naoMudou: false, visao: VISAO, etag: '"e1"' });
      await Promise.resolve();
    });

    expect(await screen.findByRole("button", { name: "Sair" })).toBeVisible();
    const avisoDaMontagem = container.querySelector("#aviso");
    expect(avisoDaMontagem).not.toBeNull();
    expect(avisoDaMontagem).not.toBe(avisoInicial);

    act(() => {
      emitir("encontro.estado", {
        ...VISAO,
        versao: 2,
        pecas: [
          { peca: "telescopio", assento: "A", lugar: null, lugaresPermitidos: ["C1"] },
          { peca: "banco", assento: "B", lugar: "C2" },
        ],
      });
    });

    expect(avisoDaMontagem).toHaveTextContent("Bia colocou o banco: centro, à direita.");
  });

  it("desligaBotaoDeSomAoEncerrar", async () => {
    const usuario = userEvent.setup();
    const { canal } = canalFalso();
    const api: ApiDoCenario = {
      obterSala: vi.fn().mockResolvedValue({ naoMudou: false, visao: VISAO, etag: '"e1"' }),
      moverPeca: vi.fn(),
      sinalizar: vi.fn(),
      marcarPronto: vi.fn(),
      pedirAjuste: vi.fn(),
      recusarAjuste: vi.fn(),
      tocarAbertura: vi.fn(),
      sair: vi.fn().mockResolvedValue(undefined),
    };

    const { container } = render(<TelaDoEncontro cenario={cenarioDoTerraco()} api={api} canalEventos={canal} />);

    expect(await screen.findByRole("button", { name: "Sair" })).toBeVisible();
    const botaoSom = screen.getByRole("button", { name: /Som/i });
    await usuario.click(botaoSom);
    expect(botaoSom).toHaveAttribute("aria-pressed", "true");

    await usuario.click(screen.getByRole("button", { name: "Sair" }));
    await usuario.click(screen.getByRole("button", { name: "Sair agora" }));

    expect(await screen.findByRole("heading", { name: "O encontro terminou." })).toBeVisible();
    const somEncerrado = container.querySelector("#som");
    expect(somEncerrado).toHaveAttribute("aria-pressed", "false");
    expect(somEncerrado).toHaveAttribute("hidden");
  });
});
