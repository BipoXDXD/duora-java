// Gerencia o buffer circular de áudio remoto dentro do AudioWorklet, exclusivamente em RAM.

import gravadorWorkletUrl from "./gravadorCircular.worklet.ts?worker&url";
import type { PedidoAoGravador, RespostaDoGravador } from "./gravadorCircular.worklet";
import { codificarWav, MAX_BYTES_WAV, MIN_AMOSTRAS_WAV } from "./wav";

export interface ClipeDeVoz {
  ligar(fluxoRemoto: MediaStream): Promise<void>;
  temAudio(): boolean;
  exportarWav(): Promise<Blob>;
  descartar(): void;
}

export interface ClipeDeVozControlavel extends ClipeDeVoz {
  resumir(): Promise<void>;
  protecaoAtiva(): boolean;
}

export interface OpcoesClipeDeVoz {
  aoMudarDisponibilidade?: (temAudio: boolean) => void;
  aoSuspender?: (suspenso: boolean) => void;
  criarAudioContext?: () => AudioContext;
  criarWorkletNode?: (ctx: AudioContext, nome: string) => AudioWorkletNode;
}

function criarAudioContextPadrao(): AudioContext {
  try {
    return new AudioContext({ sampleRate: 16_000 });
  } catch {
    return new AudioContext();
  }
}

