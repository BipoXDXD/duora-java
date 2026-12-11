import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { criarCanal, type Canal, type FonteDeEventos } from "../eventos/canal";
import { clienteDoDocumento } from "../eventos/clienteDoDocumento";
import { urlDoPedido } from "../teste/conexao";
import type { EstadoDaChamada, VisaoDaChamada } from "./tipos";
import {
  TEXTO_FALHA_CONEXAO,
  TEXTO_MIC_NEGADO,
  TEXTO_VOZ_FORA_DO_AR,
  TEXTO_VOZ_VOLTOU,
  useChamadaDeVoz,
} from "./useChamadaDeVoz";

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
  readonly config: RTCConfiguration | undefined;
  constructor(config?: RTCConfiguration) {
    this.config = config;
    pcsCriadas.push(this);
  }
  mudar(estado: RTCPeerConnectionState): void {
    this.connectionState = estado;
    this.onconnectionstatechange?.();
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

type Lado = "ana" | "bia";

const ENDERECOS: Record<Lado, { chamadaId: string; contexto: VisaoDaChamada["contexto"]; educado: boolean }> = {
  ana: { chamadaId: CHAMADA_ID, contexto: CONTEXTO, educado: false },
  bia: {
    chamadaId: "55555555-5555-4555-8555-555555555555",
    contexto: { tipo: "CONEXAO", id: "66666666-6666-4666-8666-666666666666" },
    educado: true,
  },
};

function problema(status: number, codigo: string, mensagem: string): Response {
  return new Response(JSON.stringify({ codigo, mensagem }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });
}

/**
 * Uma chamada só, vista por dois lados. Os dois hooks dividem o mesmo `fetch` e o mesmo clienteId,
 * então cada lado conhece a chamada por um id próprio: é assim que o servidor sabe quem pediu.
 */
function criarServidorFalso(latenciaMs: Partial<Record<Lado, number>> = {}) {
  const canais = { ana: criarCanalFalso(), bia: criarCanalFalso() };
  const servidor = {
    canais,
    estado: "ATIVA" as EstadoDaChamada,
    versao: 1,
    negociacao: 1,
    credenciais: { ana: 0, bia: 0 },
    retomadas: { ana: 0, bia: 0 },
    existe: true,
    semRede: (_caminho: string): boolean => false,
    consultas: 0,
    responderCredenciais: null as (() => Response) | null,
    responderRetomar: null as (() => Promise<Response>) | null,
    responderAbrir: null as (() => Response) | null,
    visaoDe: (lado: Lado): VisaoDaChamada =>
      visao({
        ...ENDERECOS[lado],
        estado: servidor.estado,
        versao: servidor.versao,
        negociacao: servidor.negociacao,
      }),
    avisar: (lado: Lado) => {
      canais[lado].emitir("voz.chamada", { chamadaId: ENDERECOS[lado].chamadaId, versao: servidor.versao });
    },
    renegociar: () => {
      servidor.versao += 1;
      servidor.negociacao += 1;
      servidor.avisar("ana");
      servidor.avisar("bia");
    },
    terminar: (estado: EstadoDaChamada) => {
      servidor.estado = estado;
      servidor.versao += 1;
      servidor.avisar("ana");
      servidor.avisar("bia");
    },
  };

  const inexistente = () => problema(404, "CHAMADA_INEXISTENTE", "Esta chamada não está disponível.");

  const atender = (caminho: string, corpo: { contexto?: { id: string }; negociacao?: number }): Promise<Response> => {
    const lado: Lado =
      caminho.includes(ENDERECOS.bia.chamadaId) || corpo.contexto?.id === ENDERECOS.bia.contexto.id ? "bia" : "ana";
    if (caminho.startsWith("/api/voz/chamadas/atual")) return Promise.resolve(inexistente());
    if (caminho === "/api/voz/chamadas") {
      return Promise.resolve(servidor.responderAbrir?.() ?? json(servidor.visaoDe(lado), 201));
    }
    if (!servidor.existe) return Promise.resolve(inexistente());
    if (caminho.endsWith("/retomar")) {
      servidor.retomadas[lado] += 1;
      if (servidor.responderRetomar !== null) return servidor.responderRetomar();
      servidor.renegociar();
      return Promise.resolve(json(servidor.visaoDe(lado)));
    }
    if (caminho.includes("?clienteId=")) {
      servidor.consultas += 1;
      return Promise.resolve(json(servidor.visaoDe(lado)));
    }
    if (corpo.negociacao !== servidor.negociacao) return Promise.resolve(inexistente());
    if (caminho.endsWith("/credenciais")) {
      servidor.credenciais[lado] += 1;
      return Promise.resolve(
        servidor.responderCredenciais?.() ??
          json({
            iceServers: [{ urls: ["turn:localhost:3478"], username: lado, credential: "c" }],
            ttlSegundos: 600,
            somenteRelay: true,
          }),
      );
    }
    if (caminho.endsWith("/batimento") || caminho.endsWith("/encerrar")) {
      return Promise.resolve(json(servidor.visaoDe(lado)));
    }
    return Promise.resolve(new Response(null, { status: 204 }));
  };

  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>(async (url, opcoes) => {
      const caminho = urlDoPedido(url);
      if (servidor.semRede(caminho)) throw new TypeError("Failed to fetch");
      const corpo = JSON.parse(typeof opcoes?.body === "string" ? opcoes.body : "{}") as { contexto?: { id: string } };
      const resposta = await atender(caminho, corpo);
      const espera = caminho.includes(ENDERECOS.bia.chamadaId) ? latenciaMs.bia : latenciaMs.ana;
      if (espera !== undefined) {
        await new Promise((resolver) => setTimeout(resolver, espera));
      }
      return resposta;
    }),
  );
  return servidor;
}

