export type EventoMetricaCena = "carga" | "fallback" | "contexto_perdido";

export interface MetricaCenaPayload {
  cenario: string;
  evento: EventoMetricaCena;
  duracaoMs?: number;
}

const DURACAO_MAX_MS = 60_000;

/**
 * Envia telemetria de carga/fallback WebGL2 em segundo plano (`POST /api/metricas/cena`).
 * Falha silenciosamente offline ou em erro HTTP sem nunca bloquear a UI.
 */
export function registrarMetricaCena(payload: MetricaCenaPayload, buscar: typeof fetch = globalThis.fetch): void {
  const corpo: MetricaCenaPayload = {
    cenario: payload.cenario,
    evento: payload.evento,
  };
  if (payload.duracaoMs !== undefined && Number.isFinite(payload.duracaoMs) && payload.duracaoMs >= 0) {
    corpo.duracaoMs = Math.min(DURACAO_MAX_MS, Math.round(payload.duracaoMs));
  }
  try {
    void Promise.resolve(
      buscar("/api/metricas/cena", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "X-Duora": "1",
        },
        credentials: "same-origin",
        keepalive: true,
        body: JSON.stringify(corpo),
      }),
    ).catch(() => {});
  } catch {
    // Falha silenciosa em ambientes sem fetch ou offline.
  }
}
