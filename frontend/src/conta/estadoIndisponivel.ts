export type SituacaoContaIndisponivel = "SUSPENSA" | "BANIDA";

export interface DetalhesContaIndisponivel {
  situacao?: SituacaoContaIndisponivel;
  motivo?: string;
}

/** Lê `situacao` e `motivo` do corpo de um 403 `CONTA_INDISPONIVEL` (ou evento SSE) sem usar `any`. */
export function lerDetalhesContaIndisponivel(dados: unknown): DetalhesContaIndisponivel {
  if (typeof dados !== "object" || dados === null) {
    return {};
  }
  const campos = dados as Record<string, unknown>;
  const situacao = campos.situacao === "SUSPENSA" || campos.situacao === "BANIDA" ? campos.situacao : undefined;
  const motivo = typeof campos.motivo === "string" && campos.motivo.trim() !== "" ? campos.motivo : undefined;
  return {
    ...(situacao !== undefined ? { situacao } : {}),
    ...(motivo !== undefined ? { motivo } : {}),
  };
}

const CHAVE_CONTA_INDISPONIVEL = "duora:conta-indisponivel";

/**
 * Guarda temporariamente em `sessionStorage` a situação e o motivo da conta indisponível antes de
 * navegar (inclusive com recarga entre documentos de voz e casca normal), sem colocar PII na URL.
 */
export function guardarContaIndisponivel(detalhes: DetalhesContaIndisponivel): void {
  if (typeof sessionStorage === "undefined") {
    return;
  }
  try {
    sessionStorage.setItem(CHAVE_CONTA_INDISPONIVEL, JSON.stringify(detalhes));
  } catch {
    // Armazenamento indisponível não impede a navegação.
  }
}

/** Lê os últimos detalhes de conta indisponível armazenados na aba. */
export function lerContaIndisponivel(): DetalhesContaIndisponivel {
  if (typeof sessionStorage === "undefined") {
    return {};
  }
  try {
    const bruto = sessionStorage.getItem(CHAVE_CONTA_INDISPONIVEL);
    if (bruto === null) {
      return {};
    }
    const analisado: unknown = JSON.parse(bruto);
    return lerDetalhesContaIndisponivel(analisado);
  } catch {
    return {};
  }
}
