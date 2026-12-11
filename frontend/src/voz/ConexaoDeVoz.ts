// Conexão WebRTC 1:1 somente áudio com captura voluntária e perfect negotiation.

import { obterCredenciaisTurn, sinalizarChamada } from "./api";
import type { ConexaoDeVoz, OpcoesConexaoDeVoz, SinalDeVoz, VisaoDaChamada } from "./tipos";

const JANELA_RECUPERACAO_FALHA_MS = 1_500;

function criarFluxoVazio(): MediaStream {
  return new MediaStream();
}

function criarAudioPadrao(): HTMLAudioElement | null {
  if (typeof Audio !== "undefined") {
    return new Audio();
  }
  if (typeof document !== "undefined") {
    return document.createElement("audio");
  }
  return null;
}

function serializarPorFila(): <T>(tarefa: () => Promise<T>) => Promise<T> {
  let cauda: Promise<unknown> = Promise.resolve();
  return <T>(tarefa: () => Promise<T>): Promise<T> => {
    const execucao = cauda.then(tarefa, tarefa);
    cauda = execucao.then(
      () => undefined,
      () => undefined,
    );
    return execucao;
  };
}

function obterGetUserMedia(): (() => Promise<MediaStream>) | null {
  if (typeof navigator === "undefined") return null;
  const dispositivos = navigator.mediaDevices as MediaDevices | undefined;
  if (dispositivos === undefined || typeof dispositivos.getUserMedia !== "function") {
    return null;
  }
  return () => dispositivos.getUserMedia({ audio: true });
}