type ServidorFalso = ReturnType<typeof criarServidorFalso>;

function montar(servidor: ServidorFalso, lado: Lado = "ana", aleatorio: () => number = () => 0) {
  return renderHook(() =>
    useChamadaDeVoz(ENDERECOS[lado].contexto, { canalEventos: servidor.canais[lado].canal, aleatorio }),
  );
}

function pcsDe(lado: Lado): PeerFalsa[] {
  return pcsCriadas.filter((pc) => pc.config?.iceServers?.[0]?.username === lado);
}

function pcAtual(lado: Lado = "ana"): PeerFalsa {
  const pc = pcsDe(lado).at(-1);
  if (pc === undefined) throw new Error(`Nenhuma conexão de ${lado}.`);
  return pc;
}

async function avancar(ms: number): Promise<void> {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms);
  });
}

async function mudarPc(estado: RTCPeerConnectionState, lado: Lado = "ana"): Promise<void> {
  act(() => {
    pcAtual(lado).mudar(estado);
  });
  await avancar(0);
}

/** Janela de recuperação de 1,5 s da ConexaoDeVoz, mais 1 ms para a espera sem sorteio vencer. */
async function derrubar(lado: Lado = "ana"): Promise<void> {
  await mudarPc("failed", lado);
  await avancar(1_500);
  await avancar(1);
}

async function abrirEConectar(servidor: ServidorFalso, lado: Lado = "ana", aleatorio?: () => number) {
  const montado = montar(servidor, lado, aleatorio);
  await act(async () => {
    await montado.result.current.iniciar();
  });
  await avancar(0);
  await mudarPc("connected", lado);
  expect(montado.result.current.situacao).toBe("conectada");
  return montado;
}

function stubarMicrofone(
  pedir: () => Promise<unknown> = () => Promise.resolve(new MediaStreamFalso([new TrackFalsa()])),
) {
  const getUserMedia = vi.fn(pedir);
  vi.stubGlobal("navigator", { mediaDevices: { getUserMedia } });
  return getUserMedia;
}

