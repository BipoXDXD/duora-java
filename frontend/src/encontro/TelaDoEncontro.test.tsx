import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { ApiDoCenario } from "../api/cliente";
import * as chatApi from "../api/chat";
import type { MensagemDoEncontro } from "../api/chat";
import type { Visao } from "../dominio/visao";
import type { Canal } from "../eventos/canal";
import type { CenarioFront } from "../cenario/tipos";
import { cenarioDaPraia } from "../teste/cenarioDaPraia";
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

  it("avisoDeSaidaDenunciarLinkAbreDialogoComSpamMarcado", async () => {
    const usuario = userEvent.setup();
    const { canal } = canalFalso();
    const msgComLink: MensagemDoEncontro = {
      id: "msg-link-1",
      seq: 1,
      minha: false,
      tipo: "TEXTO",
      segmentos: [
        { tipo: "TEXTO", texto: "Veja ", url: null, dominio: null },
        { tipo: "LINK", texto: "https://golpe.example/x", url: "https://golpe.example/x", dominio: "golpe.example" },
      ],
      imagem: null,
      criadaEm: "2026-11-22T12:00:00Z",
    };
    vi.mocked(chatApi.listarMensagens).mockResolvedValueOnce([msgComLink]);
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
      if (entrada === "/api/denuncias") {
        return Promise.resolve(
          new Response(JSON.stringify({ registrada: true, id: "den-1" }), {
            status: 201,
            headers: { "Content-Type": "application/json" },
          }),
        );
      }
      return Promise.resolve(new Response(null, { status: 204 }));
    });
    const aoNavegar = vi.fn();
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

    render(<TelaDoEncontro cenario={cenarioDoTerraco()} api={api} canalEventos={canal} aoNavegar={aoNavegar} />);

    await usuario.click(await screen.findByRole("button", { name: "golpe.example" }));
    const aviso = screen.getByRole("dialog", { name: "Você vai sair do Duora" });
    await usuario.click(within(aviso).getByRole("button", { name: "Denunciar link" }));

    const dialogoDenuncia = screen.getByRole("dialog", { name: "Denunciar comportamento" });
    expect(within(dialogoDenuncia).getByRole("radio", { name: "Spam ou golpe" })).toBeChecked();

    await usuario.click(within(dialogoDenuncia).getByRole("button", { name: "Enviar denúncia" }));
    await waitFor(() => {
      expect(aoNavegar).toHaveBeenCalledWith("/encontrar?aviso=denuncia");
    });
    expect(fetchSpy).toHaveBeenCalledWith(
      "/api/denuncias",
      expect.objectContaining({
        body: JSON.stringify({ motivo: "SPAM_OU_GOLPE", contexto: { tipo: "MENSAGEM_ENCONTRO", id: "msg-link-1" } }),
      }),
    );
  });

  it("troca dinamicamente de cenario quando visao.cenario chega como praia", async () => {
    const { canal } = canalFalso();
    const visaoPraia: Visao = {
      ...VISAO,
      cenario: "praia",
      pecas: [
        { peca: "cadeira", assento: "A", lugar: null, lugaresPermitidos: ["C1"] },
        { peca: "fogueira", assento: "B", lugar: null },
      ],
    };
    const api: ApiDoCenario = {
      obterSala: vi.fn().mockResolvedValue({ naoMudou: false, visao: visaoPraia, etag: '"p1"' }),
      moverPeca: vi.fn(),
      sinalizar: vi.fn(),
      marcarPronto: vi.fn(),
      pedirAjuste: vi.fn(),
      recusarAjuste: vi.fn(),
      tocarAbertura: vi.fn(),
      sair: vi.fn(),
    };
    const carregar = vi.fn<(id: string) => Promise<CenarioFront>>(() => Promise.resolve(cenarioDaPraia()));

    render(<TelaDoEncontro cenario={cenarioDoTerraco()} api={api} canalEventos={canal} carregarCenario={carregar} />);

    expect(await screen.findByRole("heading", { name: "Praia" })).toBeInTheDocument();
    expect(carregar).toHaveBeenCalledWith("praia");
    expect(screen.getByRole("button", { name: "Pronto para ver o pôr do sol" })).toBeVisible();
  });

  it("preserva o mesmo no canvas da Cena ao sair de carregando para montando", async () => {
    const { canal } = canalFalso();
    let resolver!: (valor: { naoMudou: false; visao: Visao; etag: string }) => void;
    const promessa = new Promise<{ naoMudou: false; visao: Visao; etag: string }>((resolve) => {
      resolver = resolve;
    });
    const api: ApiDoCenario = {
      obterSala: vi.fn().mockReturnValue(promessa),
      moverPeca: vi.fn(),
      sinalizar: vi.fn(),
      marcarPronto: vi.fn(),
      pedirAjuste: vi.fn(),
      recusarAjuste: vi.fn(),
      tocarAbertura: vi.fn(),
      sair: vi.fn(),
    };

    const { container } = render(<TelaDoEncontro cenario={cenarioDoTerraco()} api={api} canalEventos={canal} />);
    const canvasAntes = container.querySelector("canvas.canvas-3d");
    expect(canvasAntes).not.toBeNull();

    resolver({ naoMudou: false, visao: VISAO, etag: '"e1"' });
    expect(await screen.findByRole("button", { name: "Pronto para olhar o céu" })).toBeVisible();
    const canvasDepois = container.querySelector("canvas.canvas-3d");
    expect(canvasDepois).toBe(canvasAntes);
  });
});
