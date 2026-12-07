import type { ReactElement } from "react";
import type { LinhaDeMetricas } from "./api";
import {
  encontrosIniciados,
  formatarDiaCurto,
  formatarEsperaSegundos,
  formatarTaxa,
  somarFeedbacks,
  valorMetrica,
} from "./metricasUtil";

interface LinhaExibida {
  chave: string;
  rotulo: string;
  valores: Record<string, number>;
  destaque?: "hoje" | "total";
}

function CelulasDaLinha({ valores }: { valores: Record<string, number> }): ReactElement {
  const iniciados = encontrosIniciados(valores);
  const concluidos = valorMetrica(valores, "encontros_concluidos");
  const estreantes = valorMetrica(valores, "estreantes");
  const retornaram = valorMetrica(valores, "retornaram_14d");
  const decisoes = valorMetrica(valores, "decisoes_completas");
  const simMutuo = valorMetrica(valores, "sim_mutuo");
  const conversas = valorMetrica(valores, "conversas_iniciadas");
  const fbSim = valorMetrica(valores, "feedback_sim");
  const fbTotal = somarFeedbacks(valores);
  const denuncias = valorMetrica(valores, "denuncias");
  const banimentos = valorMetrica(valores, "banimentos");
  const resolvidas = valorMetrica(valores, "denuncias_resolvidas");
  const noPrazo = valorMetrica(valores, "denuncias_no_prazo");
  const contasNovas = valorMetrica(valores, "contas_novas");
  const esperaSeg = valorMetrica(valores, "espera_vaga_max_segundos");

  return (
    <>
      <td className="p-(--e-3) tabular-nums">{String(iniciados)}</td>
      <td className="p-(--e-3) tabular-nums">{String(concluidos)}</td>
      <td className="p-(--e-3) tabular-nums">{String(contasNovas)}</td>
      <td className="p-(--e-3) tabular-nums">
        {String(retornaram)}/{String(estreantes)} ({formatarTaxa(retornaram, estreantes)})
      </td>
      <td className="p-(--e-3) tabular-nums">
        {String(simMutuo)}/{String(decisoes)} ({formatarTaxa(simMutuo, decisoes)})
      </td>
      <td className="p-(--e-3) tabular-nums">
        {String(conversas)}/{String(simMutuo)} ({formatarTaxa(conversas, simMutuo)})
      </td>
      <td className="p-(--e-3) tabular-nums">
        {String(fbSim)}/{String(fbTotal)} ({formatarTaxa(fbSim, fbTotal)})
      </td>
      <td className="p-(--e-3) tabular-nums">
        {String(denuncias)} ({String(banimentos)} ban.)
      </td>
      <td className="p-(--e-3) tabular-nums">{formatarTaxa(noPrazo, resolvidas)}</td>
      <td className="p-(--e-3) tabular-nums whitespace-nowrap">{formatarEsperaSegundos(esperaSeg)}</td>
    </>
  );
}

/**
 * Tabela cronológica de métricas diárias com linha ao vivo de hoje, totais do período
 * e taxas calculadas (exibindo "—" quando o denominador é zero).
 */
export function TabelaDeMetricas({
  dias,
  hoje,
  totais,
}: {
  dias: LinhaDeMetricas[];
  hoje: LinhaDeMetricas;
  totais: Record<string, number>;
}): ReactElement {
  const linhasDias: LinhaExibida[] = dias
    .filter((d) => d.dia !== hoje.dia)
    .sort((a, b) => a.dia.localeCompare(b.dia))
    .map((d) => ({
      chave: d.dia,
      rotulo: formatarDiaCurto(d.dia),
      valores: d.valores,
    }));

  linhasDias.push({
    chave: `hoje-${hoje.dia}`,
    rotulo: `${formatarDiaCurto(hoje.dia)} (Hoje)`,
    valores: hoje.valores,
    destaque: "hoje",
  });

  return (
    <section aria-labelledby="titulo-tabela-metricas" className="grid gap-(--e-3)">
      <h2 id="titulo-tabela-metricas" className="m-0 font-titulo font-semibold text-[1.25rem] text-marfim">
        Detalhamento diário e taxas
      </h2>
      <div
        role="region"
        aria-label="Detalhamento diário e taxas"
        tabIndex={0}
        className="overflow-x-auto rounded-(--raio) border border-ceu-600 bg-noite-800 focus-visible:outline-none focus-visible:[box-shadow:var(--foco)]"
      >
        <table className="w-full border-collapse text-left text-[0.875rem]">
          <thead className="bg-noite-950 text-texto-3 border-b border-ceu-600">
            <tr>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Dia
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Iniciados
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Concluídos
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Contas novas
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Retorno 14d
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Sim mútuo
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Conversa
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Desejo
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Denúncias
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                SLA
              </th>
              <th scope="col" className="p-(--e-3) font-semibold whitespace-nowrap">
                Espera máx.
              </th>
            </tr>
          </thead>
          <tbody>
            {linhasDias.map((linha) => (
              <tr
                key={linha.chave}
                className={[
                  "border-b border-ceu-600/60",
                  linha.destaque === "hoje" ? "bg-noite-700/60 text-marfim" : "text-texto-2",
                ].join(" ")}
              >
                <th scope="row" className="p-(--e-3) font-semibold whitespace-nowrap text-marfim">
                  {linha.rotulo}
                </th>
                <CelulasDaLinha valores={linha.valores} />
              </tr>
            ))}
          </tbody>
          <tfoot className="bg-noite-950 border-t border-ceu-600 text-marfim font-semibold">
            <tr>
              <th scope="row" className="p-(--e-3) whitespace-nowrap">
                Totais
              </th>
              <CelulasDaLinha valores={totais} />
            </tr>
          </tfoot>
        </table>
      </div>
    </section>
  );
}