describe("queda e reconexão", () => {
  it("primeiraConexaoPassaDeConectandoAConectada", async () => {
    const servidor = criarServidorFalso();
    const { result } = montar(servidor);
    expect(result.current.situacao).toBeNull();
    await act(async () => {
      await result.current.iniciar();
    });
    expect(result.current.situacao).toBe("conectando");
    await avancar(0);
    await mudarPc("connected");
    expect(result.current.situacao).toBe("conectada");
  });

  it("quedaDeCincoSegundosReconecta", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);

    await mudarPc("disconnected");
    await avancar(4_999);
    expect(result.current.situacao).toBe("reconectando");
    expect(pcAtual().close).not.toHaveBeenCalled();
    expect(servidor.retomadas.ana).toBe(0);

    await avancar(1);
    expect(pcsCriadas[0]?.close).toHaveBeenCalledOnce();
    await avancar(1);
    expect(servidor.retomadas.ana).toBe(1);
    expect(result.current.situacao).toBe("reconectando");

    await mudarPc("connected");
    expect(result.current.situacao).toBe("conectada");
  });

  it("quedaDepoisDeConectadaReconecta", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);

    await derrubar();
    expect(servidor.retomadas.ana).toBe(1);
    expect(pcsCriadas).toHaveLength(2);
    expect(result.current.situacao).toBe("reconectando");

    await mudarPc("connected");
    expect(result.current.situacao).toBe("conectada");
    expect(result.current.erro).toBeNull();
  });

  it("oscilacaoMostraReconectandoSemFecharTransporte", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);

    await mudarPc("disconnected");
    expect(result.current.situacao).toBe("reconectando");
    await avancar(3_000);
    await mudarPc("connected");
    expect(result.current.situacao).toBe("conectada");

    await avancar(5_000);
    expect(result.current.situacao).toBe("conectada");
    expect(pcAtual().close).not.toHaveBeenCalled();
    expect(servidor.retomadas.ana).toBe(0);
  });

  it("iniciaNoMaximoTresRetomadasPorQueda", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);

    await derrubar();
    await avancar(90_000);

    expect(servidor.retomadas.ana).toBe(3);
    expect(servidor.credenciais.ana).toBe(4);
    expect(result.current.situacao).toBe("falhou");
    expect(result.current.erro).toBe(TEXTO_FALHA_CONEXAO);
  });

  it("responderARetomadaDoOutroNaoGastaNemZera", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);

    await derrubar();
    expect(servidor.retomadas.ana).toBe(1);
    act(() => {
      servidor.renegociar();
    });
    await avancar(0);
    expect(pcsCriadas).toHaveLength(3);

    await avancar(90_000);
    expect(servidor.retomadas.ana).toBe(3);
    expect(result.current.situacao).toBe("falhou");

    act(() => {
      servidor.renegociar();
    });
    await avancar(0);
    expect(result.current.situacao).toBe("reconectando");
    expect(result.current.erro).toBeNull();

    await avancar(90_000);
    expect(servidor.retomadas.ana).toBe(3);
    expect(result.current.situacao).toBe("falhou");
  });

  it.each([
    ["conexaoEstavelPor10sZeraAConta", 10_000, 4],
    ["conexaoDeMenosDe10sNaoZeraAConta", 9_999, 3],
  ])("%s", async (_nome, tempoConectada, retomadas) => {
    const servidor = criarServidorFalso();
    await abrirEConectar(servidor);
    await derrubar();
    expect(servidor.retomadas.ana).toBe(1);

    await mudarPc("connected");
    await avancar(tempoConectada);
    await mudarPc("disconnected");
    await derrubar();
    await avancar(90_000);

    expect(servidor.retomadas.ana).toBe(retomadas);
  });

  it("tentarDeNovoZeraAConta", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    await derrubar();
    await avancar(90_000);
    expect(result.current.situacao).toBe("falhou");

    await act(async () => {
      await result.current.tentarDeNovo();
    });
    expect(servidor.retomadas.ana).toBe(4);
    expect(result.current.situacao).toBe("reconectando");
    expect(result.current.erro).toBeNull();

    await avancar(90_000);
    expect(servidor.retomadas.ana).toBe(7);
    expect(result.current.situacao).toBe("falhou");
  });

  it("educadoEsperaMais3s", async () => {
    const servidor = criarServidorFalso();
    await abrirEConectar(servidor, "bia");
    await derrubar("bia");

    await avancar(2_998);
    expect(servidor.retomadas.bia).toBe(0);
    await avancar(1);
    expect(servidor.retomadas.bia).toBe(1);
  });

  it("educadoDesisteSeOOutroRetomar", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor, "bia");
    await derrubar("bia");
    await avancar(1_000);

    act(() => {
      servidor.renegociar();
    });
    await avancar(0);
    await mudarPc("connected", "bia");
    await avancar(9_000);

    expect(servidor.retomadas.bia).toBe(0);
    expect(result.current.situacao).toBe("conectada");
  });

  it.each([
    ["sem sorteio", 0, 0, {}],
    ["sorteio no teto", 0.999, 0.999, {}],
    ["os dois pedem no mesmo instante", 0.999, 0, { ana: 1_500, bia: 1_500 }],
    ["um lado lento", 0, 0.5, { bia: 4_000 }],
  ])("doisLadosCaindoJuntosPassamDeNoMaximoSeteCredenciais: %s", async (_caso, sorteAna, sorteBia, latencia) => {
    const servidor = criarServidorFalso(latencia);
    const ana = montar(servidor, "ana", () => sorteAna);
    const bia = montar(servidor, "bia", () => sorteBia);
    const abertura = act(async () => {
      const pedidos = [ana.result.current.iniciar(), bia.result.current.iniciar()];
      await vi.advanceTimersByTimeAsync(10_000);
      await Promise.all(pedidos);
    });
    await abertura;

    await derrubar("ana");
    await derrubar("bia");
    await avancar(300_000);

    for (const lado of ["ana", "bia"] as const) {
      expect(servidor.retomadas[lado]).toBeLessThanOrEqual(3);
      expect(servidor.credenciais[lado]).toBeLessThanOrEqual(7);
    }
    expect(servidor.retomadas.ana).toBe(3);
    expect(ana.result.current.situacao).toBe("falhou");
    expect(bia.result.current.situacao).toBe("falhou");
  });

  it("doisLadosCaindoJuntosVoltamComUmaRetomadaSo", async () => {
    const servidor = criarServidorFalso();
    const ana = await abrirEConectar(servidor, "ana");
    const bia = await abrirEConectar(servidor, "bia");

    act(() => {
      pcAtual("ana").mudar("failed");
      pcAtual("bia").mudar("failed");
    });
    await avancar(1_500);
    await avancar(1);
    await mudarPc("connected", "ana");
    await mudarPc("connected", "bia");
    await avancar(20_000);

    expect(servidor.retomadas).toEqual({ ana: 1, bia: 0 });
    expect(servidor.credenciais).toEqual({ ana: 2, bia: 2 });
    expect(ana.result.current.situacao).toBe("conectada");
    expect(bia.result.current.situacao).toBe("conectada");
  });

  it("voltaComMicrofoneDesligadoEAvisa", async () => {
    const getUserMedia = stubarMicrofone();
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    await act(async () => {
      await result.current.ligarMicrofone();
    });
    expect(result.current.meuMicrofoneLigado).toBe(true);

    await derrubar();
    expect(result.current.meuMicrofoneLigado).toBe(false);
    expect(result.current.aviso).toBeNull();

    await mudarPc("connected");
    expect(result.current.aviso).toBe(TEXTO_VOZ_VOLTOU);
    expect(result.current.meuMicrofoneLigado).toBe(false);
    expect(getUserMedia).toHaveBeenCalledOnce();

    act(() => {
      servidor.renegociar();
    });
    await avancar(0);
    await mudarPc("connected");
    expect(result.current.aviso).toBe(TEXTO_VOZ_VOLTOU);

    await act(async () => {
      await result.current.ligarMicrofone();
    });
    expect(result.current.aviso).toBeNull();
    expect(getUserMedia).toHaveBeenCalledTimes(2);
  });

  it("voltaSemAvisoQuandoOMicrofoneEstavaDesligado", async () => {
    stubarMicrofone();
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    await act(async () => {
      await result.current.ligarMicrofone();
      await result.current.desligarMicrofone();
    });

    await derrubar();
    await mudarPc("connected");
    expect(result.current.situacao).toBe("conectada");
    expect(result.current.aviso).toBeNull();
  });

  it("oscilacaoNaoDesligaOMicrofoneNemApagaOutroAviso", async () => {
    stubarMicrofone(() => Promise.reject(new DOMException("Negado", "NotAllowedError")));
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    await act(async () => {
      await result.current.ligarMicrofone();
    });
    expect(result.current.aviso).toBe(TEXTO_MIC_NEGADO);

    await mudarPc("disconnected");
    await mudarPc("connected");
    expect(result.current.aviso).toBe(TEXTO_MIC_NEGADO);
  });

  it("foraDoArNaoTentaDeNovoSozinho", async () => {
    const servidor = criarServidorFalso();
    servidor.responderCredenciais = () => problema(503, "VOZ_FORA_DO_AR", TEXTO_VOZ_FORA_DO_AR);
    const { result } = montar(servidor);
    await act(async () => {
      await result.current.iniciar();
    });
    await avancar(90_000);

    expect(servidor.credenciais.ana).toBe(1);
    expect(servidor.retomadas.ana).toBe(0);
    expect(result.current.situacao).toBe("indisponivel");
    expect(result.current.erro).toBe(TEXTO_VOZ_FORA_DO_AR);
    expect(result.current.visao?.estado).toBe("ATIVA");

    servidor.responderCredenciais = null;
    await act(async () => {
      await result.current.tentarDeNovo();
    });
    await avancar(0);
    await mudarPc("connected");
    expect(result.current.situacao).toBe("conectada");
  });

  it("limiteDeCredenciaisNaoTentaDeNovoSozinho", async () => {
    const mensagem = "Muitas tentativas de voz. Espere um pouco.";
    const servidor = criarServidorFalso();
    servidor.responderCredenciais = () => problema(429, "LIMITE_DE_TAXA", mensagem);
    const { result } = montar(servidor);
    await act(async () => {
      await result.current.iniciar();
    });
    await avancar(90_000);

    expect(servidor.credenciais.ana).toBe(1);
    expect(servidor.retomadas.ana).toBe(0);
    expect(result.current.situacao).toBe("falhou");
    expect(result.current.erro).toBe(mensagem);
  });

  it("abrirForaDoArMostraOTexto", async () => {
    const servidor = criarServidorFalso();
    servidor.responderAbrir = () => problema(503, "VOZ_FORA_DO_AR", TEXTO_VOZ_FORA_DO_AR);
    const { result } = montar(servidor);
    await act(async () => {
      await result.current.iniciar();
    });

    expect(result.current.visao).toBeNull();
    expect(result.current.situacao).toBe("indisponivel");
    expect(result.current.erro).toBe(TEXTO_VOZ_FORA_DO_AR);
    expect(result.current.ocupado).toBe(false);
  });

  it("batimentoComNegociacaoVelhaReleAChamadaEmVezDeEncerrar", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    servidor.versao = 2;
    servidor.negociacao = 2;

    await avancar(10_000);
    await avancar(0);

    expect(result.current.visao?.negociacao).toBe(2);
    expect(result.current.situacao).toBe("reconectando");
    expect(result.current.fim).toBeNull();
  });

  it("retomadaSemRespostaContaComoFalha", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    servidor.responderRetomar = () => new Promise<Response>(() => undefined);

    await derrubar();
    await avancar(90_000);

    expect(servidor.retomadas.ana).toBe(3);
    expect(result.current.situacao).toBe("falhou");
  });

  it("falhaAtrasadaDaRetomadaNaoDerrubaANegociacaoDoOutro", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    let falhar!: (erro: Error) => void;
    servidor.responderRetomar = () =>
      new Promise<Response>((_resolver, rejeitar) => {
        falhar = rejeitar;
      });
    await derrubar();
    expect(servidor.retomadas.ana).toBe(1);

    act(() => {
      servidor.renegociar();
    });
    await avancar(0);
    await mudarPc("connected");
    act(() => {
      falhar(new TypeError("rede"));
    });
    await avancar(5_000);

    expect(result.current.situacao).toBe("conectada");
    expect(servidor.retomadas.ana).toBe(1);
  });

  it("visaoAtrasadaNaoDesfazANegociacaoNova", async () => {
    const servidor = criarServidorFalso({ ana: 100 });
    const { result } = montar(servidor);
    const abertura = act(async () => {
      const pedido = result.current.iniciar();
      await vi.advanceTimersByTimeAsync(200);
      await pedido;
    });
    await abertura;
    await mudarPc("connected");

    const velha = json(servidor.visaoDe("ana"));
    act(() => {
      servidor.renegociar();
    });
    await avancar(200);
    expect(result.current.visao?.negociacao).toBe(2);
    const abertas = pcsCriadas.length;

    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>(() => Promise.resolve(velha)),
    );
    act(() => {
      servidor.avisar("ana");
    });
    await avancar(0);
    expect(result.current.visao?.negociacao).toBe(2);
    expect(pcsCriadas).toHaveLength(abertas);
  });

  it("desmontarDuranteAQuedaCancelaAReconexao", async () => {
    const servidor = criarServidorFalso();
    const { unmount } = await abrirEConectar(servidor);
    await mudarPc("disconnected");
    unmount();
    await avancar(60_000);
    expect(servidor.retomadas.ana).toBe(0);
    expect(pcsCriadas[0]?.close).toHaveBeenCalledOnce();
  });
});

