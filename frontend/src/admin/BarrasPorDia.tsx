import { type ReactElement, useState } from "react";
import type { LinhaDeMetricas } from "./api";
import { formatarDiaCurto, valorMetrica } from "./metricasUtil";

interface SerieConfig {
  chave: string;
  rotulo: string;
}

const SERIES: SerieConfig[] = [
  { chave: "encontros_concluidos", rotulo: "Encontros concluídos" },
  { chave: "contas_novas", rotulo: "Contas novas" },
  { chave: "sim_mutuo", rotulo: "Sim mútuo" },
  { chave: "feedback_sim", rotulo: "Feedback Sim" },
];

/**
 * Gráfico de barras vertical em CSS puro (sem biblioteca externa), com seletor de série
 * e descrição acessível de cada dia.
 */
export function BarrasPorDia({ linhas, diaHoje }: { linhas: LinhaDeMetricas[]; diaHoje: string }): ReactElement {
  const [serieAtiva, definirSerieAtiva] = useState<string>("encontros_concluidos");
  const config = SERIES.find((s) => s.chave === serieAtiva) ?? SERIES[0];
  const valores = linhas.map((linha) => valorMetrica(linha.valores, serieAtiva));
  const maximo = Math.max(1, ...valores);

  return (
    <section
      aria-labelledby="titulo-grafico-metricas"
      className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-4)"
    >
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <h2 id="titulo-grafico-metricas" className="m-0 font-titulo font-semibold text-[1.25rem] text-marfim">
          Evolução diária · {config?.rotulo ?? "Encontros concluídos"}
        </h2>
        <div role="group" aria-label="Métrica do gráfico" className="flex flex-wrap gap-(--e-2)">
          {SERIES.map((serie) => {
            const ativa = serie.chave === serieAtiva;
            return (
              <button
                key={serie.chave}
                type="button"
                aria-pressed={ativa}
                onClick={() => {
                  definirSerieAtiva(serie.chave);
                }}
                className={[
                  "min-h-[44px] px-(--e-3) py-(--e-1) rounded-(--raio) border text-[0.8125rem] font-semibold cursor-pointer",
                  "[transition:background_var(--transicao),border-color_var(--transicao),color_var(--transicao)]",
                  ativa
                    ? "border-ambar bg-noite-700 text-ambar"
                    : "border-ceu-600 bg-noite-950 text-texto-2 hover:border-ceu-400 hover:text-marfim",
                ].join(" ")}
              >
                {serie.rotulo}
              </button>
            );
          })}
        </div>
      </div>

      {linhas.length === 0 ? (
        <p className="m-0 text-texto-2">Sem registros diários no período selecionado.</p>
      ) : (
        <div
          role="region"
          tabIndex={0}
          aria-label={`Gráfico de barras de ${config?.rotulo ?? "Encontros concluídos"} por dia`}
          className="overflow-x-auto pb-(--e-1) rounded-(--raio) focus-visible:outline-none focus-visible:[box-shadow:var(--foco)]"
        >
          <ul
            role="list"
            className="m-0 p-0 list-none flex items-end gap-(--e-2) min-w-[320px] h-48 pt-(--e-5) border-b border-ceu-600"
          >
            {linhas.map((linha) => {
              const valor = valorMetrica(linha.valores, serieAtiva);
              const altura = valor === 0 ? 0 : Math.max(6, Math.round((valor / maximo) * 100));
              const ehHoje = linha.dia === diaHoje;
              return (
                <li
                  key={linha.dia}
                  aria-label={`${formatarDiaCurto(linha.dia)}${ehHoje ? " (Hoje)" : ""}: ${String(valor)}`}
                  className="flex-1 min-w-[26px] h-full flex flex-col items-center justify-end gap-(--e-1)"
                >
                  <span className="text-[0.75rem] text-texto-2 tabular-nums leading-none">{String(valor)}</span>
                  <div className="w-full flex-1 flex items-end justify-center">
                    <div
                      className={[
                        "w-full max-w-[32px] rounded-t-sm [transition:height_var(--transicao)]",
                        valor === 0 ? "h-[2px] bg-ceu-600/50" : ehHoje ? "bg-verde-agua" : "bg-ambar",
                      ].join(" ")}
                      style={valor === 0 ? undefined : { height: `${String(altura)}%` }}
                    />
                  </div>
                  <span
                    className={`text-[0.6875rem] tabular-nums whitespace-nowrap ${
                      ehHoje ? "text-verde-agua font-semibold" : "text-texto-3"
                    }`}
                  >
                    {formatarDiaCurto(linha.dia)}
                  </span>
                </li>
              );
            })}
          </ul>
        </div>
      )}
    </section>
  );
}
