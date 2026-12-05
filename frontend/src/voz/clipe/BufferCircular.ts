// Buffer circular em memória RAM para os últimos 60 segundos de áudio recebido (16kHz mono Int16).

export const CAPACIDADE_AMOSTRAS_PADRAO = 960_000;

export class BufferCircular {
  private readonly capacidade: number;
  private readonly dados: Int16Array;
  private escrita = 0;
  private preenchido = 0;

  constructor(capacidadeAmostras: number = CAPACIDADE_AMOSTRAS_PADRAO) {
    if (!Number.isSafeInteger(capacidadeAmostras) || capacidadeAmostras <= 0) {
      throw new RangeError("Capacidade do buffer circular deve ser inteiro positivo.");
    }
    this.capacidade = capacidadeAmostras;
    this.dados = new Int16Array(capacidadeAmostras);
  }

  escrever(bloco: Int16Array): void {
    const n = bloco.length;
    if (n === 0) {
      return;
    }
    if (n >= this.capacidade) {
      this.dados.set(bloco.subarray(n - this.capacidade), 0);
      this.escrita = 0;
      this.preenchido = this.capacidade;
      return;
    }

    const espacoAteFim = this.capacidade - this.escrita;
    if (n <= espacoAteFim) {
      this.dados.set(bloco, this.escrita);
      this.escrita = (this.escrita + n) % this.capacidade;
    } else {
      this.dados.set(bloco.subarray(0, espacoAteFim), this.escrita);
      const restante = n - espacoAteFim;
      this.dados.set(bloco.subarray(espacoAteFim), 0);
      this.escrita = restante;
    }
    this.preenchido = Math.min(this.capacidade, this.preenchido + n);
  }

  ler(): Int16Array {
    if (this.preenchido === 0) {
      return new Int16Array(0);
    }
    const saida = new Int16Array(this.preenchido);
    if (this.preenchido < this.capacidade) {
      saida.set(this.dados.subarray(0, this.preenchido), 0);
      return saida;
    }
    const primeira = this.dados.subarray(this.escrita, this.capacidade);
    saida.set(primeira, 0);
    if (this.escrita > 0) {
      saida.set(this.dados.subarray(0, this.escrita), primeira.length);
    }
    return saida;
  }

  quantidadeAmostras(): number {
    return this.preenchido;
  }

  zerar(): void {
    this.dados.fill(0);
    this.escrita = 0;
    this.preenchido = 0;
  }
}