describe("queda sem rede", () => {
  it("quedaDe20sSemRedeVoltaEConecta", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor, "ana", () => 0.5);
    servidor.semRede = () => true;
    await derrubar();
    await avancar(20_000);
    expect(result.current.situacao).toBe("reconectando");
    expect(result.current.erro).toBeNull();

    servidor.semRede = () => false;
    await avancar(4_000);
    expect(servidor.retomadas.ana).toBe(1);
    await mudarPc("connected");
    expect(result.current.situacao).toBe("conectada");
  });

  it.each([
    ["sem sorteio", 0],
    ["sorteio no teto", 0.999],
  ])("sessentaSegundosSemRedeTerminaEmFalha: %s", async (_caso, sorteio) => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor, "ana", () => sorteio);
    const pedidos = vi.fn((caminho: string) => caminho.endsWith("/retomar"));
    servidor.semRede = pedidos;
    await derrubar();
    await avancar(2_000);
    await avancar(57_000);
    expect(result.current.situacao).toBe("reconectando");

    await avancar(3_000);
    expect(result.current.situacao).toBe("falhou");
    expect(result.current.erro).toBe(TEXTO_FALHA_CONEXAO);
    const tentativas = pedidos.mock.results.filter((r) => r.value === true).length;
    expect(tentativas).toBeGreaterThanOrEqual(60_000 / 4_000);
    expect(tentativas).toBeLessThanOrEqual(60_000 / 500 + 2);

    await avancar(60_000);
    expect(pedidos.mock.results.filter((r) => r.value === true)).toHaveLength(tentativas);
  });

  it("onlineAdiantaATentativa", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor, "bia", () => 0.999);
    servidor.semRede = () => true;
    await derrubar("bia");
    await avancar(10_000);
    expect(servidor.retomadas.bia).toBe(0);

    servidor.semRede = () => false;
    act(() => {
      window.dispatchEvent(new Event("online"));
    });
    await avancar(0);
    expect(servidor.retomadas.bia).toBe(1);
    await mudarPc("connected", "bia");
    await avancar(20_000);
    expect(servidor.retomadas.bia).toBe(1);
    expect(result.current.situacao).toBe("conectada");
  });

  it("onlineSemTentativaMarcadaNaoPedeNada", async () => {
    const servidor = criarServidorFalso();
    const { unmount } = await abrirEConectar(servidor);
    window.dispatchEvent(new Event("online"));
    await derrubar();
    await mudarPc("connected");
    await derrubar();
    unmount();
    const antes = servidor.retomadas.ana;
    window.dispatchEvent(new Event("online"));
    await avancar(10_000);
    expect(servidor.retomadas.ana).toBe(antes);
  });

  it("quedaSemRedeNaoGastaAsTresRetomadas", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    servidor.semRede = () => true;
    await derrubar();
    await avancar(30_000);
    servidor.semRede = () => false;
    await avancar(120_000);
    expect(servidor.retomadas.ana).toBe(3);
    expect(servidor.credenciais.ana).toBe(4);
    expect(result.current.situacao).toBe("falhou");
  });

  it("credencialSemRedeNaoPassaDoLimiteNemDesiste", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    servidor.semRede = (caminho) => caminho.endsWith("/credenciais");
    await derrubar();
    await avancar(20_000);
    expect(servidor.retomadas.ana).toBe(3);
    expect(servidor.credenciais.ana).toBe(1);
    expect(result.current.situacao).toBe("reconectando");

    servidor.semRede = () => false;
    await avancar(4_000);
    await mudarPc("connected");
    expect(servidor.retomadas.ana).toBe(3);
    expect(servidor.credenciais.ana).toBe(2);
    expect(result.current.situacao).toBe("conectada");
  });

  it("chamadaQueOServidorEncerrouDuranteAQuedaTerminaAoVoltarARede", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    servidor.semRede = () => true;
    await derrubar();
    await avancar(35_000);
    servidor.existe = false;
    servidor.semRede = () => false;
    await avancar(4_000);
    expect(result.current.visao).toBeNull();
    expect(result.current.fim).toBe("encerrada");
  });

  it("tentarDeNovoSemRedeEsperaARede", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    servidor.semRede = () => true;
    await derrubar();
    await avancar(62_000);
    expect(result.current.situacao).toBe("falhou");

    await act(async () => {
      await result.current.tentarDeNovo();
    });
    await avancar(10_000);
    expect(result.current.situacao).toBe("reconectando");
    servidor.semRede = () => false;
    await avancar(4_000);
    await mudarPc("connected");
    expect(result.current.situacao).toBe("conectada");
  });

  it("doisLadosSemRedeFicamDentroDosLimites", async () => {
    const servidor = criarServidorFalso();
    const ana = await abrirEConectar(servidor, "ana", () => 0.3);
    const bia = await abrirEConectar(servidor, "bia", () => 0.7);
    servidor.semRede = () => true;
    await derrubar("ana");
    await derrubar("bia");
    await avancar(25_000);
    servidor.semRede = () => false;
    await avancar(300_000);

    for (const lado of ["ana", "bia"] as const) {
      expect(servidor.retomadas[lado]).toBeLessThanOrEqual(3);
      expect(servidor.credenciais[lado]).toBeLessThanOrEqual(7);
    }
    expect(ana.result.current.situacao).toBe("falhou");
    expect(bia.result.current.situacao).toBe("falhou");
  });
});