export async function criarConexaoDeVoz(visao: VisaoDaChamada, opcoes: OpcoesConexaoDeVoz = {}): Promise<ConexaoDeVoz> {
  const fabricaPc =
    opcoes.criarPeerConnection ??
    (typeof RTCPeerConnection !== "undefined" ? (config: RTCConfiguration) => new RTCPeerConnection(config) : null);
  if (fabricaPc === null) {
    throw new Error("WebRTC indisponível neste navegador.");
  }

  const estado = {
    fechada: false,
    silenciado: false,
    makingOffer: false,
    ignoreOffer: false,
    isSettingRemoteAnswerPending: false,
    geracaoCaptura: 0,
    trackLocal: null as MediaStreamTrack | null,
  };

  const obterCredenciais = opcoes.obterCredenciais ?? (() => obterCredenciaisTurn(visao.chamadaId, visao.negociacao));
  const enviarSinal =
    opcoes.enviarSinal ?? ((sinal: SinalDeVoz) => sinalizarChamada(visao.chamadaId, visao.negociacao, sinal));

  const estaFechada = (): boolean => estado.fechada;

  const credenciais = await obterCredenciais();
  if (estaFechada()) {
    throw new Error("Conexão encerrada antes de abrir transporte.");
  }

  if (credenciais.somenteRelay && credenciais.iceServers.length === 0) {
    throw new Error("Relay exigido sem servidor TURN.");
  }

  const pc = fabricaPc({
    iceServers: credenciais.iceServers,
    iceTransportPolicy: credenciais.somenteRelay ? "relay" : "all",
  });
  const fluxoRemoto = criarFluxoVazio();
  const audio = opcoes.criarElementoAudio ? opcoes.criarElementoAudio() : criarAudioPadrao();
  if (audio !== null) {
    audio.autoplay = true;
    audio.muted = estado.silenciado;
    audio.srcObject = fluxoRemoto;
  }

  let transceiver: RTCRtpTransceiver | null = visao.educado
    ? null
    : pc.addTransceiver("audio", { direction: "sendrecv" });
  const enfileirar = serializarPorFila();

  function adotarTransceiver(candidato: RTCRtpTransceiver | null | undefined): void {
    if (transceiver !== null || candidato === null || candidato === undefined) {
      return;
    }
    if (candidato.direction !== "sendrecv") {
      candidato.direction = "sendrecv";
    }
    transceiver = candidato;
  }

  async function tentarReproduzir(comGesto: boolean): Promise<void> {
    if (estaFechada()) return;
    let bloqueado = false;
    if (audio !== null && fluxoRemoto.getTracks().length > 0) {
      if (comGesto) {
        const promessaPlay = audio.play();
        void promessaPlay.catch(() => {
          if (!estaFechada()) {
            opcoes.aoBloquearReproducao?.(true);
          }
        });
        let timerId: ReturnType<typeof setTimeout> | undefined;
        try {
          await Promise.race([
            promessaPlay,
            new Promise<void>((resolve) => {
              timerId = setTimeout(resolve, 50);
            }),
          ]);
        } catch {
          bloqueado = true;
        } finally {
          if (timerId !== undefined) {
            clearTimeout(timerId);
          }
        }
      } else {
        try {
          await audio.play();
        } catch {
          bloqueado = true;
        }
      }
    }
    if (comGesto && opcoes.aoOuvir !== undefined) {
      void opcoes.aoOuvir().catch(() => {
        if (!estaFechada()) {
          opcoes.aoBloquearReproducao?.(true);
        }
      });
    }
    if (!estaFechada()) {
      opcoes.aoBloquearReproducao?.(bloqueado);
    }
  }

  pc.ontrack = (evento) => {
    if (estado.fechada) return;
    adotarTransceiver(evento.transceiver);
    const track = evento.track;
    const jaExiste = fluxoRemoto.getTracks().some((t) => t.id === track.id);
    if (!jaExiste) {
      fluxoRemoto.addTrack(track);
    }
    if (audio !== null && audio.srcObject !== fluxoRemoto) {
      audio.srcObject = fluxoRemoto;
    }
    opcoes.aoMudarAudioRemoto?.(fluxoRemoto);
    void tentarReproduzir(false);
  };

  pc.onicecandidate = (evento) => {
    if (estado.fechada) return;
    const candidato = evento.candidate ? evento.candidate.toJSON() : null;
    void enviarSinal({ candidato }).catch((erro: unknown) => {
      if (!estado.fechada) {
        opcoes.aoFalhar?.(erro);
      }
    });
  };

  pc.onnegotiationneeded = () => {
    void enfileirar(async () => {
      if (estaFechada()) return;
      try {
        estado.makingOffer = true;
        await pc.setLocalDescription();
        const local = pc.localDescription;
        if (estaFechada() || local === null) return;
        const tipo = local.type;
        if (tipo !== "offer" && tipo !== "answer") return;
        await enviarSinal({
          descricao: { type: tipo, sdp: local.sdp },
        });
      } catch (erro) {
        if (!estaFechada()) {
          opcoes.aoFalhar?.(erro);
        }
      } finally {
        estado.makingOffer = false;
      }
    });
  };

  let timerFalha: ReturnType<typeof setTimeout> | null = null;

  function cancelarFalhaPendente(): void {
    if (timerFalha !== null) {
      clearTimeout(timerFalha);
      timerFalha = null;
    }
  }

  function agendarFalha(): void {
    if (timerFalha !== null || estado.fechada) {
      return;
    }
    timerFalha = setTimeout(() => {
      timerFalha = null;
      if (!estado.fechada && (pc.connectionState === "failed" || pc.iceConnectionState === "failed")) {
        opcoes.aoMudarEstadoConexao?.("failed");
      }
    }, JANELA_RECUPERACAO_FALHA_MS);
  }

  pc.onconnectionstatechange = () => {
    if (estado.fechada) return;
    if (pc.connectionState === "failed") {
      agendarFalha();
      return;
    }
    if (pc.connectionState === "connecting" || pc.connectionState === "connected") {
      cancelarFalhaPendente();
    }
    opcoes.aoMudarEstadoConexao?.(pc.connectionState);
  };
  pc.oniceconnectionstatechange = () => {
    if (estado.fechada) return;
    if (pc.iceConnectionState === "failed") {
      agendarFalha();
    } else if (pc.iceConnectionState === "checking") {
      cancelarFalhaPendente();
    } else if (pc.iceConnectionState === "connected" || pc.iceConnectionState === "completed") {
      cancelarFalhaPendente();
      opcoes.aoMudarEstadoConexao?.("connected");
    }
  };

  async function receberSinal(sinal: SinalDeVoz): Promise<void> {
    await enfileirar(async () => {
      if (estado.fechada) return;
      if ("descricao" in sinal && sinal.descricao !== undefined) {
        const descricao = sinal.descricao;
        const prontoParaOferta =
          !estado.makingOffer && (pc.signalingState === "stable" || estado.isSettingRemoteAnswerPending);
        const colisao = descricao.type === "offer" && !prontoParaOferta;
        estado.ignoreOffer = !visao.educado && colisao;
        if (estado.ignoreOffer) {
          return;
        }
        estado.isSettingRemoteAnswerPending = descricao.type === "answer";
        try {
          await pc.setRemoteDescription(descricao);
        } finally {
          estado.isSettingRemoteAnswerPending = false;
        }
        if (estaFechada()) return;
        if (descricao.type === "offer") {
          if (transceiver === null && typeof pc.getTransceivers === "function") {
            adotarTransceiver(pc.getTransceivers().find((t) => t.receiver.track.kind === "audio"));
          }
          await pc.setLocalDescription();
          const local = pc.localDescription;
          if (estaFechada() || local === null) return;
          const tipo = local.type;
          if (tipo !== "offer" && tipo !== "answer") return;
          await enviarSinal({
            descricao: { type: tipo, sdp: local.sdp },
          });
        }
      } else if ("candidato" in sinal) {
        try {
          await pc.addIceCandidate(sinal.candidato ?? null);
        } catch (erro) {
          if (!estado.ignoreOffer && !estaFechada()) {
            throw erro;
          }
        }
      }
    });
  }

  async function ligarMicrofone(): Promise<void> {
    if (estaFechada()) return;
    const pedir = opcoes.pedirMicrofone ?? obterGetUserMedia();
    if (pedir === null) {
      throw new DOMException("Microfone indisponível neste navegador.", "NotSupportedError");
    }

    const geracao = ++estado.geracaoCaptura;
    const stream = await pedir();
    if (estaFechada() || geracao !== estado.geracaoCaptura) {
      for (const track of stream.getTracks()) {
        track.stop();
      }
      return;
    }

    const [track] = stream.getAudioTracks();
    if (track === undefined) {
      for (const item of stream.getTracks()) {
        item.stop();
      }
      throw new Error("Nenhuma faixa de áudio disponível.");
    }

    if (transceiver === null) {
      transceiver = pc.addTransceiver("audio", { direction: "sendrecv" });
    }
    const alvoTransceiver = transceiver;
    try {
      await alvoTransceiver.sender.replaceTrack(track);
    } catch (erro) {
      track.stop();
      throw erro;
    }

    if (estaFechada() || geracao !== estado.geracaoCaptura) {
      track.stop();
      await alvoTransceiver.sender.replaceTrack(null).catch(() => undefined);
      return;
    }
    estado.trackLocal = track;
  }

  async function desligarMicrofone(): Promise<void> {
    estado.geracaoCaptura += 1;
    const atual = estado.trackLocal;
    estado.trackLocal = null;
    atual?.stop();
    if (transceiver !== null) {
      await transceiver.sender.replaceTrack(null).catch(() => undefined);
    }
  }

  async function ouvir(): Promise<void> {
    if (estado.fechada) return;
    await tentarReproduzir(true);
  }

  function silenciarOutro(valor: boolean): void {
    estado.silenciado = valor;
    if (audio !== null) {
      audio.muted = valor;
    }
  }

  function fechar(): void {
    if (estado.fechada) return;
    estado.fechada = true;
    cancelarFalhaPendente();
    estado.geracaoCaptura += 1;
    const atual = estado.trackLocal;
    estado.trackLocal = null;
    atual?.stop();
    if (transceiver !== null) {
      void transceiver.sender.replaceTrack(null).catch(() => undefined);
    }
    for (const track of fluxoRemoto.getTracks()) {
      track.stop();
    }
    if (audio !== null) {
      audio.pause();
      audio.srcObject = null;
    }
    pc.ontrack = null;
    pc.onicecandidate = null;
    pc.onnegotiationneeded = null;
    pc.onconnectionstatechange = null;
    pc.oniceconnectionstatechange = null;
    pc.close();
  }

  return {
    fluxoRemoto,
    ligarMicrofone,
    desligarMicrofone,
    ouvir,
    receberSinal,
    silenciarOutro,
    fechar,
  };
}
