// As etapas da tela da fila, como máquina pura: o que chega (evento SSE, GET, resposta de um pedido)
// e o que a pessoa pede viram a próxima etapa. Os efeitos (pedir o assento, sair, navegar) ficam na
// tela, que só os dispara na entrada da etapa: o assento é pedido uma vez por par, mesmo que o
// fila.pareado chegue repetido ou junto com o GET da reconexão.

import type { EstadoNaFila } from "../../api/fila";

export type EtapaDaFila =
  | { tipo: "naFila"; estado: EstadoNaFila }
  /** Par encontrado; o pedido do assento sai na entrada desta etapa. */
  | { tipo: "pareado"; encontroId: string }
  /** O pedido do assento está no ar. */
  | { tipo: "abrindo"; encontroId: string }
  | { tipo: "foraDaFila"; motivo: "saiu" | "assentoPerdido" | null }
  /** Pedido para voltar à fila no ar. */
  | { tipo: "entrando" }
  /** Pedido para sair no ar; guarda o estado para voltar a ele se falhar. */
  | { tipo: "saindo"; estado: EstadoNaFila };

export type EventoDaFila =
  | { tipo: "recebeuEstado"; estado: EstadoNaFila }
  | { tipo: "recebeuPareado"; encontroId: string }
  | { tipo: "leuForaDaFila" }
  | { tipo: "pediuAssento" }
  /** `fila` é o GET feito depois da falha; "semResposta" quando nem ele respondeu. */
  | { tipo: "assentoFalhou"; fila: EstadoNaFila | null | "semResposta" }
  | { tipo: "pediuSair" }
  | { tipo: "saiu" }
  | { tipo: "sairFalhou" }
  | { tipo: "pediuEntrar" };

/** O estado vindo do servidor vira etapa: PAREADO já é o par. */
function etapaDoEstado(estado: EstadoNaFila): EtapaDaFila {
  return estado.situacao === "PAREADO" && estado.encontroId !== null
    ? { tipo: "pareado", encontroId: estado.encontroId }
    : { tipo: "naFila", estado };
}

/** A etapa inicial, pelo GET do loader. */
export function etapaInicial(fila: EstadoNaFila | null): EtapaDaFila {
  return fila === null ? { tipo: "foraDaFila", motivo: null } : etapaDoEstado(fila);
}

/** Evento sem efeito na etapa devolve a mesma referência. */
export function avancar(e: EtapaDaFila, ev: EventoDaFila): EtapaDaFila {
  switch (e.tipo) {
    case "naFila":
    case "entrando":
    case "foraDaFila":
      return deFora(e, ev);
    case "pareado":
      return doPareado(e, ev);
    // Com o pedido do assento no ar, nada que chega muda a etapa: a resposta dele (e o GET que vem
    // depois de uma falha) decide, e um estado lido no meio do caminho só criaria corrida.
    case "abrindo":
      return ev.tipo === "assentoFalhou" ? depoisDoAssento(e, ev.fila) : e;
    case "saindo":
      if (ev.tipo === "saiu") {
        return { tipo: "foraDaFila", motivo: "saiu" };
      }
      return ev.tipo === "sairFalhou" ? { tipo: "naFila", estado: e.estado } : e;
  }
}

/** Esperando, entrando ou fora: o servidor manda, e a pessoa pode sair ou voltar. */
function deFora(
  e: Extract<EtapaDaFila, { tipo: "naFila" | "entrando" | "foraDaFila" }>,
  ev: EventoDaFila,
): EtapaDaFila {
  switch (ev.tipo) {
    case "recebeuEstado":
      return etapaDoEstado(ev.estado);
    case "recebeuPareado":
      return { tipo: "pareado", encontroId: ev.encontroId };
    case "leuForaDaFila":
      return e.tipo === "foraDaFila" ? e : { tipo: "foraDaFila", motivo: null };
    case "pediuSair":
      return e.tipo === "naFila" ? { tipo: "saindo", estado: e.estado } : e;
    case "pediuEntrar":
      return e.tipo === "foraDaFila" ? { tipo: "entrando" } : e;
    // Os do assento e da saída não valem aqui.
    case "pediuAssento":
    case "assentoFalhou":
    case "saiu":
    case "sairFalhou":
      return e;
  }
}

/**
 * Pareado e parado (antes do primeiro pedido ou entre tentativas): outro PAREADO não muda nada, mas
 * o servidor pode ter desfeito o par, devolvendo a pessoa à espera ou tirando-a da fila.
 */
function doPareado(e: Extract<EtapaDaFila, { tipo: "pareado" }>, ev: EventoDaFila): EtapaDaFila {
  switch (ev.tipo) {
    case "pediuAssento":
      return { tipo: "abrindo", encontroId: e.encontroId };
    case "recebeuEstado":
      return ev.estado.situacao === "PAREADO" ? e : { tipo: "naFila", estado: ev.estado };
    case "leuForaDaFila":
      return { tipo: "foraDaFila", motivo: "assentoPerdido" };
    case "recebeuPareado":
    case "assentoFalhou":
    case "pediuSair":
    case "saiu":
    case "sairFalhou":
    case "pediuEntrar":
      return e;
  }
}

/** O assento falhou: o GET diz se ainda há par, se voltou a esperar ou se saiu da fila. */
function depoisDoAssento(
  e: Extract<EtapaDaFila, { tipo: "abrindo" }>,
  fila: EstadoNaFila | null | "semResposta",
): EtapaDaFila {
  if (fila === "semResposta") {
    return { tipo: "pareado", encontroId: e.encontroId };
  }
  return fila === null ? { tipo: "foraDaFila", motivo: "assentoPerdido" } : etapaDoEstado(fila);
}
