import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { criarCanal, type Canal, type FonteDeEventos } from "../eventos/canal";
import { clienteDoDocumento } from "../eventos/clienteDoDocumento";
import { urlDoPedido } from "../teste/conexao";
import { useChamadaDeVoz } from "./useChamadaDeVoz";
import type { VisaoDaChamada } from "./tipos";

const CHAMADA_ID = "11111111-1111-4111-8111-111111111111";
const CONEXAO_ID = "22222222-2222-4222-8222-222222222222";
const CONTEXTO = { tipo: "CONEXAO", id: CONEXAO_ID } as const;

function visao(extra: Partial<VisaoDaChamada> = {}): VisaoDaChamada {
  return {
    chamadaId: CHAMADA_ID,
    contexto: CONTEXTO,
    estado: "ATIVA",
    educado: false,
    versao: 1,
    negociacao: 1,
    toqueAte: null,
    participacao: "PROPRIA",
    meuMicrofone: false,
    microfoneDoOutro: false,
    ...extra,
  };
}

function criarCanalFalso() {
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

function json(dados: unknown, status = 200): Response {
  return new Response(JSON.stringify(dados), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

class TrackFalsa {
  readonly kind = "audio";
  readonly id = "local-track";
  enabled = true;
  readyState: MediaStreamTrackState = "live";
  readonly stop = vi.fn(() => {
    this.readyState = "ended";
  });
}

class MediaStreamFalso {
  private readonly tracks: TrackFalsa[];
  constructor(tracks: TrackFalsa[] = []) {
    this.tracks = [...tracks];
  }
  getTracks() {
    return [...this.tracks];
  }
  getAudioTracks() {
    return [...this.tracks];
  }
  addTrack(t: TrackFalsa) {
    this.tracks.push(t);
  }
}

const pcsCriadas: PeerFalsa[] = [];

class PeerFalsa {
  signalingState: RTCSignalingState = "stable";
  connectionState: RTCPeerConnectionState = "new";
  iceConnectionState: RTCIceConnectionState = "new";
  localDescription: RTCSessionDescriptionInit | null = null;
  ontrack: ((ev: RTCTrackEvent) => void) | null = null;
  onicecandidate: ((ev: RTCPeerConnectionIceEvent) => void) | null = null;
  onnegotiationneeded: (() => void) | null = null;
  onconnectionstatechange: (() => void) | null = null;
  oniceconnectionstatechange: (() => void) | null = null;
  readonly sender = {
    track: null as TrackFalsa | null,
    replaceTrack: vi.fn((track: MediaStreamTrack | null) => {
      this.sender.track = track as unknown as TrackFalsa | null;
      return Promise.resolve();
    }),
  };
  readonly addTransceiver = vi.fn(() => ({ sender: this.sender }));
  readonly setLocalDescription = vi.fn(() => {
    this.localDescription = { type: "offer", sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n" };
    this.signalingState = "have-local-offer";
    return Promise.resolve();
  });
  readonly setRemoteDescription = vi.fn(() => Promise.resolve());
  readonly addIceCandidate = vi.fn(() => Promise.resolve());
  readonly close = vi.fn(() => {
    this.connectionState = "closed";
  });
  constructor() {
    pcsCriadas.push(this);
  }
}

beforeEach(() => {
  vi.useFakeTimers();
  pcsCriadas.length = 0;
  vi.stubGlobal("MediaStream", MediaStreamFalso);
  vi.stubGlobal("RTCPeerConnection", PeerFalsa);
  vi.stubGlobal(
    "Audio",
    class {
      autoplay = false;
      muted = false;
      srcObject: MediaStream | null = null;
      play = vi.fn(() => Promise.resolve());
      pause = vi.fn();
    },
  );
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("useChamadaDeVoz", () => {
  it("donoSubstituidoFechaTracks", async () => {
    const { canal, emitir, reconectar } = criarCanalFalso();
    const trackLocal = new TrackFalsa();
    const getUserMedia = vi.fn(() => Promise.resolve(new MediaStreamFalso([trackLocal])));
    vi.stubGlobal("navigator", { mediaDevices: { getUserMedia } });

    let atual = visao({ negociacao: 1 });
    const fetchMock = vi.fn<typeof fetch>((url, opcoes) => {
      const caminho = urlDoPedido(url);
      if (caminho.startsWith("/api/voz/chamadas/atual")) return Promise.resolve(new Response(null, { status: 404 }));
      if (caminho === "/api/voz/chamadas" && opcoes?.method === "POST") return Promise.resolve(json(atual, 201));
      if (caminho.endsWith("/credenciais")) {
        return Promise.resolve(
          json({
            iceServers: [{ urls: ["turn:localhost:3478"], username: "u", credential: "c" }],
            ttlSegundos: 600,
            somenteRelay: false,
          }),
        );
      }
      if (caminho.endsWith("/microfone") || caminho.endsWith("/sinal")) {
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      if (caminho.startsWith(`/api/voz/chamadas/${CHAMADA_ID}?`)) return Promise.resolve(json(atual));
      return Promise.reject(new Error(`Fetch inesperado: ${caminho}`));
    });
    vi.stubGlobal("fetch", fetchMock);

    const { result } = renderHook(() => useChamadaDeVoz(CONTEXTO, { canalEventos: canal }));

    await act(async () => {
      await result.current.iniciar();
    });
    await vi.waitFor(() => {
      expect(pcsCriadas).toHaveLength(1);
    });

    await act(async () => {
      await result.current.ligarMicrofone();
    });
    expect(result.current.meuMicrofoneLigado).toBe(true);

    atual = visao({ versao: 2, negociacao: 2, participacao: "OUTRO_APARELHO", meuMicrofone: false });
    await act(async () => {
      emitir("voz.chamada", { chamadaId: CHAMADA_ID, versao: 2 });
      await Promise.resolve();
      await Promise.resolve();
    });

    expect(trackLocal.stop).toHaveBeenCalledOnce();
    expect(pcsCriadas[0]?.close).toHaveBeenCalledOnce();
    expect(result.current.meuMicrofoneLigado).toBe(false);
    expect(result.current.visao?.participacao).toBe("OUTRO_APARELHO");

    await act(async () => {
      reconectar();
      await Promise.resolve();
    });
    expect(fetchMock.mock.calls.some(([url]) => urlDoPedido(url).endsWith("/retomar"))).toBe(false);
    expect(getUserMedia).toHaveBeenCalledTimes(1);
  });

  it("timeoutLimitaQuatroTentativasTotais", async () => {
    const { canal } = criarCanalFalso();
    const trackLocal = new TrackFalsa();
    const getUserMedia = vi.fn(() => Promise.resolve(new MediaStreamFalso([trackLocal])));
    vi.stubGlobal("navigator", { mediaDevices: { getUserMedia } });

    let negociacao = 1;
    let credencialSeq = 0;
    const retomarPedidos: boolean[] = [];

    const fetchMock = vi.fn<typeof fetch>((url, opcoes) => {
      const caminho = urlDoPedido(url);
      if (caminho.startsWith("/api/voz/chamadas/atual")) return Promise.resolve(new Response(null, { status: 404 }));
      if (caminho === "/api/voz/chamadas" && opcoes?.method === "POST") {
        return Promise.resolve(json(visao({ negociacao }), 201));
      }
      if (caminho.endsWith("/retomar")) {
        const bruto = typeof opcoes?.body === "string" ? opcoes.body : "{}";
        const corpo = JSON.parse(bruto) as { substituir: boolean };
        retomarPedidos.push(corpo.substituir);
        negociacao += 1;
        return Promise.resolve(json(visao({ versao: negociacao, negociacao, meuMicrofone: false })));
      }
      if (caminho.endsWith("/credenciais")) {
        credencialSeq += 1;
        return Promise.resolve(
          json({
            iceServers: [{ urls: ["turn:localhost:3478"], username: `u-${String(credencialSeq)}`, credential: "c" }],
            ttlSegundos: 600,
            somenteRelay: false,
          }),
        );
      }
      if (caminho.endsWith("/batimento")) return Promise.resolve(json(visao({ negociacao })));
      if (caminho.endsWith("/sinal") || caminho.endsWith("/microfone")) {
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      return Promise.reject(new Error(`Fetch inesperado: ${caminho}`));
    });
    vi.stubGlobal("fetch", fetchMock);

    const { result } = renderHook(() => useChamadaDeVoz(CONTEXTO, { canalEventos: canal, aleatorio: () => 0.5 }));

    await act(async () => {
      await result.current.iniciar();
    });
    expect(pcsCriadas).toHaveLength(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(15_000);
    });
    expect(pcsCriadas[0]?.close).toHaveBeenCalledOnce();
    expect(pcsCriadas).toHaveLength(1);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(999);
    });
    expect(pcsCriadas).toHaveLength(1);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });
    expect(pcsCriadas).toHaveLength(2);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(15_000);
      await vi.advanceTimersByTimeAsync(1_999);
    });
    expect(pcsCriadas).toHaveLength(2);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });
    expect(pcsCriadas).toHaveLength(3);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(15_000);
      await vi.advanceTimersByTimeAsync(3_999);
    });
    expect(pcsCriadas).toHaveLength(3);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });
    expect(pcsCriadas).toHaveLength(4);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(15_000);
      await vi.advanceTimersByTimeAsync(30_000);
    });
    expect(pcsCriadas).toHaveLength(4);
    expect(pcsCriadas[3]?.close).toHaveBeenCalledOnce();
    expect(retomarPedidos).toEqual([false, false, false]);
    expect(credencialSeq).toBe(4);
    expect(getUserMedia).not.toHaveBeenCalled();
    expect(result.current.erro).toBe("Não deu para conectar a voz.");
  });

  it("sinalObsoletoEhIgnorado", async () => {
    const { canal, emitir } = criarCanalFalso();
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>((url, opcoes) => {
        const caminho = urlDoPedido(url);
        if (caminho.startsWith("/api/voz/chamadas/atual")) return Promise.resolve(new Response(null, { status: 404 }));
        if (caminho === "/api/voz/chamadas" && opcoes?.method === "POST") {
          return Promise.resolve(json(visao({ negociacao: 3 }), 201));
        }
        if (caminho.endsWith("/credenciais")) {
          return Promise.resolve(
            json({
              iceServers: [{ urls: ["turn:localhost:3478"], username: "u", credential: "c" }],
              ttlSegundos: 600,
              somenteRelay: false,
            }),
          );
        }
        return Promise.resolve(new Response(null, { status: 204 }));
      }),
    );

    const { result } = renderHook(() => useChamadaDeVoz(CONTEXTO, { canalEventos: canal }));
    await act(async () => {
      await result.current.iniciar();
    });
    expect(pcsCriadas).toHaveLength(1);

    await act(async () => {
      emitir("voz.sinal", {
        chamadaId: CHAMADA_ID,
        negociacao: 2,
        descricao: { type: "offer", sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n" },
      });
      await Promise.resolve();
    });
    expect(pcsCriadas[0]?.setRemoteDescription).not.toHaveBeenCalled();

    await act(async () => {
      emitir("voz.sinal", {
        chamadaId: CHAMADA_ID,
        negociacao: 3,
        descricao: { type: "offer", sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n" },
      });
      await Promise.resolve();
    });
    expect(pcsCriadas[0]?.setRemoteDescription).toHaveBeenCalledOnce();
  });

  it("micDuranteBackoffParaCapturaESemRecapturaAutomatica", async () => {
    const { canal } = criarCanalFalso();
    const trackLocal = new TrackFalsa();
    const getUserMedia = vi.fn(() => Promise.resolve(new MediaStreamFalso([trackLocal])));
    vi.stubGlobal("navigator", { mediaDevices: { getUserMedia } });

    let negociacao = 1;
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>((url, opcoes) => {
        const caminho = urlDoPedido(url);
        if (caminho.startsWith("/api/voz/chamadas/atual")) return Promise.resolve(new Response(null, { status: 404 }));
        if (caminho === "/api/voz/chamadas" && opcoes?.method === "POST") {
          return Promise.resolve(json(visao({ negociacao }), 201));
        }
        if (caminho.endsWith("/retomar")) {
          negociacao += 1;
          return Promise.resolve(json(visao({ versao: negociacao, negociacao, meuMicrofone: false })));
        }
        if (caminho.endsWith("/credenciais")) {
          return Promise.resolve(
            json({
              iceServers: [{ urls: ["turn:localhost:3478"], username: "u", credential: "c" }],
              ttlSegundos: 600,
              somenteRelay: false,
            }),
          );
        }
        return Promise.resolve(new Response(null, { status: 204 }));
      }),
    );

    const { result, unmount } = renderHook(() =>
      useChamadaDeVoz(CONTEXTO, { canalEventos: canal, aleatorio: () => 0 }),
    );
    await act(async () => {
      await result.current.iniciar();
    });
    await act(async () => {
      await result.current.ligarMicrofone();
    });
    expect(result.current.meuMicrofoneLigado).toBe(true);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(15_000);
      await vi.advanceTimersByTimeAsync(1);
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(trackLocal.stop).toHaveBeenCalledOnce();
    expect(result.current.meuMicrofoneLigado).toBe(false);
    expect(pcsCriadas).toHaveLength(2);
    expect(getUserMedia).toHaveBeenCalledTimes(1);

    unmount();
    expect(pcsCriadas[1]?.close).toHaveBeenCalledOnce();
  });

  it("canalEnviaMesmoClienteIdDoDocumentoNaAberturaEReaberturaSemStorage", () => {
    const urls: string[] = [];
    interface FonteTeste extends FonteDeEventos {
      readyState: number;
      ouvintes: Map<string, Set<(e: MessageEvent<string>) => void>>;
    }
    let ultimaFonte: FonteTeste | undefined;
    const canalReal = criarCanal({
      clienteId: clienteDoDocumento(),
      aleatorio: () => 0,
      relogio: { setTimeout, clearTimeout },
      abrir: (url) => {
        urls.push(url);
        const ouvintes = new Map<string, Set<(e: MessageEvent<string>) => void>>();
        const fonte: FonteTeste = {
          readyState: 0,
          ouvintes,
          addEventListener(tipo: string, fn: (e: MessageEvent<string>) => void) {
            const set = ouvintes.get(tipo) ?? new Set();
            set.add(fn);
            ouvintes.set(tipo, set);
          },
          removeEventListener(tipo: string, fn: (e: MessageEvent<string>) => void) {
            ouvintes.get(tipo)?.delete(fn);
          },
          close() {
            fonte.readyState = 2;
          },
        };
        ultimaFonte = fonte;
        return fonte;
      },
    });

    const cancelar = canalReal.assinar("voz.chamada", () => undefined);
    const id = clienteDoDocumento();
    expect(urls[0]).toBe(`/api/eventos?clienteId=${id}`);
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    if (ultimaFonte !== undefined) {
      for (const fn of ultimaFonte.ouvintes.get("open") ?? []) fn(new MessageEvent("open"));
      for (const fn of ultimaFonte.ouvintes.get("voz.chamada") ?? []) {
        fn(new MessageEvent("voz.chamada", { data: "{}", lastEventId: "99" }));
      }
      ultimaFonte.readyState = 2;
      for (const fn of ultimaFonte.ouvintes.get("error") ?? []) fn(new MessageEvent("error"));
    }
    vi.advanceTimersByTime(0);
    expect(urls[1]).toBe(`/api/eventos?clienteId=${id}&ultimoId=99`);
    cancelar();
  });

  it("novaReferenciaComOutroChamadaIdSubstituiEstadoAnterior", async () => {
    const { canal, emitir } = criarCanalFalso();
    const segundaChamada = "33333333-3333-4333-8333-333333333333";
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>((url) => {
        const caminho = urlDoPedido(url);
        if (caminho.startsWith("/api/voz/chamadas/atual")) {
          return Promise.resolve(json(visao({ chamadaId: CHAMADA_ID, participacao: "AINDA_NAO_ENTROU" })));
        }
        if (caminho.startsWith(`/api/voz/chamadas/${segundaChamada}?`)) {
          return Promise.resolve(json(visao({ chamadaId: segundaChamada, versao: 2, participacao: "PROPRIA" })));
        }
        if (caminho.endsWith("/credenciais")) {
          return Promise.resolve(
            json({
              iceServers: [{ urls: ["turn:localhost:3478"], username: "u", credential: "c" }],
              ttlSegundos: 600,
              somenteRelay: false,
            }),
          );
        }
        return Promise.resolve(new Response(null, { status: 204 }));
      }),
    );

    const { result } = renderHook(() => useChamadaDeVoz(CONTEXTO, { canalEventos: canal }));
    await vi.waitFor(() => {
      expect(result.current.visao?.chamadaId).toBe(CHAMADA_ID);
    });

    await act(async () => {
      emitir("voz.chamada", { chamadaId: segundaChamada, versao: 2 });
      await Promise.resolve();
      await Promise.resolve();
    });

    expect(result.current.visao?.chamadaId).toBe(segundaChamada);
    expect(pcsCriadas).toHaveLength(1);
  });

  it("recusarLiberaOcupadoParaProximaChamada", async () => {
    const { canal, emitir } = criarCanalFalso();
    const segundaChamada = "44444444-4444-4444-8444-444444444444";
    let etapa = 1;
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>((url, init) => {
        const caminho = urlDoPedido(url);
        if (caminho.startsWith("/api/voz/chamadas/atual")) {
          return Promise.resolve(
            json(
              visao({
                chamadaId: CHAMADA_ID,
                estado: "TOCANDO",
                educado: true,
                participacao: "AINDA_NAO_ENTROU",
              }),
            ),
          );
        }
        if (caminho.endsWith("/recusar") && init?.method === "POST") {
          etapa = 2;
          return Promise.resolve(
            json(
              visao({
                chamadaId: CHAMADA_ID,
                estado: "RECUSADA",
                educado: true,
                versao: 1,
                participacao: "AINDA_NAO_ENTROU",
              }),
            ),
          );
        }
        if (caminho.startsWith(`/api/voz/chamadas/${segundaChamada}?`) && etapa === 2) {
          return Promise.resolve(
            json(
              visao({
                chamadaId: segundaChamada,
                estado: "TOCANDO",
                educado: true,
                participacao: "AINDA_NAO_ENTROU",
              }),
            ),
          );
        }
        if (caminho.endsWith("/aceitar") && init?.method === "POST") {
          return Promise.resolve(
            json(
              visao({
                chamadaId: segundaChamada,
                estado: "ATIVA",
                educado: true,
                versao: 1,
                negociacao: 1,
                participacao: "PROPRIA",
              }),
            ),
          );
        }
        if (caminho.endsWith("/credenciais")) {
          return Promise.resolve(json({ iceServers: [], ttlSegundos: 600, somenteRelay: false }));
        }
        return Promise.resolve(new Response(null, { status: 204 }));
      }),
    );

    const { result } = renderHook(() => useChamadaDeVoz(CONTEXTO, { canalEventos: canal }));
    await vi.waitFor(() => {
      expect(result.current.visao?.estado).toBe("TOCANDO");
    });

    await act(async () => {
      await result.current.recusar();
    });

    expect(result.current.visao).toBeNull();
    expect(result.current.ocupado).toBe(false);

    await act(async () => {
      emitir("voz.chamada", { chamadaId: segundaChamada, versao: 0 });
      await Promise.resolve();
      await Promise.resolve();
    });

    await vi.waitFor(() => {
      expect(result.current.visao?.chamadaId).toBe(segundaChamada);
    });
    expect(result.current.ocupado).toBe(false);

    await act(async () => {
      await result.current.aceitar();
    });
    expect(result.current.visao?.estado).toBe("ATIVA");
    expect(result.current.ocupado).toBe(false);
  });
});