export function criarClipeDeVoz(opcoes: OpcoesClipeDeVoz = {}): ClipeDeVozControlavel {
  const estado = {
    ctx: null as AudioContext | null,
    source: null as MediaStreamAudioSourceNode | null,
    worklet: null as AudioWorkletNode | null,
    ganhoZero: null as GainNode | null,
    disponivel: false,
    descartado: false,
    ativo: false,
  };
  const estaDescartado = (): boolean => estado.descartado;
  let proximoPedidoId = 1;
  let pedidoEmVoo: {
    id: number;
    resolver: (blob: Blob) => void;
    rejeitar: (erro: Error) => void;
    timer: ReturnType<typeof setTimeout>;
  } | null = null;

  function cancelarPedidoEmVoo(motivo: string): void {
    if (pedidoEmVoo === null) return;
    clearTimeout(pedidoEmVoo.timer);
    const atual = pedidoEmVoo;
    pedidoEmVoo = null;
    atual.rejeitar(new Error(motivo));
  }

  function limparNos(): void {
    if (estado.worklet !== null) {
      estado.worklet.port.onmessage = null;
      estado.worklet.disconnect();
      estado.worklet = null;
    }
    if (estado.source !== null) {
      estado.source.disconnect();
      estado.source = null;
    }
    if (estado.ganhoZero !== null) {
      estado.ganhoZero.disconnect();
      estado.ganhoZero = null;
    }
    if (estado.ctx !== null) {
      estado.ctx.onstatechange = null;
      const atual = estado.ctx;
      estado.ctx = null;
      void atual.close().catch(() => undefined);
    }
  }

  async function ligar(fluxoRemoto: MediaStream): Promise<void> {
    if (estaDescartado()) return;
    if (
      opcoes.criarAudioContext === undefined &&
      (typeof AudioContext === "undefined" || typeof AudioWorkletNode === "undefined")
    ) {
      estado.ativo = false;
      return;
    }

    limparNos();
    const novoCtx = opcoes.criarAudioContext ? opcoes.criarAudioContext() : criarAudioContextPadrao();
    estado.ctx = novoCtx;

    const notificarSuspensao = () => {
      if (!estaDescartado()) {
        opcoes.aoSuspender?.(novoCtx.state === "suspended");
      }
    };
    novoCtx.onstatechange = notificarSuspensao;
    notificarSuspensao();

    try {
      await novoCtx.audioWorklet.addModule(gravadorWorkletUrl);
      if (estaDescartado() || estado.ctx !== novoCtx) {
        void novoCtx.close().catch(() => undefined);
        return;
      }

      const novaFonte = novoCtx.createMediaStreamSource(fluxoRemoto);
      const novoWorklet = opcoes.criarWorkletNode
        ? opcoes.criarWorkletNode(novoCtx, "gravador-circular")
        : new AudioWorkletNode(novoCtx, "gravador-circular");
      const novoGanho = novoCtx.createGain();
      novoGanho.gain.value = 0;

      novoWorklet.port.onmessage = (evento: MessageEvent<unknown>) => {
        if (estaDescartado()) return;
        const msg = evento.data as RespostaDoGravador | null;
        if (msg === null || typeof msg !== "object") return;

        if (msg.tipo === "disponibilidade") {
          estado.disponivel = msg.temAudio;
          opcoes.aoMudarDisponibilidade?.(msg.temAudio);
          return;
        }
        if (msg.tipo === "snapshot" && pedidoEmVoo !== null && msg.pedidoId === pedidoEmVoo.id) {
          clearTimeout(pedidoEmVoo.timer);
          const atual = pedidoEmVoo;
          pedidoEmVoo = null;
          if (msg.amostras.length < MIN_AMOSTRAS_WAV) {
            atual.rejeitar(new Error("Áudio insuficiente para exportação."));
            return;
          }
          const wav = codificarWav(msg.amostras);
          if (wav.size > MAX_BYTES_WAV) {
            atual.rejeitar(new Error("Áudio excedeu o limite permitido."));
            return;
          }
          atual.resolver(wav);
        }
      };

      novaFonte.connect(novoWorklet);
      novoWorklet.connect(novoGanho);
      novoGanho.connect(novoCtx.destination);

      estado.source = novaFonte;
      estado.worklet = novoWorklet;
      estado.ganhoZero = novoGanho;
      estado.ativo = true;
    } catch {
      estado.ativo = false;
      limparNos();
    }
  }

  function temAudio(): boolean {
    return !estaDescartado() && estado.disponivel;
  }

  function exportarWav(): Promise<Blob> {
    if (estaDescartado() || !estado.disponivel || estado.worklet === null) {
      return Promise.reject(new Error("Nenhum clipe de áudio disponível."));
    }
    if (pedidoEmVoo !== null) {
      return Promise.reject(new Error("Já existe uma exportação de áudio em andamento."));
    }
    const id = proximoPedidoId++;
    const noAtual = estado.worklet;
    return new Promise<Blob>((resolve, reject) => {
      const timer = setTimeout(() => {
        if (pedidoEmVoo?.id === id) {
          pedidoEmVoo = null;
          reject(new Error("Tempo esgotado ao exportar áudio."));
        }
      }, 5_000);
      pedidoEmVoo = { id, resolver: resolve, rejeitar: reject, timer };
      noAtual.port.postMessage({ tipo: "snapshot", pedidoId: id } satisfies PedidoAoGravador);
    });
  }

  function descartar(): void {
    if (estaDescartado()) return;
    estado.descartado = true;
    estado.ativo = false;
    estado.disponivel = false;
    cancelarPedidoEmVoo("Buffer de áudio descartado.");
    if (estado.worklet !== null) {
      try {
        estado.worklet.port.postMessage({ tipo: "descartar" } satisfies PedidoAoGravador);
      } catch {
        // Ignora erro se a porta já estiver fechada.
      }
    }
    limparNos();
    opcoes.aoMudarDisponibilidade?.(false);
    opcoes.aoSuspender?.(false);
  }

  async function resumir(): Promise<void> {
    const contexto = estado.ctx;
    if (estaDescartado() || contexto === null) return;
    const lerEstado = (): AudioContextState => contexto.state;
    if (lerEstado() === "suspended") {
      await contexto.resume();
      if (!estaDescartado()) {
        opcoes.aoSuspender?.(lerEstado() === "suspended");
      }
    }
  }

  return {
    ligar,
    temAudio,
    exportarWav,
    descartar,
    resumir,
    protecaoAtiva: () => !estaDescartado() && estado.ativo,
  };
}
