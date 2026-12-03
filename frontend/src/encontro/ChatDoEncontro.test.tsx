import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { MensagemDoEncontro } from "../api/chat";
import type { Canal } from "../eventos/canal";
import { ChatDoEncontro } from "./ChatDoEncontro";

function canalFalso() {
  const assinantes = new Map<string, Set<(dados: unknown) => void>>();
  const reconexoes = new Set<() => void>();
  const canal: Canal = {
    assinar: (nome, fn) => {
      const conjunto = assinantes.get(nome) ?? new Set();
      conjunto.add(fn as (dados: unknown) => void);
      assinantes.set(nome, conjunto);
      return () => {
        conjunto.delete(fn as (dados: unknown) => void);
      };
    },
    aoReconectar: (fn) => {
      reconexoes.add(fn);
      return () => {
        reconexoes.delete(fn);
      };
    },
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
    reconectar: () => {
      for (const fn of reconexoes) {
        fn();
      }
    },
  };
}

function mensagem(id: string, seq: number, texto: string, minha = false): MensagemDoEncontro {
  return {
    id,
    seq,
    minha,
    tipo: "TEXTO",
    segmentos: [{ tipo: "TEXTO", texto, url: null, dominio: null }],
    imagem: null,
    criadaEm: "2026-11-22T12:00:00Z",
  };
}

function respostaJson(corpo: unknown, status = 200): Response {
  return new Response(JSON.stringify(corpo), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

describe("ChatDoEncontro", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("reconexaoDeduplicaPorId", async () => {
    const falso = canalFalso();
    const msg1 = mensagem("11111111-1111-1111-1111-111111111111", 1, "primeira", true);
    const msg2 = mensagem("22222222-2222-2222-2222-222222222222", 2, "segunda", false);
    const msg3 = mensagem("33333333-3333-3333-3333-333333333333", 3, "terceira", false);

    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValueOnce(respostaJson({ mensagens: [msg1] }))
      .mockResolvedValueOnce(respostaJson({ mensagens: [msg2, msg3] }));

    render(<ChatDoEncontro canalEventos={falso.canal} />);

    await screen.findByText("primeira");

    act(() => {
      falso.emitir("chat.encontro.mensagem", msg2);
    });
    expect(screen.getByText("segunda")).toBeInTheDocument();

    act(() => {
      falso.reconectar();
    });

    await waitFor(() => {
      expect(screen.getByText("terceira")).toBeInTheDocument();
    });

    expect(fetchSpy).toHaveBeenLastCalledWith(
      "/api/encontro/mensagens?depois=2",
      expect.objectContaining({ method: "GET" }),
    );
    expect(screen.getAllByRole("listitem")).toHaveLength(3);
  });

  it("retentativaMantemMesmaChaveDeIdempotenciaEMostraContador", async () => {
    const usuario = userEvent.setup();
    const falso = canalFalso();
    const criada = mensagem("44444444-4444-4444-4444-444444444444", 10, "olá", true);

    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValueOnce(respostaJson({ mensagens: [] }))
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ codigo: "ERRO_INTERNO", mensagem: "Falha momentânea." }), {
          status: 500,
          headers: { "Content-Type": "application/problem+json" },
        }),
      )
      .mockResolvedValueOnce(respostaJson(criada, 201));

    render(<ChatDoEncontro canalEventos={falso.canal} />);
    await screen.findByText("Nenhuma mensagem ainda.");

    const campo = screen.getByLabelText("Mensagem");
    await usuario.type(campo, "olá");
    expect(screen.getByText("3 / 500")).toBeInTheDocument();

    await usuario.click(screen.getByRole("button", { name: "Enviar" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Falha momentânea.");

    await usuario.click(screen.getByRole("button", { name: "Enviar" }));
    await screen.findByText("olá");

    const primeiraRequisicao = fetchSpy.mock.calls[1]?.[1];
    const segundaRequisicao = fetchSpy.mock.calls[2]?.[1];
    const cabecalho1 = (primeiraRequisicao?.headers as Record<string, string>)["Idempotency-Key"];
    const cabecalho2 = (segundaRequisicao?.headers as Record<string, string>)["Idempotency-Key"];
    expect(cabecalho1).toBeTruthy();
    expect(cabecalho2).toBe(cabecalho1);
  });

  it("carregamentoInicialPaginaAteFim", async () => {
    const falso = canalFalso();
    const primeiraPagina = Array.from({ length: 100 }, (_, indice) =>
      mensagem(
        `00000000-0000-0000-0000-${String(indice + 1).padStart(12, "0")}`,
        indice + 1,
        `m-${String(indice + 1)}`,
      ),
    );
    const segundaPagina = [
      mensagem("00000000-0000-0000-0000-000000000101", 101, "m-101"),
      mensagem("00000000-0000-0000-0000-000000000102", 102, "m-102"),
    ];

    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValueOnce(respostaJson({ mensagens: primeiraPagina }))
      .mockResolvedValueOnce(respostaJson({ mensagens: segundaPagina }));

    render(<ChatDoEncontro canalEventos={falso.canal} />);

    await screen.findByText("m-102");
    expect(screen.getAllByRole("listitem")).toHaveLength(102);
    expect(fetchSpy).toHaveBeenNthCalledWith(
      1,
      "/api/encontro/mensagens?depois=0",
      expect.objectContaining({ method: "GET" }),
    );
    expect(fetchSpy).toHaveBeenNthCalledWith(
      2,
      "/api/encontro/mensagens?depois=100",
      expect.objectContaining({ method: "GET" }),
    );
  });

  it("mensagemDeImagemRenderizaBorradaEDenunciarChamaCallback", async () => {
    const usuario = userEvent.setup();
    const falso = canalFalso();
    const aoDenunciarImagem = vi.fn();
    const imagemMsg: MensagemDoEncontro = {
      id: "55555555-5555-4000-8000-555555555555",
      seq: 7,
      minha: false,
      tipo: "IMAGEM",
      segmentos: [],
      imagem: {
        id: "66666666-6666-4000-8000-666666666666",
        urlBorrada: "/api/encontro/imagens/66666666-6666-4000-8000-666666666666/borrada",
        urlNitida: "/api/encontro/imagens/66666666-6666-4000-8000-666666666666/nitida",
        largura: 800,
        altura: 1200,
      },
      criadaEm: "2026-11-22T12:00:00Z",
    };

    vi.spyOn(globalThis, "fetch").mockResolvedValueOnce(respostaJson({ mensagens: [imagemMsg] }));

    render(<ChatDoEncontro canalEventos={falso.canal} aoDenunciarImagem={aoDenunciarImagem} />);

    const img = await screen.findByRole("img");
    expect(img).toHaveAttribute("src", imagemMsg.imagem?.urlBorrada);

    await usuario.click(screen.getByRole("button", { name: "Ver imagem" }));
    expect(img).toHaveAttribute("src", imagemMsg.imagem?.urlNitida);

    await usuario.click(screen.getByRole("button", { name: "Denunciar imagem" }));
    expect(aoDenunciarImagem).toHaveBeenCalledWith("66666666-6666-4000-8000-666666666666");
  });
});