describe("sinal que chega antes da visão", () => {
  const OFERTA = { type: "offer", sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n" } as const;

  function sinalizar(servidor: ServidorFalso, negociacao: number, conteudo: object, lado: Lado = "bia"): void {
    act(() => {
      servidor.canais[lado].emitir("voz.sinal", { chamadaId: ENDERECOS[lado].chamadaId, negociacao, ...conteudo });
    });
  }

  function candidato(n: number) {
    return {
      candidato: { candidate: `candidate:${String(n)}`, sdpMid: "0", sdpMLineIndex: 0, usernameFragment: null },
    };
  }

  /** O servidor já renegociou, mas o aviso `voz.chamada` ainda não chegou a este lado. */
  function renegociarSemAviso(servidor: ServidorFalso): void {
    servidor.versao += 1;
    servidor.negociacao += 1;
  }

  it("ofertaAdiantadaConectaSemEsperarOs15s", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor, "bia");
    const consultasAntes = servidor.consultas;
    renegociarSemAviso(servidor);

    sinalizar(servidor, 2, { descricao: OFERTA });
    sinalizar(servidor, 2, candidato(1));
    await avancar(10);

    expect(servidor.consultas).toBe(consultasAntes + 1);
    expect(pcsDe("bia")).toHaveLength(2);
    expect(pcAtual("bia").setRemoteDescription).toHaveBeenCalledExactlyOnceWith(OFERTA);
    expect(pcAtual("bia").addIceCandidate).toHaveBeenCalledOnce();
    await mudarPc("connected", "bia");
    expect(result.current.situacao).toBe("conectada");
    expect(servidor.retomadas.bia).toBe(0);
  });

  it("guardaSoAMaiorNegociacaoVista", async () => {
    const servidor = criarServidorFalso();
    await abrirEConectar(servidor, "bia");
    servidor.semRede = (caminho) => caminho.includes("?clienteId=");
    sinalizar(servidor, 2, candidato(2));
    sinalizar(servidor, 3, candidato(3));
    sinalizar(servidor, 2, candidato(22));
    await avancar(0);

    servidor.semRede = () => false;
    renegociarSemAviso(servidor);
    renegociarSemAviso(servidor);
    act(() => {
      servidor.avisar("bia");
    });
    await avancar(10);
    expect(pcAtual("bia").addIceCandidate).toHaveBeenCalledExactlyOnceWith(candidato(3).candidato);
  });

  it("guardaNoMaximo64Sinais", async () => {
    const servidor = criarServidorFalso();
    await abrirEConectar(servidor, "bia");
    renegociarSemAviso(servidor);
    for (let n = 0; n < 70; n += 1) sinalizar(servidor, 2, candidato(n));
    await avancar(50);
    expect(pcAtual("bia").addIceCandidate).toHaveBeenCalledTimes(64);
  });

  it.each(["encerrar", "trocar de contexto"])("sinaisGuardadosSomemAo: %s", async (saida) => {
    const servidor = criarServidorFalso();
    const { result, rerender } = renderHook(
      ({ lado }: { lado: Lado }) =>
        useChamadaDeVoz(ENDERECOS[lado].contexto, { canalEventos: servidor.canais.ana.canal, aleatorio: () => 0 }),
      { initialProps: { lado: "ana" } },
    );
    await act(async () => {
      await result.current.iniciar();
    });
    await avancar(0);
    servidor.semRede = (caminho) => caminho.includes("?clienteId=");
    sinalizar(servidor, 2, { descricao: OFERTA }, "ana");
    await avancar(0);

    if (saida === "encerrar") {
      await act(async () => {
        await result.current.encerrar();
      });
    } else {
      rerender({ lado: "bia" });
      await avancar(0);
      rerender({ lado: "ana" });
      await avancar(0);
    }
    renegociarSemAviso(servidor);
    await act(async () => {
      await result.current.iniciar();
    });
    await avancar(10);
    expect(pcsCriadas).toHaveLength(2);
    expect(pcAtual().setRemoteDescription).not.toHaveBeenCalled();
  });

  it("sinaisGuardadosSomemAoDesmontar", async () => {
    const servidor = criarServidorFalso({ bia: 100 });
    const { result, unmount } = montar(servidor, "bia");
    const abertura = act(async () => {
      const pedido = result.current.iniciar();
      await vi.advanceTimersByTimeAsync(300);
      await pedido;
    });
    await abertura;
    renegociarSemAviso(servidor);
    sinalizar(servidor, 2, { descricao: OFERTA });
    unmount();
    await avancar(1_000);
    expect(pcsCriadas).toHaveLength(1);
    expect(pcsCriadas[0]?.setRemoteDescription).not.toHaveBeenCalled();
  });
});

