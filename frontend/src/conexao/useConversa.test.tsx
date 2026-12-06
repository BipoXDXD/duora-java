import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  ambienteDaConexao,
  canalDaConexao,
  CONEXAO_ID,
  jsonDaConexao,
  mensagemDaConexao,
  urlDoPedido,
} from "../teste/conexao";
import type { Canal, EstadoDaConexao } from "../eventos/canal";
import { useConversa } from "./useConversa";

afterEach(() => {
  vi.restoreAllMocks();
});

describe("useConversa", () => {
  it("getVazioNaoApagaFalhaDePostDoMarco", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    let recuperacoes = 0;
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
      const url = urlDoPedido(entrada);
      if (url.endsWith("/lidas"))
        return Promise.resolve(jsonDaConexao({ codigo: "SERVIDOR", mensagem: "Leitura não confirmada." }, 503));
      if (url.includes("depois=")) {
        recuperacoes += 1;
        return Promise.resolve(jsonDaConexao({ mensagens: [] }));
      }
      return Promise.resolve(jsonDaConexao({ mensagens: [mensagemDaConexao(4)] }));
    });
    const { result } = renderHook(() => useConversa(CONEXAO_ID, eventos.canal), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(result.current.carregando).toBe(false);
    });
    await act(async () => {
      await result.current.marcarLidas(4);
    });
    expect(result.current.erro).toBe("Leitura não confirmada.");

    await act(() => {
      result.current.recuperar();
      return Promise.resolve();
    });

    await waitFor(() => {
      expect(recuperacoes).toBe(1);
    });
    expect(result.current.erro).toBe("Leitura não confirmada.");
  });

  it("recupera250ComGaps", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    const cursores: number[] = [];
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
      const url = new URL(urlDoPedido(entrada), "http://localhost");
      const depois = url.searchParams.get("depois");
      if (depois === null) return Promise.resolve(jsonDaConexao({ mensagens: [] }));
      const cursor = Number(depois);
      cursores.push(cursor);
      const inicio = cursor / 2;
      const quantidade = Math.min(100, 250 - inicio);
      return Promise.resolve(
        jsonDaConexao({
          mensagens: Array.from({ length: quantidade }, (_, i) => mensagemDaConexao((inicio + i + 1) * 2)),
        }),
      );
    });
    const { result } = renderHook(() => useConversa(CONEXAO_ID, eventos.canal), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(result.current.carregando).toBe(false);
    });
    act(() => {
      eventos.reconectar();
    });
    await waitFor(() => {
      expect(result.current.mensagens).toHaveLength(250);
    });
    await waitFor(() => {
      expect(cursores).toEqual([0, 200, 400, 500]);
    });
    expect(result.current.mensagens[0]?.seq).toBe(2);
    expect(result.current.mensagens[249]?.seq).toBe(500);
  });

  it("eventoNaoAvancaCursorConfirmado", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    const cursores: string[] = [];
    let responder: ((resposta: Response) => void) | undefined;
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
      const url = urlDoPedido(entrada);
      if (!url.includes("depois=")) return Promise.resolve(jsonDaConexao({ mensagens: [mensagemDaConexao(2)] }));
      cursores.push(url);
      if (url.endsWith("depois=2"))
        return new Promise<Response>((resolve) => {
          responder = resolve;
        });
      return Promise.resolve(jsonDaConexao({ mensagens: [] }));
    });
    const { result } = renderHook(() => useConversa(CONEXAO_ID, eventos.canal), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(result.current.mensagens).toHaveLength(1);
    });
    act(() => {
      eventos.emitir("chat.conexao.mensagem", { conexaoId: CONEXAO_ID, mensagemId: "referencia", seq: 900 });
    });
    await waitFor(() => {
      expect(responder).toBeDefined();
    });
    act(() => {
      eventos.emitir("chat.conexao.mensagem", { conexaoId: CONEXAO_ID, mensagemId: "referencia", seq: 900 });
    });
    await act(() =>
      Promise.resolve(responder?.(jsonDaConexao({ mensagens: [mensagemDaConexao(4), mensagemDaConexao(6)] }))),
    );
    await waitFor(() => {
      expect(result.current.mensagens.map((m) => m.seq)).toEqual([2, 4, 6]);
    });
    expect(cursores[0]).toBe(`/api/conexoes/${CONEXAO_ID}/mensagens?depois=2`);
    expect(cursores.some((url) => url.endsWith("depois=900"))).toBe(false);
    expect(new Set(result.current.mensagens.map((m) => m.id)).size).toBe(3);
  });

  it("timeoutReutilizaChaveENovaIntencaoRecebeOutra", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    const chaves: string[] = [];
    let tentativas = 0;
    vi.spyOn(globalThis, "fetch").mockImplementation((_entrada, opcoes) => {
      if (opcoes?.method !== "POST") return Promise.resolve(jsonDaConexao({ mensagens: [] }));
      chaves.push(new Headers(opcoes.headers).get("Idempotency-Key") ?? "");
      tentativas += 1;
      if (tentativas === 1) return Promise.reject(new TypeError("timeout"));
      return Promise.resolve(jsonDaConexao(mensagemDaConexao(tentativas, true), 201));
    });
    const { result } = renderHook(() => useConversa(CONEXAO_ID, eventos.canal), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(result.current.carregando).toBe(false);
    });
    await act(async () => {
      await result.current.enviar("Olá");
    });
    expect(result.current.erro).toBeTruthy();
    await act(async () => {
      await result.current.enviar("Olá");
    });
    await act(async () => {
      await result.current.enviar("Olá");
    });
    expect(chaves[0]).not.toBe("");
    expect(chaves[1]).toBe(chaves[0]);
    expect(chaves[2]).not.toBe(chaves[0]);
    expect(result.current.mensagens).toHaveLength(2);
  });

  it("respostaTardiaNaoRestauraConversaRevogada", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    ambiente.cliente.setQueryData(["conexoes", CONEXAO_ID, "perfil"], { fotoUrl: "/api/fotos/privada/nitida" });
    let responder: ((resposta: Response) => void) | undefined;
    let sinal: AbortSignal | null | undefined;
    vi.spyOn(globalThis, "fetch").mockImplementation((_entrada, opcoes) => {
      sinal = opcoes?.signal;
      return new Promise<Response>((resolve) => {
        responder = resolve;
      });
    });
    const { result } = renderHook(() => useConversa(CONEXAO_ID, eventos.canal), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(responder).toBeDefined();
    });
    act(() => {
      eventos.emitir("conexao.desfeita", { conexaoId: CONEXAO_ID });
    });
    await waitFor(() => {
      expect(result.current.indisponivel).toBe(true);
    });
    await act(() => Promise.resolve(responder?.(jsonDaConexao({ mensagens: [mensagemDaConexao(20)] }))));
    expect(sinal?.aborted).toBe(true);
    expect(result.current.mensagens).toEqual([]);
    expect(ambiente.cliente.getQueryData(["conexoes", CONEXAO_ID, "perfil"])).toBeUndefined();
    expect(ambiente.cliente.getQueryData(["conexoes", CONEXAO_ID, "mensagens"])).toBeUndefined();
  });

  it("historicoDecrescenteExibeCrescenteEAnterioresNaoRegridemRecuperacao", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    const urls: string[] = [];
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
      const url = urlDoPedido(entrada);
      urls.push(url);
      return Promise.resolve(
        jsonDaConexao({
          mensagens: url.includes("antes=")
            ? [mensagemDaConexao(10), mensagemDaConexao(3)]
            : url.includes("depois=")
              ? []
              : Array.from({ length: 30 }, (_, i) => mensagemDaConexao(78 - i * 2)),
        }),
      );
    });
    const { result } = renderHook(() => useConversa(CONEXAO_ID, eventos.canal), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(result.current.mensagens).toHaveLength(30);
    });
    expect(result.current.mensagens[0]?.seq).toBe(20);
    expect(result.current.mensagens[29]?.seq).toBe(78);
    await act(async () => {
      await result.current.carregarAnteriores();
    });
    expect(result.current.mensagens).toHaveLength(32);
    expect(result.current.mensagens.slice(0, 3).map((m) => m.seq)).toEqual([3, 10, 20]);
    act(() => {
      eventos.reconectar();
    });
    await waitFor(() => {
      expect(urls).toContain(`/api/conexoes/${CONEXAO_ID}/mensagens?depois=78`);
    });
  });

  it("respostaDoEnvioNaoSaltaMensagensAindaNaoRecuperadas", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    const cursores: string[] = [];
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada, opcoes) => {
      const url = urlDoPedido(entrada);
      if (opcoes?.method === "POST") return Promise.resolve(jsonDaConexao(mensagemDaConexao(20, true), 201));
      if (!url.includes("depois=")) return Promise.resolve(jsonDaConexao({ mensagens: [mensagemDaConexao(2)] }));
      cursores.push(url);
      return Promise.resolve(
        jsonDaConexao({
          mensagens: url.endsWith("depois=2") ? [mensagemDaConexao(10), mensagemDaConexao(20, true)] : [],
        }),
      );
    });
    const { result } = renderHook(() => useConversa(CONEXAO_ID, eventos.canal), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(result.current.carregando).toBe(false);
    });
    await act(async () => {
      await result.current.enviar("Olá");
    });
    act(() => {
      eventos.reconectar();
    });
    await waitFor(() => {
      expect(result.current.mensagens.map((m) => m.seq)).toEqual([2, 10, 20]);
    });
    expect(cursores[0]).toBe(`/api/conexoes/${CONEXAO_ID}/mensagens?depois=2`);
  });

  it("eventoDuranteHistoricoInicialNaoSePerde", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    let responderInicial: ((resposta: Response) => void) | undefined;
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
      const url = urlDoPedido(entrada);
      if (!url.includes("depois="))
        return new Promise<Response>((resolve) => {
          responderInicial = resolve;
        });
      return Promise.resolve(jsonDaConexao({ mensagens: url.endsWith("depois=2") ? [mensagemDaConexao(4)] : [] }));
    });
    const { result } = renderHook(() => useConversa(CONEXAO_ID, eventos.canal), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(responderInicial).toBeDefined();
    });
    act(() => {
      eventos.emitir("chat.conexao.mensagem", { conexaoId: CONEXAO_ID, mensagemId: "referencia", seq: 4 });
    });
    await act(() => Promise.resolve(responderInicial?.(jsonDaConexao({ mensagens: [mensagemDaConexao(2)] }))));
    await waitFor(() => {
      expect(result.current.mensagens.map((m) => m.seq)).toEqual([2, 4]);
    });
  });

  it("limpezaDaSessaoAbortaHistoricoEmVoo", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    let responder: ((resposta: Response) => void) | undefined;
    let sinal: AbortSignal | null | undefined;
    vi.spyOn(globalThis, "fetch").mockImplementation((_entrada, opcoes) => {
      sinal = opcoes?.signal;
      return new Promise<Response>((resolve) => {
        responder = resolve;
      });
    });
    renderHook(() => useConversa(CONEXAO_ID, eventos.canal), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(responder).toBeDefined();
    });
    act(() => {
      ambiente.cliente.removeQueries({ queryKey: ["conexoes"] });
    });
    await act(() => Promise.resolve(responder?.(jsonDaConexao({ mensagens: [mensagemDaConexao(2)] }))));
    expect(sinal?.aborted).toBe(true);
    expect(ambiente.cliente.getQueryData(["conexoes", CONEXAO_ID, "mensagens"])).toBeUndefined();
  });

  it("recuperaMensagensPerdidasNaPrimeiraAberturaDoCanal", async () => {
    const ambiente = ambienteDaConexao();
    const base = canalDaConexao();
    const ouvintesEstado = new Set<() => void>();
    let estadoAtual: EstadoDaConexao = "conectando";
    const eventosDeAbertura: Canal = {
      ...base.canal,
      estado: () => estadoAtual,
      aoMudarEstado: (fn) => {
        ouvintesEstado.add(fn);
        return () => {
          ouvintesEstado.delete(fn);
        };
      },
    };
    const emitirEstado = (novo: EstadoDaConexao) => {
      estadoAtual = novo;
      for (const fn of ouvintesEstado) fn();
    };
    const chamadasDepois: string[] = [];
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
      const url = urlDoPedido(entrada);
      if (!url.includes("depois=")) {
        return Promise.resolve(jsonDaConexao({ mensagens: [] }));
      }
      chamadasDepois.push(url);
      return Promise.resolve(
        jsonDaConexao({
          mensagens: chamadasDepois.length === 1 ? [mensagemDaConexao(2)] : [],
        }),
      );
    });
    const { result } = renderHook(() => useConversa(CONEXAO_ID, eventosDeAbertura), { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(result.current.carregando).toBe(false);
    });
    expect(result.current.mensagens).toHaveLength(0);
    expect(chamadasDepois).toHaveLength(0);

    act(() => {
      emitirEstado("conectado");
    });
    await waitFor(() => {
      expect(result.current.mensagens.map((m) => m.seq)).toEqual([2]);
    });
    expect(chamadasDepois).toEqual([
      `/api/conexoes/${CONEXAO_ID}/mensagens?depois=0`,
      `/api/conexoes/${CONEXAO_ID}/mensagens?depois=2`,
    ]);

    // Nova notificação de estado "conectado" sem desconexão não duplica GET adicional.
    act(() => {
      emitirEstado("conectado");
    });
    await Promise.resolve();
    expect(chamadasDepois).toHaveLength(2);
  });
});
