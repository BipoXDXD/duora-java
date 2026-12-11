import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { analisarSinalRecebido } from "./api";
import { criarConexaoDeVoz } from "./ConexaoDeVoz";
import type { CredenciaisTurn, SinalDeVoz, VisaoDaChamada } from "./tipos";

const CHAMADA_ID = "11111111-1111-4111-8111-111111111111";
const CONTEXTO = { tipo: "CONEXAO", id: "22222222-2222-4222-8222-222222222222" } as const;

function visaoBase(extra: Partial<VisaoDaChamada> = {}): VisaoDaChamada {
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

const CREDENCIAIS: CredenciaisTurn = {
  iceServers: [{ urls: ["turn:localhost:3478"], username: "u", credential: "c" }],
  ttlSegundos: 600,
  somenteRelay: false,
};

class TrackFalsa {
  readonly kind = "audio";
  readonly id: string;
  enabled = true;
  readyState: MediaStreamTrackState = "live";
  readonly stop = vi.fn(() => {
    this.readyState = "ended";
  });
  constructor(id = "track-1") {
    this.id = id;
  }
}

class MediaStreamFalso {
  private readonly tracks: TrackFalsa[];
  constructor(tracks: TrackFalsa[] = []) {
    this.tracks = [...tracks];
  }
  getTracks(): TrackFalsa[] {
    return [...this.tracks];
  }
  getAudioTracks(): TrackFalsa[] {
    return [...this.tracks];
  }
  addTrack(track: TrackFalsa): void {
    this.tracks.push(track);
  }
}

class PeerConnectionFalsa {
  signalingState: RTCSignalingState = "stable";
  connectionState: RTCPeerConnectionState = "new";
  iceConnectionState: RTCIceConnectionState = "new";
  localDescription: RTCLocalSessionDescriptionInit | null = null;
  remoteDescription: RTCSessionDescriptionInit | null = null;
  ontrack: ((ev: RTCTrackEvent) => void) | null = null;
  onicecandidate: ((ev: RTCPeerConnectionIceEvent) => void) | null = null;
  onnegotiationneeded: (() => void) | null = null;
  onconnectionstatechange: (() => void) | null = null;
  oniceconnectionstatechange: (() => void) | null = null;

  readonly transceivers: Array<{
    mid: string | null;
    direction: RTCRtpTransceiverDirection;
    receiver?: { track: { kind: string } | null };
    sender: {
      track: TrackFalsa | null;
      replaceTrack: ReturnType<typeof vi.fn<(track: MediaStreamTrack | null) => Promise<void>>>;
    };
  }> = [];

  readonly getTransceivers = vi.fn(() => this.transceivers as unknown as RTCRtpTransceiver[]);

  readonly addTransceiver = vi.fn((_kind: string, init?: RTCRtpTransceiverInit) => {
    const sender = {
      track: null as TrackFalsa | null,
      replaceTrack: vi.fn((track: MediaStreamTrack | null) => {
        sender.track = track as unknown as TrackFalsa | null;
        return Promise.resolve();
      }),
    };
    const transceiver = {
      mid: "0",
      direction: init?.direction ?? "sendrecv",
      sender,
    };
    this.transceivers.push(transceiver);
    return transceiver as unknown as RTCRtpTransceiver;
  });

  readonly setLocalDescription = vi.fn((desc?: RTCLocalSessionDescriptionInit) => {
    if (desc !== undefined) {
      this.localDescription = desc;
      return Promise.resolve();
    }
    if (this.signalingState === "have-remote-offer") {
      this.localDescription = { type: "answer", sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n" };
      this.signalingState = "stable";
    } else {
      this.localDescription = { type: "offer", sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n" };
      this.signalingState = "have-local-offer";
    }
    return Promise.resolve();
  });

  readonly setRemoteDescription = vi.fn((desc: RTCSessionDescriptionInit) => {
    // Spec WebRTC: rollback implícito quando educado recebe oferta em have-local-offer.
    if (desc.type === "offer" && this.signalingState === "have-local-offer") {
      this.localDescription = null;
      this.signalingState = "stable";
    }
    this.remoteDescription = desc;
    this.signalingState = desc.type === "offer" ? "have-remote-offer" : "stable";
    return Promise.resolve();
  });

  readonly addIceCandidate = vi.fn((_cand: RTCIceCandidateInit | null) => Promise.resolve());
  readonly close = vi.fn(() => {
    this.connectionState = "closed";
    this.signalingState = "closed";
  });
}

function criarElementoAudioFalso(playImpl: () => Promise<void> = () => Promise.resolve()) {
  return {
    autoplay: false,
    muted: false,
    srcObject: null as MediaStream | null,
    play: vi.fn(playImpl),
    pause: vi.fn(),
  };
}

beforeEach(() => {
  vi.stubGlobal("MediaStream", MediaStreamFalso);
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("ConexaoDeVoz", () => {
  it("comecaSemTrackNemGetUserMedia", async () => {
    const pc = new PeerConnectionFalsa();
    const trackLocal = new TrackFalsa("local-1");
    const getUserMedia = vi.fn(() => Promise.resolve(new MediaStreamFalso([trackLocal]) as unknown as MediaStream));
    const enviarSinal = vi.fn<(sinal: SinalDeVoz) => Promise<void>>(() => Promise.resolve());

    const conexao = await criarConexaoDeVoz(visaoBase(), {
      obterCredenciais: () => Promise.resolve(CREDENCIAIS),
      enviarSinal,
      criarPeerConnection: () => pc as unknown as RTCPeerConnection,
      pedirMicrofone: getUserMedia,
      criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
    });

    expect(getUserMedia).not.toHaveBeenCalled();
    expect(pc.addTransceiver).toHaveBeenCalledWith("audio", { direction: "sendrecv" });
    expect(pc.transceivers[0]?.sender.track).toBeNull();

    const ofertasAntes = enviarSinal.mock.calls.length;
    await conexao.ligarMicrofone();
    expect(getUserMedia).toHaveBeenCalledOnce();
    expect(pc.transceivers[0]?.sender.replaceTrack).toHaveBeenCalledWith(trackLocal);
    expect(enviarSinal).toHaveBeenCalledTimes(ofertasAntes);

    await conexao.desligarMicrofone();
    expect(pc.transceivers[0]?.sender.replaceTrack).toHaveBeenLastCalledWith(null);
    expect(trackLocal.stop).toHaveBeenCalledOnce();
    expect(enviarSinal).toHaveBeenCalledTimes(ofertasAntes);

    conexao.fechar();
  });

  it("gumAtrasadoAposDesligarOuFecharParaTrackSemAcoplar", async () => {
    const pc = new PeerConnectionFalsa();
    const trackTardio = new TrackFalsa("tardio-1");
    let resolverGum!: (stream: MediaStream) => void;
    const pedirMicrofone = vi.fn(
      () =>
        new Promise<MediaStream>((resolve) => {
          resolverGum = resolve;
        }),
    );

    const conexao = await criarConexaoDeVoz(visaoBase(), {
      obterCredenciais: () => Promise.resolve(CREDENCIAIS),
      enviarSinal: () => Promise.resolve(),
      criarPeerConnection: () => pc as unknown as RTCPeerConnection,
      pedirMicrofone,
      criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
    });

    const promessaMic = conexao.ligarMicrofone();
    await conexao.desligarMicrofone();
    resolverGum(new MediaStreamFalso([trackTardio]) as unknown as MediaStream);
    await promessaMic;

    expect(trackTardio.stop).toHaveBeenCalledOnce();
    expect(pc.transceivers[0]?.sender.replaceTrack).not.toHaveBeenCalledWith(trackTardio);
    conexao.fechar();
  });

  it("permissaoNegadaMantemEscuta", async () => {
    const pc = new PeerConnectionFalsa();
    const trackRemota = new TrackFalsa("remota-1");
    const audio = criarElementoAudioFalso();

    const conexao = await criarConexaoDeVoz(visaoBase(), {
      obterCredenciais: () => Promise.resolve(CREDENCIAIS),
      enviarSinal: () => Promise.resolve(),
      criarPeerConnection: () => pc as unknown as RTCPeerConnection,
      pedirMicrofone: () => Promise.reject(new DOMException("Permissão negada", "NotAllowedError")),
      criarElementoAudio: () => audio as unknown as HTMLAudioElement,
    });

    pc.ontrack?.({ track: trackRemota as unknown as MediaStreamTrack, streams: [] } as unknown as RTCTrackEvent);
    expect(conexao.fluxoRemoto.getTracks()).toHaveLength(1);

    await expect(conexao.ligarMicrofone()).rejects.toThrow();
    expect(pc.close).not.toHaveBeenCalled();
    expect(conexao.fluxoRemoto.getTracks()).toHaveLength(1);
    expect(audio.muted).toBe(false);

    conexao.fechar();
  });

  it("autoplayRecusadoOfereceGesto", async () => {
    const pc = new PeerConnectionFalsa();
    const trackRemota = new TrackFalsa("remota-2");
    const aoBloquearReproducao = vi.fn<(bloqueado: boolean) => void>();
    const aoOuvir = vi.fn(() => Promise.resolve());
    const audio = criarElementoAudioFalso();
    audio.play
      .mockRejectedValueOnce(new DOMException("Autoplay bloqueado", "NotAllowedError"))
      .mockResolvedValueOnce(undefined);

    const conexao = await criarConexaoDeVoz(visaoBase(), {
      obterCredenciais: () => Promise.resolve(CREDENCIAIS),
      enviarSinal: () => Promise.resolve(),
      aoBloquearReproducao,
      aoOuvir,
      criarPeerConnection: () => pc as unknown as RTCPeerConnection,
      pedirMicrofone: () => Promise.resolve(new MediaStreamFalso() as unknown as MediaStream),
      criarElementoAudio: () => audio as unknown as HTMLAudioElement,
    });

    pc.ontrack?.({ track: trackRemota as unknown as MediaStreamTrack, streams: [] } as unknown as RTCTrackEvent);
    await vi.waitFor(() => {
      expect(aoBloquearReproducao).toHaveBeenCalledWith(true);
    });

    await conexao.ouvir();
    expect(audio.play).toHaveBeenCalledTimes(2);
    expect(aoOuvir).toHaveBeenCalledOnce();
    expect(aoBloquearReproducao).toHaveBeenLastCalledWith(false);

    conexao.fechar();
  });

  it("glareEducadoFazRollback", async () => {
    const pc = new PeerConnectionFalsa();
    const sinaisEnviados: SinalDeVoz[] = [];

    const conexao = await criarConexaoDeVoz(visaoBase({ educado: true }), {
      obterCredenciais: () => Promise.resolve(CREDENCIAIS),
      enviarSinal: (sinal) => {
        sinaisEnviados.push(sinal);
        return Promise.resolve();
      },
      criarPeerConnection: () => pc as unknown as RTCPeerConnection,
      criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
    });

    pc.onnegotiationneeded?.();
    await vi.waitFor(() => {
      expect(pc.signalingState).toBe("have-local-offer");
    });

    await conexao.receberSinal({
      descricao: { type: "offer", sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n" },
    });

    expect(pc.setRemoteDescription).toHaveBeenCalledWith({
      type: "offer",
      sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n",
    });
    expect(pc.signalingState).toBe("stable");
    expect(sinaisEnviados.some((s) => "descricao" in s && s.descricao?.type === "answer")).toBe(true);

    conexao.fechar();
  });

  it("glareNaoEducadoIgnoraOfertaECandidatoDaOfertaIgnorada", async () => {
    const pc = new PeerConnectionFalsa();
    pc.addIceCandidate.mockRejectedValueOnce(new Error("Invalid candidate for ignored offer"));

    const conexao = await criarConexaoDeVoz(visaoBase({ educado: false }), {
      obterCredenciais: () => Promise.resolve(CREDENCIAIS),
      enviarSinal: () => Promise.resolve(),
      criarPeerConnection: () => pc as unknown as RTCPeerConnection,
      criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
    });

    pc.onnegotiationneeded?.();
    await vi.waitFor(() => {
      expect(pc.signalingState).toBe("have-local-offer");
    });

    await conexao.receberSinal({
      descricao: { type: "offer", sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n" },
    });
    expect(pc.setRemoteDescription).not.toHaveBeenCalled();

    await expect(
      conexao.receberSinal({ candidato: { candidate: "candidate:1 1 udp 1 0.0.0.0 9 typ host" } }),
    ).resolves.toBeUndefined();

    conexao.fechar();
  });

  it("silenciarOutroAtuaApenasLocalmenteSemInterromperFluxoRemoto", async () => {
    const pc = new PeerConnectionFalsa();
    const trackRemota = new TrackFalsa("remota-3");
    const audio = criarElementoAudioFalso();

    const conexao = await criarConexaoDeVoz(visaoBase(), {
      obterCredenciais: () => Promise.resolve(CREDENCIAIS),
      enviarSinal: () => Promise.resolve(),
      criarPeerConnection: () => pc as unknown as RTCPeerConnection,
      criarElementoAudio: () => audio as unknown as HTMLAudioElement,
    });

    pc.ontrack?.({ track: trackRemota as unknown as MediaStreamTrack, streams: [] } as unknown as RTCTrackEvent);
    conexao.silenciarOutro(true);
    expect(audio.muted).toBe(true);
    expect(trackRemota.enabled).toBe(true);

    conexao.silenciarOutro(false);
    expect(audio.muted).toBe(false);
    conexao.fechar();
  });

  it("educadoAdotaTransceiverDaOfertaSemDuplicar", async () => {
    const pc = new PeerConnectionFalsa();
    const trackRemota = new TrackFalsa("remota-educado");
    const trackLocal = new TrackFalsa("local-educado");
    const transceiverRemoto = {
      mid: "0",
      direction: "recvonly" as RTCRtpTransceiverDirection,
      receiver: { track: { kind: "audio" } },
      sender: {
        track: null as TrackFalsa | null,
        replaceTrack: vi.fn((track: MediaStreamTrack | null) => {
          transceiverRemoto.sender.track = track as unknown as TrackFalsa | null;
          return Promise.resolve();
        }),
      },
    };
    pc.setRemoteDescription.mockImplementationOnce((desc: RTCSessionDescriptionInit) => {
      pc.remoteDescription = desc;
      pc.signalingState = "have-remote-offer";
      pc.transceivers.push(transceiverRemoto);
      pc.ontrack?.({
        track: trackRemota as unknown as MediaStreamTrack,
        transceiver: transceiverRemoto as unknown as RTCRtpTransceiver,
        streams: [],
      } as unknown as RTCTrackEvent);
      return Promise.resolve();
    });

    const conexao = await criarConexaoDeVoz(visaoBase({ educado: true }), {
      obterCredenciais: () => Promise.resolve(CREDENCIAIS),
      enviarSinal: () => Promise.resolve(),
      criarPeerConnection: () => pc as unknown as RTCPeerConnection,
      pedirMicrofone: () => Promise.resolve(new MediaStreamFalso([trackLocal]) as unknown as MediaStream),
      criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
    });

    expect(pc.addTransceiver).not.toHaveBeenCalled();

    await conexao.receberSinal({
      descricao: { type: "offer", sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n" },
    });

    expect(transceiverRemoto.direction).toBe("sendrecv");
    expect(pc.addTransceiver).not.toHaveBeenCalled();

    await conexao.ligarMicrofone();
    expect(pc.addTransceiver).not.toHaveBeenCalled();
    expect(transceiverRemoto.sender.replaceTrack).toHaveBeenCalledWith(trackLocal);

    conexao.fechar();
  });

  it("ouvirComPlayPendenteLiberaBotaoEReexibeSeRejeitarDepois", async () => {
    const pc = new PeerConnectionFalsa();
    const trackRemota = new TrackFalsa("remota-pendente");
    const aoBloquearReproducao = vi.fn<(bloqueado: boolean) => void>();
    let rejeitarPlayTardio!: (erro: Error) => void;
    const audio = criarElementoAudioFalso();
    audio.play.mockRejectedValueOnce(new DOMException("Autoplay bloqueado", "NotAllowedError")).mockImplementationOnce(
      () =>
        new Promise<void>((_resolve, reject) => {
          rejeitarPlayTardio = reject;
        }),
    );

    const conexao = await criarConexaoDeVoz(visaoBase(), {
      obterCredenciais: () => Promise.resolve(CREDENCIAIS),
      enviarSinal: () => Promise.resolve(),
      criarPeerConnection: () => pc as unknown as RTCPeerConnection,
      criarElementoAudio: () => audio as unknown as HTMLAudioElement,
      aoBloquearReproducao,
    });

    pc.ontrack?.({ track: trackRemota as unknown as MediaStreamTrack, streams: [] } as unknown as RTCTrackEvent);
    await vi.waitFor(() => {
      expect(aoBloquearReproducao).toHaveBeenCalledWith(true);
    });

    await conexao.ouvir();
    expect(aoBloquearReproducao).toHaveBeenLastCalledWith(false);

    rejeitarPlayTardio(new DOMException("Falha tardia", "NotAllowedError"));
    await vi.waitFor(() => {
      expect(aoBloquearReproducao).toHaveBeenLastCalledWith(true);
    });

    conexao.fechar();
  });

  it("falhaTransitoriaDuranteTrickleIceNaoEmiteFailedSeRecuperarAntesDe1500ms", async () => {
    vi.useFakeTimers();
    try {
      const pc = new PeerConnectionFalsa();
      const estados: string[] = [];

      const conexao = await criarConexaoDeVoz(visaoBase(), {
        obterCredenciais: () => Promise.resolve(CREDENCIAIS),
        enviarSinal: () => Promise.resolve(),
        criarPeerConnection: () => pc as unknown as RTCPeerConnection,
        criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
        aoMudarEstadoConexao: (estado) => {
          estados.push(estado);
        },
      });

      pc.connectionState = "failed";
      pc.iceConnectionState = "failed";
      pc.onconnectionstatechange?.();
      pc.oniceconnectionstatechange?.();

      vi.advanceTimersByTime(1000);
      expect(estados).not.toContain("failed");

      pc.iceConnectionState = "checking";
      pc.oniceconnectionstatechange?.();
      pc.connectionState = "connecting";
      pc.onconnectionstatechange?.();
      pc.iceConnectionState = "connected";
      pc.oniceconnectionstatechange?.();
      pc.connectionState = "connected";
      pc.onconnectionstatechange?.();

      vi.advanceTimersByTime(2000);
      expect(estados).not.toContain("failed");
      expect(estados).toContain("connected");

      conexao.fechar();
    } finally {
      vi.useRealTimers();
    }
  });

  it("falhaPersistenteEmiteFailedUmaUnicaVezApos1500ms", async () => {
    vi.useFakeTimers();
    try {
      const pc = new PeerConnectionFalsa();
      const estados: string[] = [];

      const conexao = await criarConexaoDeVoz(visaoBase(), {
        obterCredenciais: () => Promise.resolve(CREDENCIAIS),
        enviarSinal: () => Promise.resolve(),
        criarPeerConnection: () => pc as unknown as RTCPeerConnection,
        criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
        aoMudarEstadoConexao: (estado) => {
          estados.push(estado);
        },
      });

      pc.connectionState = "failed";
      pc.iceConnectionState = "failed";
      pc.onconnectionstatechange?.();
      pc.oniceconnectionstatechange?.();

      vi.advanceTimersByTime(1499);
      expect(estados.filter((e) => e === "failed")).toHaveLength(0);

      vi.advanceTimersByTime(1);
      expect(estados.filter((e) => e === "failed")).toHaveLength(1);

      conexao.fechar();
    } finally {
      vi.useRealTimers();
    }
  });

  it("fecharAntesDe1500msCancelaFalhaPendente", async () => {
    vi.useFakeTimers();
    try {
      const pc = new PeerConnectionFalsa();
      const estados: string[] = [];

      const conexao = await criarConexaoDeVoz(visaoBase(), {
        obterCredenciais: () => Promise.resolve(CREDENCIAIS),
        enviarSinal: () => Promise.resolve(),
        criarPeerConnection: () => pc as unknown as RTCPeerConnection,
        criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
        aoMudarEstadoConexao: (estado) => {
          estados.push(estado);
        },
      });

      pc.connectionState = "failed";
      pc.iceConnectionState = "failed";
      pc.onconnectionstatechange?.();

      vi.advanceTimersByTime(500);
      conexao.fechar();
      vi.advanceTimersByTime(2000);

      expect(estados).not.toContain("failed");
    } finally {
      vi.useRealTimers();
    }
  });

  it.each([
    ["somenteRelayVaiParaOPeerConnection", true, "relay"],
    ["semExigenciaUsaOPadrao", false, "all"],
  ] as const)("%s", async (_nome, somenteRelay, politica) => {
    const criarPeerConnection = vi.fn<(config: RTCConfiguration) => RTCPeerConnection>(
      () => new PeerConnectionFalsa() as unknown as RTCPeerConnection,
    );

    const conexao = await criarConexaoDeVoz(visaoBase(), {
      obterCredenciais: () => Promise.resolve({ ...CREDENCIAIS, somenteRelay }),
      enviarSinal: () => Promise.resolve(),
      criarPeerConnection,
      criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
    });

    expect(criarPeerConnection).toHaveBeenCalledExactlyOnceWith({
      iceServers: CREDENCIAIS.iceServers,
      iceTransportPolicy: politica,
    });
    conexao.fechar();
  });

  it("somenteRelaySemServidorNaoAbreConexao", async () => {
    const criarPeerConnection = vi.fn<(config: RTCConfiguration) => RTCPeerConnection>(
      () => new PeerConnectionFalsa() as unknown as RTCPeerConnection,
    );

    await expect(
      criarConexaoDeVoz(visaoBase(), {
        obterCredenciais: () => Promise.resolve({ iceServers: [], ttlSegundos: 600, somenteRelay: true }),
        enviarSinal: () => Promise.resolve(),
        criarPeerConnection,
        criarElementoAudio: () => criarElementoAudioFalso() as unknown as HTMLAudioElement,
      }),
    ).rejects.toThrow("Relay exigido sem servidor TURN.");
    expect(criarPeerConnection).not.toHaveBeenCalled();
  });

  it("analisarSinalRecebidoRejeitaMistoEAceitaCandidatoNulo", () => {
    expect(
      analisarSinalRecebido({
        chamadaId: CHAMADA_ID,
        negociacao: 1,
        candidato: null,
      }),
    ).toEqual({
      chamadaId: CHAMADA_ID,
      negociacao: 1,
      candidato: null,
    });

    expect(
      analisarSinalRecebido({
        chamadaId: CHAMADA_ID,
        negociacao: 1,
        descricao: { type: "offer", sdp: "v=0" },
        candidato: { candidate: "cand" },
      }),
    ).toBeNull();

    expect(
      analisarSinalRecebido({
        chamadaId: "nao-e-uuid",
        negociacao: 1,
        candidato: null,
      }),
    ).toBeNull();
  });
});
