import { describe, expect, it } from "vitest";
import { BufferCircular } from "./BufferCircular";

describe("BufferCircular: somente o áudio recebido mais recente", () => {
  it("deSetentaSegundosConservaDoSegundoDezAteSessentaENove", () => {
    const buffer = new BufferCircular(960_000);
    for (let segundo = 0; segundo < 70; segundo += 1) {
      buffer.escrever(new Int16Array(16_000).fill(segundo));
    }
    const recebido = buffer.ler();
    expect(recebido).toHaveLength(960_000);
    expect(recebido[0]).toBe(10);
    expect(recebido[15_999]).toBe(10);
    expect(recebido[16_000]).toBe(11);
    expect(recebido[959_999]).toBe(69);
  });

  it("loteMaiorQueACapacidadeGuardaSomenteAFatiaFinalEmOrdem", () => {
    const buffer = new BufferCircular(4);
    buffer.escrever(new Int16Array([1, 2, 3, 4, 5, 6]));
    expect(Array.from(buffer.ler())).toEqual([3, 4, 5, 6]);
  });

  it("zerarEReusarNaoReapresentaAudioAnterior", () => {
    const buffer = new BufferCircular(4);
    buffer.escrever(new Int16Array([11, 12, 13, 14, 15]));
    buffer.zerar();
    expect(Array.from(buffer.ler())).toEqual([]);
    expect(buffer.quantidadeAmostras()).toBe(0);
    buffer.escrever(new Int16Array([101, 102]));
    expect(Array.from(buffer.ler())).toEqual([101, 102]);
  });
});
