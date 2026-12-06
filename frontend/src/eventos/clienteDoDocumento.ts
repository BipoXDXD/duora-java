// Identidade efêmera deste documento em memória RAM, compartilhada entre SSE e requisições de voz.
// Nunca persiste em storage, cookie ou IndexedDB: cada carregamento da página recebe um novo UUID.

function gerarUuid(): string {
  const cripto = globalThis.crypto;
  if (typeof cripto.randomUUID === "function") {
    return cripto.randomUUID();
  }
  const bytes = cripto.getRandomValues(new Uint8Array(16));
  bytes[6] = ((bytes[6] ?? 0) & 0x0f) | 0x40;
  bytes[8] = ((bytes[8] ?? 0) & 0x3f) | 0x80;
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

const CLIENTE_ID = gerarUuid();

export function clienteDoDocumento(): string {
  return CLIENTE_ID;
}
