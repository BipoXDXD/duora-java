import { useCallback, useState, type ReactElement } from "react";
import { BOTAO_SECUNDARIO_SEM_MARGEM, LINK_DE_ACAO, TITULO_DA_CASCA } from "../componentes/estilos";
import { listarDenunciasAdmin } from "./api";
import { formatarDataHora, formatarIdadeEmHoras, rotuloMotivo } from "./formatacao";
import { AdminLink } from "./navegacao";
import { EstadoDeCarregamento, EstadoDeErro, EstadoVazio, PaginacaoDaFila, SeloDeSeveridade, SeloVencida } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

const TAMANHO_ESPERADO_PAGINA = 20;

export function DenunciasTela(): ReactElement {
  const [pagina, definirPagina] = useState(0);
  const buscar = useCallback(() => listarDenunciasAdmin(pagina), [pagina]);
  const { dados, carregando, erro, agoraMs, recarregar } = useConsultaAdmin(buscar);
  const itens = dados ?? [];

  return (
    <section aria-labelledby="titulo-denuncias" className="grid gap-(--e-5)">
      <title>Denúncias · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <div>
          <h1 id="titulo-denuncias" className={TITULO_DA_CASCA}>
            Fila de denúncias
          </h1>
          <p className="mt-(--e-1) mb-0 text-texto-2">Ordenadas por prioridade e prazo de atendimento.</p>
        </div>
        <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={recarregar}>
          Atualizar
        </button>
      </div>

      {carregando && dados === null && <EstadoDeCarregamento texto="Carregando denúncias…" />}
      {erro !== null && (
        <EstadoDeErro mensagem="Não foi possível carregar a fila de denúncias." aoTentarDeNovo={recarregar} />
      )}
      {dados !== null && erro === null && itens.length === 0 && (
        <EstadoVazio texto="Nenhuma denúncia aguardando análise." />
      )}

      {itens.length > 0 && (
        <ul role="list" className="m-0 p-0 list-none grid gap-(--e-3)">
          {itens.map((item) => (
            <li
              key={item.id}
              className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 flex flex-wrap items-center justify-between gap-(--e-4)"
            >
              <div className="grid gap-(--e-2) min-w-0">
                <div className="flex flex-wrap items-center gap-(--e-2)">
                  <SeloDeSeveridade severidade={item.severidade} />
                  {item.vencida && <SeloVencida />}
                  {item.origem === "TRIAGEM" && (
                    <span className="inline-flex items-center px-2 py-0.5 rounded-md border border-ceu-400 bg-noite-950 text-texto-2 text-[0.75rem] font-semibold">
                      Triagem automática
                    </span>
                  )}
                  <span className="font-semibold text-marfim">{rotuloMotivo(item.motivo)}</span>
                </div>
                <p className="m-0 text-texto-2 break-words">
                  Denunciado: <strong className="text-marfim">{item.denunciadoApelido}</strong> ·{" "}
                  <span>{formatarIdadeEmHoras(item.criadaEm, agoraMs)}</span> ·{" "}
                  <span>Prazo: {formatarDataHora(item.prazo)}</span>
                </p>
                <p className="m-0 text-[0.875rem] text-texto-3">Contexto: {item.contexto}</p>
              </div>
              <AdminLink to={`/admin/denuncias/${encodeURIComponent(item.id)}`} className={LINK_DE_ACAO}>
                Analisar
              </AdminLink>
            </li>
          ))}
        </ul>
      )}

      {(pagina > 0 || itens.length >= TAMANHO_ESPERADO_PAGINA) && (
        <PaginacaoDaFila
          pagina={pagina}
          temProxima={itens.length >= TAMANHO_ESPERADO_PAGINA}
          carregando={carregando}
          aoMudarPagina={(novaPagina) => {
            definirPagina(novaPagina);
          }}
        />
      )}
    </section>
  );
}
