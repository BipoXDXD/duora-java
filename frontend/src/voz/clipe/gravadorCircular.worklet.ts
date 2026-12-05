import { BufferCircular, CAPACIDADE_AMOSTRAS_PADRAO } from "./BufferCircular";

const TAXA_ALVO = 16_000;
const LIMIAR_DISPONIBILIDADE_AMOSTRAS = 16_000;

export type PedidoAoGravador = { tipo: "snapshot"; pedidoId: number } | { tipo: "descartar" };

export type RespostaDoGravador =
  | { tipo: "disponibilidade"; temAudio: boolean }
  | { tipo: "snapshot"; pedidoId: number; amostras: Int16Array }
  | { tipo: "descartado" };

function paraInt16(amostra: number): number {
  const limitada = Math.max(-1, Math.min(1, amostra));
  return limitada < 0 ? Math.round(limitada * 32_768) : Math.round(limitada * 32_767);
}

/** Downmix explícito para mono e redução linear contínua para 16 kHz sem supor taxa fixa ou 128 frames. */
export class ReamostradorMono16k {
  private readonly passo: number;
  private fase = 0;
  private ultimaAmostra = 0;

  constructor(taxaEntrada: number) {
    if (!Number.isFinite(taxaEntrada) || taxaEntrada <= 0) {
      throw new RangeError("Taxa de amostragem inválida.");
    }
    this.passo = taxaEntrada / TAXA_ALVO;
  }

  processar(canais: ReadonlyArray<Float32Array>): Int16Array {
    const primeiro = canais[0];
    if (primeiro === undefined || primeiro.length === 0) {
      return new Int16Array(0);
    }
    const nFrames = primeiro.length;
    const nCanais = canais.length;

    if (this.passo === 1) {
      const saida = new Int16Array(nFrames);
      for (let i = 0; i < nFrames; i += 1) {
        let soma = 0;
        for (let c = 0; c < nCanais; c += 1) {
          soma += canais[c]?.[i] ?? 0;
        }
        saida[i] = paraInt16(soma / nCanais);
      }
      this.ultimaAmostra = (saida[nFrames - 1] ?? 0) / 32_768;
      return saida;
    }

    const mono = new Float32Array(nFrames);
    for (let i = 0; i < nFrames; i += 1) {
      let soma = 0;
      for (let c = 0; c < nCanais; c += 1) {
        soma += canais[c]?.[i] ?? 0;
      }
      mono[i] = soma / nCanais;
    }

    const estimativa = Math.ceil((nFrames - this.fase) / this.passo) + 1;
    const acumulador = new Int16Array(Math.max(0, estimativa));
    let escritas = 0;

    while (this.fase < nFrames - 1) {
      const idx0 = Math.floor(this.fase);
      const frac = this.fase - idx0;
      const s0 = idx0 < 0 ? this.ultimaAmostra : (mono[idx0] ?? 0);
      const s1 = mono[idx0 + 1] ?? s0;
      acumulador[escritas] = paraInt16(s0 + (s1 - s0) * frac);
      escritas += 1;
      this.fase += this.passo;
    }

    this.ultimaAmostra = mono[nFrames - 1] ?? 0;
    this.fase -= nFrames;
    return acumulador.subarray(0, escritas);
  }

  reiniciar(): void {
    this.fase = 0;
    this.ultimaAmostra = 0;
  }
}

interface ProcessadorWorkletBase {
  readonly port: MessagePort;
}

declare const AudioWorkletProcessor:
  | {
      new (): ProcessadorWorkletBase;
    }
  | undefined;

declare const registerProcessor:
  | ((
      name: string,
      processorCtor: new () => ProcessadorWorkletBase & {
        process(
          inputs: ReadonlyArray<ReadonlyArray<Float32Array>>,
          outputs: ReadonlyArray<ReadonlyArray<Float32Array>>,
        ): boolean;
      },
    ) => void)
  | undefined;

declare const sampleRate: number | undefined;

if (typeof AudioWorkletProcessor === "function" && typeof registerProcessor === "function") {
  const taxa = typeof sampleRate === "number" && sampleRate > 0 ? sampleRate : TAXA_ALVO;

  class GravadorCircularProcessor extends AudioWorkletProcessor {
    private readonly buffer = new BufferCircular(CAPACIDADE_AMOSTRAS_PADRAO);
    private readonly reamostrador = new ReamostradorMono16k(taxa);
    private disponivelNotificado = false;
    private encerrado = false;

    constructor() {
      super();
      this.port.onmessage = (evento: MessageEvent<PedidoAoGravador>) => {
        const pedido = evento.data;
        if (pedido.tipo === "snapshot") {
          const amostras = this.encerrado ? new Int16Array(0) : this.buffer.ler();
          const copia = new Int16Array(amostras);
          this.port.postMessage(
            { tipo: "snapshot", pedidoId: pedido.pedidoId, amostras: copia } satisfies RespostaDoGravador,
            [copia.buffer],
          );
          return;
        }
        this.encerrado = true;
        this.buffer.zerar();
        this.reamostrador.reiniciar();
        if (this.disponivelNotificado) {
          this.disponivelNotificado = false;
          this.port.postMessage({ tipo: "disponibilidade", temAudio: false } satisfies RespostaDoGravador);
        }
        this.port.postMessage({ tipo: "descartado" } satisfies RespostaDoGravador);
      };
    }

    process(inputs: ReadonlyArray<ReadonlyArray<Float32Array>>): boolean {
      if (this.encerrado) {
        return false;
      }
      const entrada = inputs[0];
      if (entrada !== undefined && entrada.length > 0) {
        const bloco16k = this.reamostrador.processar(entrada);
        if (bloco16k.length > 0) {
          this.buffer.escrever(bloco16k);
          const disponivel = this.buffer.quantidadeAmostras() >= LIMIAR_DISPONIBILIDADE_AMOSTRAS;
          if (disponivel !== this.disponivelNotificado) {
            this.disponivelNotificado = disponivel;
            this.port.postMessage({ tipo: "disponibilidade", temAudio: disponivel } satisfies RespostaDoGravador);
          }
        }
      }
      return true;
    }
  }

  registerProcessor("gravador-circular", GravadorCircularProcessor);
}
