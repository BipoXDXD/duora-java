import { describe, expect, it } from "vitest";
import { codificarWav } from "./wav";

function lerBlob(blob: Blob): Promise<ArrayBuffer> {
  if (typeof blob.arrayBuffer === "function") {
    return blob.arrayBuffer();
  }
  return new Promise((resolve, reject) => {
    const leitor = new FileReader();
    leitor.onload = () => {
      if (leitor.result instanceof ArrayBuffer) resolve(leitor.result);
      else reject(new Error("Falha ao ler Blob"));
    };
    leitor.onerror = () => {
      reject(new Error("Falha ao ler Blob"));
    };
    leitor.readAsArrayBuffer(blob);
  });
}

describe("WAV de denúncia", () => {
  it("umSegundoDePcmTemHeaderMono16k16bitEAsAmostrasOriginais", async () => {
    const amostras = new Int16Array(16_000);
    amostras[0] = -32_768;
    amostras[1] = 32_767;
    amostras[15_999] = 1_234;
    const blob = codificarWav(amostras);
    const bytes = new Uint8Array(await lerBlob(blob));
    const view = new DataView(bytes.buffer);
    expect(bytes).toHaveLength(32_044);
    expect(Array.from(bytes.slice(0, 4))).toEqual([82, 73, 70, 70]); // RIFF
    expect(Array.from(bytes.slice(8, 12))).toEqual([87, 65, 86, 69]); // WAVE
    expect(Array.from(bytes.slice(12, 16))).toEqual([102, 109, 116, 32]); // fmt
    expect(view.getUint32(4, true)).toBe(32_036);
    expect(view.getUint16(20, true)).toBe(1); // PCM
    expect(view.getUint16(22, true)).toBe(1); // mono
    expect(view.getUint32(24, true)).toBe(16_000);
    expect(view.getUint32(28, true)).toBe(32_000);
    expect(view.getUint16(32, true)).toBe(2);
    expect(view.getUint16(34, true)).toBe(16);
    expect(Array.from(bytes.slice(36, 40))).toEqual([100, 97, 116, 97]); // data
    expect(view.getUint32(40, true)).toBe(32_000);
    expect(view.getInt16(44, true)).toBe(-32_768);
    expect(view.getInt16(46, true)).toBe(32_767);
    expect(view.getInt16(32_042, true)).toBe(1_234);
  });

  it("sessentaSegundosCabemNoLimiteDeDoisMilhoesDeBytes", () => {
    const blob = codificarWav(new Int16Array(960_000));
    expect(blob.size).toBe(1_920_044);
    expect(blob.size).toBeLessThanOrEqual(2_000_000);
  });
});
