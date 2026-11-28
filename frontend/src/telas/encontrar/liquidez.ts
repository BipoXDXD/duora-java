// Textos do movimento da fila: horários com mais gente, espera típica, posição na espera por vaga e
// tempo na fila. Os números chegam prontos da API; aqui só viram frase.

/** "a", "a e b" ou "a, b e c". */
function emLista(itens: string[]): string {
  if (itens.length <= 1) {
    return itens.join("");
  }
  return `${itens.slice(0, -1).join(", ")} e ${itens[itens.length - 1] ?? ""}`;
}

function minutos(n: number): string {
  return n < 1 ? "menos de 1 min" : `cerca de ${String(n)} min`;
}

/** null sem dado: a tela não mostra a linha. */
export function textoDasHorasDePico(horas: readonly number[]): string | null {
  if (horas.length === 0) {
    return null;
  }
  return `Horários com mais gente: ${emLista(horas.map((h) => `${String(h)}h`))}.`;
}

export function textoDaEsperaTipica(minutosDeEspera: number): string {
  return `Espera típica agora: ${minutos(minutosDeEspera)}.`;
}

/** A espera por vaga (AGUARDANDO_VAGA); sem estimativa, a última frase some. */
export function textoDaVaga(posicao: number, estimativaMinutos: number | null): string {
  const base = `Todos os encontros estão ocupados. Você é a ${String(posicao)}ª pessoa na fila.`;
  return estimativaMinutos === null ? base : `${base} Tempo estimado: ${minutos(estimativaMinutos)}.`;
}

export function textoDoTempoNaFila(segundos: number): string {
  const inteiros = Math.floor(segundos / 60);
  return inteiros < 1 ? "Na fila há menos de 1 min." : `Na fila há ${String(inteiros)} min.`;
}
