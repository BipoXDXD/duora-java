import { stubarFetch } from "./fetchFalso";

export interface RespostaFalsa {
  status: number;
  corpo?: unknown;
  cabecalhos?: Record<string, string>;
}

export interface PedidoFeito {
  /** "MÉTODO /caminho". */
  chave: string;
  corpo: unknown;
  cabecalhos: Record<string, string>;
}

/** Pedido que nunca recebe resposta: a tela fica em voo. */
export const EM_VOO = "em-voo";

/** Pedido que nem chega ao servidor: o fetch rejeita, como sem rede. */
export const SEM_REDE = "sem-rede";

type Roteiro = RespostaFalsa | typeof EM_VOO | typeof SEM_REDE;

function resposta({ status, corpo, cabecalhos = {} }: RespostaFalsa): Response {
  if (status === 204) {
    return new Response(null, { status, headers: cabecalhos });
  }
  const tipo = status >= 400 ? "application/problem+json" : "application/json";
  return new Response(JSON.stringify(corpo ?? {}), { status, headers: { "Content-Type": tipo, ...cabecalhos } });
}

/**
 * Responde cada pedido por "MÉTODO /caminho". Uma lista responde em ordem, e o último item vale para
 * os pedidos seguintes. Guarda os pedidos feitos, com corpo e cabeçalhos, na ordem.
 */
export function prepararRespostas(roteiros: Record<string, Roteiro | Roteiro[]>): PedidoFeito[] {
  const pedidos: PedidoFeito[] = [];
  const vezes = new Map<string, number>();
  stubarFetch((entrada, opcoes) => {
    const chave = `${opcoes?.method ?? "GET"} ${typeof entrada === "string" ? entrada : "?"}`;
    pedidos.push({
      chave,
      corpo: typeof opcoes?.body === "string" ? JSON.parse(opcoes.body) : null,
      cabecalhos: { ...(opcoes?.headers as Record<string, string> | undefined) },
    });
    const roteiro = roteiros[chave];
    if (roteiro === undefined) {
      return Promise.reject(new Error(`pedido inesperado: ${chave}`));
    }
    const lista = Array.isArray(roteiro) ? roteiro : [roteiro];
    const vez = vezes.get(chave) ?? 0;
    vezes.set(chave, vez + 1);
    const atual = lista[Math.min(vez, lista.length - 1)];
    if (atual === undefined || atual === EM_VOO) {
      return new Promise<Response>(() => {});
    }
    if (atual === SEM_REDE) {
      return Promise.reject(new TypeError("Failed to fetch"));
    }
    return Promise.resolve(resposta(atual));
  });
  return pedidos;
}

/** Os pedidos de uma chave, na ordem. */
export function pedidosDe(pedidos: PedidoFeito[], chave: string): PedidoFeito[] {
  return pedidos.filter((pedido) => pedido.chave === chave);
}
