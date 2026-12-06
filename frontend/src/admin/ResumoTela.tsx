import type { ReactElement } from "react";
import { BOTAO_SECUNDARIO_SEM_MARGEM, TITULO_DA_CASCA } from "../componentes/estilos";
import { obterResumoAdmin } from "./api";
import { formatarDataHora, horasDesde } from "./formatacao";
import { AdminLink } from "./navegacao";
import { EstadoDeCarregamento, EstadoDeErro } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

interface CartaoResumo {
  rotulo: string;
  valor: number;
  to: string;
  destaque?: "critico" | "atencao" | "normal";
}

export function ResumoTela(): ReactElement {
  const { dados: resumo, carregando, erro, agoraMs, recarregar } = useConsultaAdmin(obterResumoAdmin);

  const cartoes: CartaoResumo[] =
    resumo === null
      ? []
      : [
          {
            rotulo: "Denúncias P0",
            valor: resumo.p0Pendentes,
            to: "/admin/denuncias",
            destaque: resumo.p0Pendentes > 0 ? "critico" : "normal",
          },
          {
            rotulo: "Denúncias P1",
            valor: resumo.p1Pendentes,
            to: "/admin/denuncias",
            destaque: resumo.p1Pendentes > 0 ? "atencao" : "normal",
          },
          {
            rotulo: "Denúncias P2",
            valor: resumo.p2Pendentes,
            to: "/admin/denuncias",
          },
          {
            rotulo: "Fotos pendentes",
            valor: resumo.fotosPendentes,
            to: "/admin/fotos",
          },
          {
            rotulo: "Denúncias públicas",
            valor: resumo.denunciasPublicasPendentes,
            to: "/admin/denuncias-publicas",
          },
          {
            rotulo: "Recursos pendentes",
            valor: resumo.recursosPendentes,
            to: "/admin/recursos",
          },
          {
            rotulo: "Casos abertos",
            valor: resumo.casosAbertos,
            to: "/admin/casos",
            destaque: resumo.casosAbertos > 0 ? "critico" : "normal",
          },
        ];

  return (
    <section aria-labelledby="titulo-resumo" className="grid gap-(--e-5)">
      <title>Resumo · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <div>
          <h1 id="titulo-resumo" className={TITULO_DA_CASCA}>
            Resumo da moderação
          </h1>
          <p className="mt-(--e-1) mb-0 text-texto-2">Estado atual das filas e prazos de SLA.</p>
        </div>
        <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={recarregar}>
          Atualizar
        </button>
      </div>

      {carregando && resumo === null && <EstadoDeCarregamento texto="Carregando resumo das filas…" />}
      {erro !== null && (
        <EstadoDeErro mensagem="Não foi possível carregar o resumo da fila." aoTentarDeNovo={recarregar} />
      )}

      {resumo !== null && (
        <>
          <div className="grid gap-(--e-3) sm:grid-cols-2 lg:grid-cols-3">
            <div
              className={[
                "p-(--e-4) rounded-(--raio) border bg-noite-800 grid gap-(--e-1)",
                resumo.vencidas > 0 ? "border-coral" : "border-ceu-600",
              ].join(" ")}
            >
              <span className="text-[0.875rem] text-texto-3">Itens vencidos (SLA)</span>
              <span
                className={`font-titulo text-[2rem] font-semibold tabular-nums ${
                  resumo.vencidas > 0 ? "text-coral" : "text-marfim"
                }`}
              >
                {String(resumo.vencidas)}
              </span>
            </div>

            <div className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-1)">
              <span className="text-[0.875rem] text-texto-3">Pendência mais antiga</span>
              <span className="font-titulo text-[1.25rem] font-semibold text-marfim">
                {resumo.maisAntigaPendente !== null
                  ? `Mais antiga há ${String(horasDesde(resumo.maisAntigaPendente, agoraMs))} h`
                  : "Sem pendências"}
              </span>
            </div>

            <div className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-1)">
              <span className="text-[0.875rem] text-texto-3">Próximo prazo</span>
              <span className="font-titulo text-[1.25rem] font-semibold text-marfim">
                {resumo.proximoPrazo !== null ? formatarDataHora(resumo.proximoPrazo) : "Nenhum prazo aberto"}
              </span>
            </div>
          </div>

          <ul role="list" className="m-0 p-0 list-none grid gap-(--e-3) sm:grid-cols-2 lg:grid-cols-4">
            {cartoes.map((cartao) => (
              <li key={cartao.rotulo}>
                <AdminLink
                  to={cartao.to}
                  className={[
                    "block p-(--e-4) rounded-(--raio) border bg-noite-950 no-underline",
                    "hover:border-ambar [transition:border-color_var(--transicao)]",
                    cartao.destaque === "critico"
                      ? "border-coral"
                      : cartao.destaque === "atencao"
                        ? "border-ambar"
                        : "border-ceu-600",
                  ].join(" ")}
                >
                  <span className="block text-[0.875rem] text-texto-3">{cartao.rotulo}</span>
                  <span className="mt-(--e-1) block font-titulo text-[1.75rem] font-semibold tabular-nums text-marfim">
                    {String(cartao.valor)}
                  </span>
                </AdminLink>
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}