describe("fim da chamada", () => {
  it("fimRemotoMostraEncerrada", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    act(() => {
      servidor.terminar("ENCERRADA");
    });
    await avancar(0);

    expect(result.current.visao).toBeNull();
    expect(result.current.situacao).toBeNull();
    expect(result.current.fim).toBe("encerrada");
  });

  it("chamadaQueSumiuDepoisDeAtivaMostraEncerrada", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    servidor.existe = false;
    await avancar(10_000);
    await avancar(0);
    expect(result.current.visao).toBeNull();
    expect(result.current.fim).toBe("encerrada");
  });

  it("encerrarMostraEncerrada", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    await act(async () => {
      await result.current.encerrar();
    });
    expect(result.current.fim).toBe("encerrada");
  });

  it("eventoAtrasadoNaoReabreAChamadaQueAPessoaEncerrou", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    const conexoes = pcsCriadas.length;
    await act(async () => {
      await result.current.encerrar();
    });
    act(() => {
      servidor.renegociar();
    });
    await avancar(0);
    expect(result.current.visao).toBeNull();
    expect(result.current.fim).toBe("encerrada");
    expect(pcsCriadas).toHaveLength(conexoes);
  });

  it("ligarDeNovoVoltaAChamadaQueOServidorAindaTem", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    servidor.semRede = (caminho) => caminho.endsWith("/encerrar");
    await act(async () => {
      await result.current.encerrar();
    });
    await act(async () => {
      await result.current.iniciar();
    });
    await avancar(0);
    expect(result.current.visao?.chamadaId).toBe(CHAMADA_ID);
    expect(result.current.situacao).toBe("conectando");
  });

  it.each(["RECUSADA", "EXPIRADA"] as const)("recusadaEExpiradaSaoNaoAtendida: %s", async (estado) => {
    const servidor = criarServidorFalso();
    servidor.estado = "TOCANDO";
    const { result } = montar(servidor);
    await act(async () => {
      await result.current.iniciar();
    });
    expect(result.current.situacao).toBeNull();
    act(() => {
      servidor.terminar(estado);
    });
    await avancar(0);
    expect(result.current.visao).toBeNull();
    expect(result.current.fim).toBe("nao-atendida");
  });

  it("toqueQueSumiuEhNaoAtendida", async () => {
    const servidor = criarServidorFalso();
    servidor.estado = "TOCANDO";
    const { result } = montar(servidor);
    await act(async () => {
      await result.current.iniciar();
    });
    servidor.existe = false;
    act(() => {
      servidor.avisar("ana");
    });
    await avancar(0);
    expect(result.current.fim).toBe("nao-atendida");
  });

  it("corteLocalNaoDeixaFim", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    act(() => {
      result.current.cortarLocalmente();
    });
    act(() => {
      servidor.terminar("ENCERRADA");
    });
    await avancar(0);
    expect(result.current.visao).toBeNull();
    expect(result.current.fim).toBeNull();
  });

  it("fimDeOutraChamadaNaoEncerraAAtual", async () => {
    const servidor = criarServidorFalso();
    const { result } = await abrirEConectar(servidor);
    const outra = "77777777-7777-4777-8777-777777777777";
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>(() => Promise.resolve(json(visao({ chamadaId: outra, estado: "RECUSADA", versao: 9 })))),
    );
    act(() => {
      servidor.canais.ana.emitir("voz.chamada", { chamadaId: outra, versao: 9 });
    });
    await avancar(0);
    expect(result.current.visao?.chamadaId).toBe(CHAMADA_ID);
    expect(result.current.fim).toBeNull();
  });

  it("novaChamadaETrocaDeContextoLimpamOFim", async () => {
    const servidor = criarServidorFalso();
    const { result, rerender } = renderHook(
      ({ lado }: { lado: Lado }) =>
        useChamadaDeVoz(ENDERECOS[lado].contexto, { canalEventos: servidor.canais.ana.canal, aleatorio: () => 0 }),
      { initialProps: { lado: "ana" } },
    );
    const ligarEEncerrar = async () => {
      await act(async () => {
        await result.current.iniciar();
      });
      expect(result.current.fim).toBeNull();
      await act(async () => {
        await result.current.encerrar();
      });
      expect(result.current.fim).toBe("encerrada");
    };
    await ligarEEncerrar();
    await ligarEEncerrar();

    rerender({ lado: "bia" });
    await avancar(0);
    expect(result.current.fim).toBeNull();
    rerender({ lado: "ana" });
    await avancar(0);
    expect(result.current.fim).toBeNull();
  });
});
