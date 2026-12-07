import type { LinhaDeMetricas } from "./api";

export type PeriodoMetricas = 7 | 14 | 30;

export function hojeSaoPauloIso(agora: Date = new Date()): string {
  const partes = new Intl.DateTimeFormat("en-CA", {
    timeZone: "America/Sao_Paulo",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(agora);
  const ano = partes.find((p) => p.type === "year")?.value ?? "1970";
  const mes = partes.find((p) => p.type === "month")?.value ?? "01";
  const dia = partes.find((p) => p.type === "day")?.value ?? "01";
  return `${ano}-${mes}-${dia}`;
}

export function subtrairDiasIso(dataIso: string, dias: number): string {
  const [anoTexto, mesTexto, diaTexto] = dataIso.split("-");
  const ano = Number(anoTexto);
  const mes = Number(mesTexto);
  const dia = Number(diaTexto);
  const base = new Date(Date.UTC(ano, mes - 1, dia));
  base.setUTCDate(base.getUTCDate() - dias);
  return base.toISOString().slice(0, 10);
}

export function intervaloParaPeriodo(dias: PeriodoMetricas, agora: Date = new Date()): { de: string; ate: string } {
  const ate = hojeSaoPauloIso(agora);
  const de = subtrairDiasIso(ate, Math.max(0, dias - 1));
  return { de, ate };
}

export function formatarDiaCurto(diaIso: string): string {
  const partes = diaIso.split("-");
  if (partes.length !== 3) {
    return diaIso;
  }
  return `${partes[2] ?? ""}/${partes[1] ?? ""}`;
}

export function valorMetrica(valores: Record<string, number>, chave: string): number {
  const bruto = valores[chave];
  return typeof bruto === "number" && Number.isFinite(bruto) ? bruto : 0;
}

export function formatarTaxa(numerador: number, denominador: number): string {
  if (denominador <= 0 || !Number.isFinite(numerador) || !Number.isFinite(denominador)) {
    return "—";
  }
  const percentual = Math.round((numerador / denominador) * 100);
  return `${String(percentual)}%`;
}

export function formatarEsperaSegundos(segundos: number): string {
  if (segundos <= 0) {
    return "0 s";
  }
  if (segundos < 60) {
    return `${String(segundos)} s`;
  }
  const minutos = Math.floor(segundos / 60);
  const resto = segundos % 60;
  return resto === 0 ? `${String(minutos)} min` : `${String(minutos)} min ${String(resto)} s`;
}

export function somarFeedbacks(valores: Record<string, number>): number {
  return (
    valorMetrica(valores, "feedback_sim") +
    valorMetrica(valores, "feedback_talvez") +
    valorMetrica(valores, "feedback_nao")
  );
}

export function encontrosIniciados(valores: Record<string, number>): number {
  return valorMetrica(valores, "encontros_publicos") + valorMetrica(valores, "encontros_privados");
}

export function linhasOrdenadas(dias: LinhaDeMetricas[], hoje: LinhaDeMetricas): LinhaDeMetricas[] {
  const mapa = new Map<string, LinhaDeMetricas>();
  for (const linha of dias) {
    mapa.set(linha.dia, linha);
  }
  if (!mapa.has(hoje.dia)) {
    mapa.set(hoje.dia, hoje);
  }
  return [...mapa.values()].sort((a, b) => a.dia.localeCompare(b.dia));
}
