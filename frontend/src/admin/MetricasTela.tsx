import { type ReactElement, useCallback, useState } from "react";
import { BOTAO_SECUNDARIO_SEM_MARGEM, LINK_DE_ACAO, TITULO_DA_CASCA } from "../componentes/estilos";
import { obterMetricasAdmin } from "./api";
import { BarrasPorDia } from "./BarrasPorDia";
import { CartaoDoCriterio } from "./CartaoDoCriterio";
import {
  formatarTaxa,
  intervaloParaPeriodo,
  linhasOrdenadas,
  type PeriodoMetricas,
  somarFeedbacks,
  valorMetrica,
} from "./metricasUtil";
import { AdminLink } from "./navegacao";
import { TabelaDeMetricas } from "./TabelaDeMetricas";
import { EstadoDeCarregamento, EstadoDeErro } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

const PERIODOS: PeriodoMetricas[] = [7, 14, 30];

interface KpiItem {
  rotulo: string;
  valor: string;
}

function construirKpis(totais: Record<string, number>): KpiItem[] {
  const concluidos = valorMetrica(totais, "encontros_concluidos");
  const fbSim = valorMetrica(totais, "feedback_sim");
  const fbTotal = somarFeedbacks(totais);
  const retornaram = valorMetrica(totais, "retornaram_14d");
  const estreantes = valorMetrica(totais, "estreantes");
  const simMutuo = valorMetrica(totais, "sim_mutuo");
  const decisoes = valorMetrica(totais, "decisoes_completas");
  const conversas = valorMetrica(totais, "conversas_iniciadas");
  const noPrazo = valorMetrica(totais, "denuncias_no_prazo");
  const resolvidas = valorMetrica(totais, "denuncias_resolvidas");

  return [
    { rotulo: "Encontros concluídos", valor: String(concluidos) },
    { rotulo: "Desejo (Sim)", valor: formatarTaxa(fbSim, fbTotal) },
    { rotulo: "Retorno em 14d", valor: formatarTaxa(retornaram, estreantes) },
    { rotulo: "Sim mútuo", valor: formatarTaxa(simMutuo, decisoes) },
    { rotulo: "Conversa iniciada", valor: formatarTaxa(conversas, simMutuo) },
    { rotulo: "SLA moderação", valor: formatarTaxa(noPrazo, resolvidas) },
  ];
}

/**
 * Painel interno de métricas do piloto: seletor de janela (7/14/30 dias),
 * faixa de KPIs, critério de sucesso, gráfico em CSS puro e tabela diária.
 */
export function MetricasTela(): ReactElement {
  const [periodo, definirPeriodo] = useState<PeriodoMetricas>(7);
  const buscar = useCallback(() => {
    const { de, ate } = intervaloParaPeriodo(periodo);
    return obterMetricasAdmin(de, ate);
  }, [periodo]);

  const { dados, carregando, erro, recarregar } = useConsultaAdmin(buscar);

  return (
    <section aria-labelledby="titulo-metricas" className="grid gap-(--e-5)">
      <title>Métricas · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <div>
          <h1 id="titulo-metricas" className={TITULO_DA_CASCA}>
            Métricas do piloto
          </h1>
          <p className="mt-(--e-1) mb-0 text-texto-2">Contagens internas diárias, taxas e critério de sucesso.</p>
        </div>

        <div className="flex flex-wrap items-center gap-(--e-2)">
          <div role="group" aria-label="Período em dias" className="flex flex-wrap gap-(--e-2)">
            {PERIODOS.map((dias) => {
              const ativo = periodo === dias;
              return (
                <button
                  key={dias}
                  type="button"
                  aria-pressed={ativo}
                  onClick={() => {
                    definirPeriodo(dias);
                  }}
                  className={[
                    "min-h-[44px] px-(--e-3) py-(--e-2) rounded-(--raio) border text-[0.875rem] font-semibold cursor-pointer tabular-nums",
                    "[transition:background_var(--transicao),border-color_var(--transicao),color_var(--transicao)]",
                    ativo
                      ? "border-ambar bg-noite-700 text-ambar"
                      : "border-ceu-600 bg-noite-950 text-texto-2 hover:border-ceu-400 hover:text-marfim",
                  ].join(" ")}
                >
                  {String(dias)} dias
                </button>
              );
            })}
          </div>
          <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={recarregar}>
            Atualizar
          </button>
        </div>
      </div>

      {carregando && dados === null && <EstadoDeCarregamento texto="Carregando métricas do piloto…" />}
      {erro !== null && (
        <EstadoDeErro mensagem="Não foi possível carregar as métricas do piloto." aoTentarDeNovo={recarregar} />
      )}

      {dados !== null && (
        <>
          <ul role="list" className="m-0 p-0 list-none grid gap-(--e-3) sm:grid-cols-2 lg:grid-cols-3">
            {construirKpis(dados.totais).map((kpi) => (
              <li
                key={kpi.rotulo}
                className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-1)"
              >
                <span className="text-[0.875rem] text-texto-3">{kpi.rotulo}</span>
                <span className="font-titulo text-[1.75rem] font-semibold tabular-nums text-marfim">{kpi.valor}</span>
              </li>
            ))}
          </ul>

          <CartaoDoCriterio avaliacao={dados.avaliacao} />

          {dados.recomendacaoDeCapacidade !== null && (
            <aside
              aria-label="Recomendação de capacidade"
              className="p-(--e-4) rounded-(--raio) border border-ambar/60 bg-noite-950 flex flex-wrap items-center justify-between gap-(--e-3)"
            >
              <p className="m-0 text-marfim text-[0.9375rem]">
                Recomendação: subir para{" "}
                <strong className="text-ambar tabular-nums">{String(dados.recomendacaoDeCapacidade)}</strong> encontros
                simultâneos.
              </p>
              <AdminLink to="/admin/piloto" className={LINK_DE_ACAO}>
                Ajustar no painel do piloto
              </AdminLink>
            </aside>
          )}

          <BarrasPorDia linhas={linhasOrdenadas(dados.dias, dados.hoje)} diaHoje={dados.hoje.dia} />

          <TabelaDeMetricas dias={dados.dias} hoje={dados.hoje} totais={dados.totais} />
        </>
      )}
    </section>
  );
}
