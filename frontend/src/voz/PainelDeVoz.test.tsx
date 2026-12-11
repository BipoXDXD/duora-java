import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Canal } from "../eventos/canal";
import { urlDoPedido } from "../teste/conexao";
import { ChamadaRecebida } from "./ChamadaRecebida";
import { PainelDeVoz } from "./PainelDeVoz";
import type { VisaoDaChamada } from "./tipos";

const CHAMADA_ID = "11111111-1111-4111-8111-111111111111";
const CONEXAO_ID = "22222222-2222-4222-8222-222222222222";
const CONTEXTO = { tipo: "CONEXAO", id: CONEXAO_ID } as const;

function visaoAtiva(extra: Partial<VisaoDaChamada> = {}): VisaoDaChamada {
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
  return { canal, assinantes };
}

class TrackFalsa {
  readonly kind = "audio";
  readonly id = "track-1";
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
let audioPlayMock = vi.fn(() => Promise.resolve());

class PeerFalsa {
  signalingState: RTCSignalingState = "stable";
  connectionState: RTCPeerConnectionState = "connected";
  iceConnectionState: RTCIceConnectionState = "connected";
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
    return Promise.resolve();
  });
  readonly setRemoteDescription = vi.fn(() => Promise.resolve());
  readonly addIceCandidate = vi.fn(() => Promise.resolve());
  readonly close = vi.fn();
  constructor() {
    pcsCriadas.push(this);
  }
}

