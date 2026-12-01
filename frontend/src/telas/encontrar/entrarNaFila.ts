// Entrar na fila mandando a posição só de quem consentiu. A posição é um extra: negada, sem
// resposta ou indisponível, a pessoa entra do mesmo jeito, sem coordenadas. Nada daqui loga a posição.

import { entrarNaFila, type EstadoNaFila } from "../../api/fila";
import { arredondar, obterPosicao, type ResultadoDePosicao } from "../../geo/obterPosicao";

/** Qualquer falha ao obter a posição vira entrada sem coordenadas; a falha do pedido à API rejeita. */
export async function entrarNaFilaComPosicao(
  consentida: boolean,
  obter: () => Promise<ResultadoDePosicao> = () => obterPosicao(),
): Promise<EstadoNaFila> {
  if (!consentida) {
    return entrarNaFila(null);
  }
  const resultado = await obter().catch((): ResultadoDePosicao => ({ ok: false, falha: "indisponivel" }));
  return entrarNaFila(resultado.ok ? arredondar(resultado.coordenada) : null);
}
