// Codificador WAV PCM canônico: 16 kHz, mono (1 canal), 16 bits por amostra, little-endian.

export const TAXA_AMOSTRAGEM_WAV = 16_000;
export const CANAIS_WAV = 1;
export const BITS_POR_AMOSTRA_WAV = 16;
export const MIN_AMOSTRAS_WAV = 16_000;
export const MAX_BYTES_WAV = 2_000_000;

export function codificarWav(amostras: Int16Array): Blob {
  const tamanhoDados = amostras.length * 2;
  const buffer = new ArrayBuffer(44 + tamanhoDados);
  const view = new DataView(buffer);

  // RIFF chunk descriptor
  view.setUint8(0, 0x52); // R
  view.setUint8(1, 0x49); // I
  view.setUint8(2, 0x46); // F
  view.setUint8(3, 0x46); // F
  view.setUint32(4, 36 + tamanhoDados, true);
  view.setUint8(8, 0x57); // W
  view.setUint8(9, 0x41); // A
  view.setUint8(10, 0x56); // V
  view.setUint8(11, 0x45); // E

  // fmt sub-chunk
  view.setUint8(12, 0x66); // f
  view.setUint8(13, 0x6d); // m
  view.setUint8(14, 0x74); // t
  view.setUint8(15, 0x20); // espaço
  view.setUint32(16, 16, true); // tamanho do sub-chunk PCM
  view.setUint16(20, 1, true); // formato PCM = 1
  view.setUint16(22, CANAIS_WAV, true);
  view.setUint32(24, TAXA_AMOSTRAGEM_WAV, true);
  view.setUint32(28, TAXA_AMOSTRAGEM_WAV * CANAIS_WAV * (BITS_POR_AMOSTRA_WAV / 8), true);
  view.setUint16(32, CANAIS_WAV * (BITS_POR_AMOSTRA_WAV / 8), true);
  view.setUint16(34, BITS_POR_AMOSTRA_WAV, true);

  // data sub-chunk
  view.setUint8(36, 0x64); // d
  view.setUint8(37, 0x61); // a
  view.setUint8(38, 0x74); // t
  view.setUint8(39, 0x61); // a
  view.setUint32(40, tamanhoDados, true);

  for (let i = 0; i < amostras.length; i += 1) {
    view.setInt16(44 + i * 2, amostras[i] ?? 0, true);
  }

  return new Blob([buffer], { type: "audio/wav" });
}