beforeEach(() => {
  pcsCriadas.length = 0;
  audioPlayMock = vi.fn(() => Promise.resolve());
  vi.stubGlobal("MediaStream", MediaStreamFalso);
  vi.stubGlobal("RTCPeerConnection", PeerFalsa);
  vi.stubGlobal(
    "Audio",
    class {
      autoplay = false;
      muted = false;
      srcObject: MediaStream | null = null;
      play = audioPlayMock;
      pause = vi.fn();
    },
  );
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

function stubarApiAtiva() {
  return vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>((url, opcoes) => {
      const caminho = urlDoPedido(url);
      if (caminho.startsWith("/api/voz/chamadas/atual")) return Promise.resolve(new Response(null, { status: 404 }));
      if (caminho === "/api/voz/chamadas" && opcoes?.method === "POST") {
        return Promise.resolve(
          new Response(JSON.stringify(visaoAtiva()), {
            status: 201,
            headers: { "Content-Type": "application/json" },
          }),
        );
      }
      if (caminho.endsWith("/credenciais")) {
        return Promise.resolve(
          new Response(
            JSON.stringify({
              iceServers: [{ urls: ["turn:localhost:3478"], username: "u", credential: "c" }],
              ttlSegundos: 600,
              somenteRelay: false,
            }),
            { status: 200, headers: { "Content-Type": "application/json" } },
          ),
        );
      }
      return Promise.resolve(new Response(null, { status: 204 }));
    }),
  );
}

describe("PainelDeVoz", () => {
  it("comecaSemMicrofoneLigadoNemGetUserMedia", async () => {
    const usuario = userEvent.setup();
    const { canal } = criarCanalFalso();
    const getUserMedia = vi.fn(() => Promise.resolve(new MediaStreamFalso([new TrackFalsa()])));
    vi.stubGlobal("navigator", { mediaDevices: { getUserMedia } });
    stubarApiAtiva();

    render(<PainelDeVoz contexto={CONTEXTO} apelidoDoOutro="Lua" canalEventos={canal} />);
    expect(getUserMedia).not.toHaveBeenCalled();

    await usuario.click(screen.getByRole("button", { name: /Ligar por voz|Iniciar chamada/i }));

    expect(await screen.findByText("Seu microfone está desligado.")).toBeVisible();
    expect(getUserMedia).not.toHaveBeenCalled();
    const botaoMic = screen.getByRole("button", { name: "Ligar microfone" });
    expect(botaoMic).toHaveAttribute("aria-pressed", "false");

    const botaoSilenciar = screen.getByRole("button", { name: /Silenciar Lua/i });
    expect(botaoSilenciar).toHaveAttribute("aria-pressed", "false");

    await usuario.click(botaoMic);
    expect(getUserMedia).toHaveBeenCalledOnce();
    expect(await screen.findByRole("button", { name: "Desligar microfone" })).toHaveAttribute("aria-pressed", "true");
  });

  it("permissaoNegadaInformaSemPararEscuta", async () => {
    const usuario = userEvent.setup();
    const { canal } = criarCanalFalso();
    const getUserMedia = vi.fn(() => Promise.reject(new DOMException("Negado", "NotAllowedError")));
    vi.stubGlobal("navigator", { mediaDevices: { getUserMedia } });
    stubarApiAtiva();

    render(<PainelDeVoz contexto={CONTEXTO} apelidoDoOutro="Lua" canalEventos={canal} />);
    await usuario.click(screen.getByRole("button", { name: /Ligar por voz|Iniciar chamada/i }));
    await usuario.click(await screen.findByRole("button", { name: "Ligar microfone" }));

    expect(await screen.findByText("O navegador não liberou o microfone. Você continua ouvindo.")).toBeVisible();
    expect(screen.getByRole("button", { name: "Ligar microfone" })).toHaveAttribute("aria-pressed", "false");
  });

  it("autoplayRecusadoOfereceBotaoOuvirAudio", async () => {
    const usuario = userEvent.setup();
    const { canal } = criarCanalFalso();
    vi.stubGlobal("navigator", { mediaDevices: { getUserMedia: vi.fn() } });
    audioPlayMock
      .mockRejectedValueOnce(new DOMException("Autoplay", "NotAllowedError"))
      .mockResolvedValueOnce(undefined);
    stubarApiAtiva();

    render(<PainelDeVoz contexto={CONTEXTO} apelidoDoOutro="Lua" canalEventos={canal} />);
    await usuario.click(screen.getByRole("button", { name: /Ligar por voz|Iniciar chamada/i }));
    await screen.findByText("Seu microfone está desligado.");

    act(() => {
      pcsCriadas.at(-1)?.ontrack?.({
        track: new TrackFalsa() as unknown as MediaStreamTrack,
        streams: [],
      } as unknown as RTCTrackEvent);
    });

    const botaoOuvir = await screen.findByRole("button", { name: "Ouvir áudio" });
    expect(botaoOuvir).toBeVisible();

    await usuario.click(botaoOuvir);
    expect(audioPlayMock).toHaveBeenCalledTimes(2);
    expect(screen.queryByRole("button", { name: "Ouvir áudio" })).not.toBeInTheDocument();
  });

  it("chamadaRecebidaGlobalNaoCriaPeerConnectionNemCapturaENavegaPorDocumento", async () => {
    const usuario = userEvent.setup();
    const { canal } = criarCanalFalso();
    const getUserMedia = vi.fn();
    const pcSpy = vi.fn();
    vi.stubGlobal("navigator", { mediaDevices: { getUserMedia } });
    vi.stubGlobal("RTCPeerConnection", pcSpy);
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>((url) => {
        if (urlDoPedido(url).startsWith("/api/voz/chamadas/atual")) {
          return Promise.resolve(
            new Response(
              JSON.stringify(
                visaoAtiva({
                  estado: "TOCANDO",
                  educado: true,
                  participacao: "AINDA_NAO_ENTROU",
                }),
              ),
              { status: 200, headers: { "Content-Type": "application/json" } },
            ),
          );
        }
        return Promise.resolve(new Response(null, { status: 404 }));
      }),
    );
    const aoAbrirConversa = vi.fn<(caminho: string) => void>();

    render(
      <ChamadaRecebida ativa={true} caminhoAtual="/conexoes" aoAbrirConversa={aoAbrirConversa} canalEventos={canal} />,
    );

    const botaoAbrir = await screen.findByRole("button", { name: "Abrir conversa" });
    expect(pcSpy).not.toHaveBeenCalled();
    expect(getUserMedia).not.toHaveBeenCalled();

    await usuario.click(botaoAbrir);
    expect(aoAbrirConversa).toHaveBeenCalledExactlyOnceWith(`/conexoes/${CONEXAO_ID}`);
  });

  it("apisAusentesMantemTelaUtilizavelComExplicacao", () => {
    const { canal } = criarCanalFalso();
    vi.stubGlobal("RTCPeerConnection", undefined);

    render(<PainelDeVoz contexto={CONTEXTO} apelidoDoOutro="Lua" canalEventos={canal} />);
    expect(screen.getByText("A voz não está disponível neste navegador.")).toBeVisible();
  });

  it("encontroAtivoComParticipacaoAindaNaoEntrouOfereceEntrarNaVozEAvisoDoClipe", async () => {
    const usuario = userEvent.setup();
    const { canal } = criarCanalFalso();
    const contextoEncontro = { tipo: "ENCONTRO", id: "enc-1" } as const;
    let entrou = false;
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>((url, opcoes) => {
        const caminho = urlDoPedido(url);
        if (caminho.startsWith("/api/voz/chamadas/atual")) {
          return Promise.resolve(
            new Response(
              JSON.stringify(
                visaoAtiva({
                  contexto: contextoEncontro,
                  estado: "ATIVA",
                  participacao: "AINDA_NAO_ENTROU",
                }),
              ),
              { status: 200, headers: { "Content-Type": "application/json" } },
            ),
          );
        }
        if (caminho === "/api/voz/chamadas" && opcoes?.method === "POST") {
          entrou = true;
          return Promise.resolve(
            new Response(
              JSON.stringify(
                visaoAtiva({
                  contexto: contextoEncontro,
                  estado: "ATIVA",
                  participacao: "PROPRIA",
                  negociacao: 2,
                }),
              ),
              { status: 200, headers: { "Content-Type": "application/json" } },
            ),
          );
        }
        if (caminho.endsWith("/credenciais")) {
          return Promise.resolve(
            new Response(
              JSON.stringify({
                iceServers: [{ urls: ["turn:localhost:3478"], username: "u", credential: "c" }],
                ttlSegundos: 600,
                somenteRelay: false,
              }),
              { status: 200, headers: { "Content-Type": "application/json" } },
            ),
          );
        }
        return Promise.resolve(new Response(null, { status: 204 }));
      }),
    );

    render(<PainelDeVoz contexto={contextoEncontro} apelidoDoOutro="Lua" canalEventos={canal} />);

    const botaoEntrar = await screen.findByRole("button", { name: "Entrar na voz" });
    expect(screen.queryByRole("button", { name: "Ligar microfone" })).not.toBeInTheDocument();
    expect(
      screen.getByText(
        "Para sua segurança, seu aparelho guarda só os últimos 60 segundos do áudio que você recebe. Nada sai dele, a não ser que você denuncie e escolha enviar.",
      ),
    ).toBeVisible();

    await usuario.click(botaoEntrar);
    expect(entrou).toBe(true);
    expect(await screen.findByRole("button", { name: "Ligar microfone" })).toBeVisible();
  });
});
