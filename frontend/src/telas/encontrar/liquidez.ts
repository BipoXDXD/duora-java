// Textos do movimento da fila: horários com mais gente, espera típica, posição na espera por vaga e
// tempo na fila. Os números chegam prontos da API; aqui só viram frase.

import { emIdioma, idiomaDaPagina, localeDe } from "../../idioma/idioma";

const LOCALE = localeDe(idiomaDaPagina);
const LISTA = new Intl.ListFormat(LOCALE, { type: "conjunction" });
const HORA = new Intl.DateTimeFormat(LOCALE, { hour: "numeric", timeZone: "UTC" });

const TEXTOS = emIdioma({
  pt: {
    hora: (hora: number) => `${String(hora)}h`,
    horasDePico: (horas: string) => `Horários com mais gente: ${horas}.`,
    menosDeUmMinuto: "menos de 1 min",
    cercaDe: (minutos: number) => `cerca de ${String(minutos)} min`,
    esperaTipica: (espera: string) => `Espera típica agora: ${espera}.`,
    vaga: (posicao: number) => `Todos os encontros estão ocupados. Você é a ${String(posicao)}ª pessoa na fila.`,
    tempoEstimado: (espera: string) => `Tempo estimado: ${espera}.`,
    naFilaHaPouco: "Na fila há menos de 1 min.",
    naFilaHa: (minutos: number) => `Na fila há ${String(minutos)} min.`,
  },
  en: {
    hora: (hora: number) => HORA.format(Date.UTC(2000, 0, 1, hora)),
    // A API conta as horas no fuso de São Paulo, e quem lê em inglês costuma estar em outro.
    horasDePico: (horas: string) => `Busiest times (Brasília time): ${horas}.`,
    menosDeUmMinuto: "less than 1 min",
    cercaDe: (minutos: number) => `about ${String(minutos)} min`,
    esperaTipica: (espera: string) => `Typical wait right now: ${espera}.`,
    vaga: (posicao: number) => `All hangouts are full right now. You're number ${String(posicao)} in the queue.`,
    tempoEstimado: (espera: string) => `Estimated wait: ${espera}.`,
    naFilaHaPouco: "You've been in the queue for less than 1 min.",
    naFilaHa: (minutos: number) => `You've been in the queue for ${String(minutos)} min.`,
  },
});

function minutos(n: number): string {
  return n < 1 ? TEXTOS.menosDeUmMinuto : TEXTOS.cercaDe(n);
}

/** null sem dado: a tela não mostra a linha. */
export function textoDasHorasDePico(horas: readonly number[]): string | null {
  return horas.length === 0 ? null : TEXTOS.horasDePico(LISTA.format(horas.map(TEXTOS.hora)));
}

export function textoDaEsperaTipica(minutosDeEspera: number): string {
  return TEXTOS.esperaTipica(minutos(minutosDeEspera));
}

/** A espera por vaga (AGUARDANDO_VAGA); sem estimativa, a última frase some. */
export function textoDaVaga(posicao: number, estimativaMinutos: number | null): string {
  const base = TEXTOS.vaga(posicao);
  return estimativaMinutos === null ? base : `${base} ${TEXTOS.tempoEstimado(minutos(estimativaMinutos))}`;
}

export function textoDoTempoNaFila(segundos: number): string {
  const inteiros = Math.floor(segundos / 60);
  return inteiros < 1 ? TEXTOS.naFilaHaPouco : TEXTOS.naFilaHa(inteiros);
}
