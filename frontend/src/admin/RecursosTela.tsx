import { useCallback, useState, type ReactElement } from "react";
import { ErroHttp } from "../api/http";
import {
  BOTAO_PERIGO,
  BOTAO_PRIMARIO,
  BOTAO_SECUNDARIO_SEM_MARGEM,
  LINK_DE_ACAO,
  TITULO_DA_CASCA,
  seDisponivel,
} from "../componentes/estilos";
import { listarRecursosAdmin, manterRecursoAdmin, reverterRecursoAdmin, type RecursoNaFilaAdmin } from "./api";
import { DialogoDeDecisao } from "./DialogoDeDecisao";
import { formatarDataHora, rotuloMotivo } from "./formatacao";
import { AdminLink } from "./navegacao";
import { EstadoDeCarregamento, EstadoDeErro, EstadoVazio, PaginacaoDaFila, SeloVencida } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

const TAMANHO_ESPERADO_PAGINA = 20;

interface DecisaoRecursoAberta {
  recurso: RecursoNaFilaAdmin;
  tipo: "manter" | "reverter";
}

export function RecursosTela(): ReactElement {
  const [pagina, definirPagina] = useState(0);
  const buscar = useCallback(() => listarRecursosAdmin(pagina), [pagina]);
  const { dados, carregando, erro, agoraMs, recarregar, atualizarDados } = useConsultaAdmin(buscar);
  const recursos = dados ?? [];

  const [aviso, definirAviso] = useState<string | null>(null);
  const [decisao, definirDecisao] = useState<DecisaoRecursoAberta | null>(null);
  const [enviando, definirEnviando] = useState(false);
  const [erroDialogo, definirErroDialogo] = useState<string | null>(null);

  async function executar(nota?: string): Promise<void> {
    if (decisao === null || enviando) {
      return;
    }
    definirEnviando(true);
    definirErroDialogo(null);
    try {
      if (decisao.tipo === "manter") {
        await manterRecursoAdmin(decisao.recurso.id, nota);
        definirAviso(`Banimento de ${decisao.recurso.apelido} mantido.`);
      } else {
        await reverterRecursoAdmin(decisao.recurso.id, nota);
        definirAviso(`Banimento de ${decisao.recurso.apelido} revertido e conta reativada.`);
      }
      const idResolvido = decisao.recurso.id;
      atualizarDados((atual) => (atual ?? []).filter((item) => item.id !== idResolvido));
      definirDecisao(null);
    } catch (causa: unknown) {
      definirErroDialogo(
        causa instanceof ErroHttp && causa.mensagem !== null ? causa.mensagem : "Não foi possível decidir o recurso.",
      );
    } finally {
      definirEnviando(false);
    }
  }

  return (
    <section aria-labelledby="titulo-recursos" className="grid gap-(--e-5)">
      <title>Recursos · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <div>
          <h1 id="titulo-recursos" className={TITULO_DA_CASCA}>
            Recursos de revisão
          </h1>
          <p className="mt-(--e-1) mb-0 text-texto-2">
            Pedidos enviados por contas banidas, com prazo de 24 h antes da decisão.
          </p>
        </div>
        <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={recarregar}>
          Atualizar
        </button>
      </div>

      {aviso !== null && (
        <div role="status" className="p-(--e-4) rounded-(--raio) border border-verde-agua bg-noite-950 text-verde-agua">
          {aviso}
        </div>
      )}

      {carregando && dados === null && <EstadoDeCarregamento texto="Carregando recursos…" />}
      {erro !== null && (
        <EstadoDeErro mensagem="Não foi possível carregar os recursos pendentes." aoTentarDeNovo={recarregar} />
      )}
      {dados !== null && erro === null && recursos.length === 0 && (
        <EstadoVazio texto="Nenhum recurso aguardando análise." />
      )}

      {recursos.length > 0 && (
        <ul role="list" className="m-0 p-0 list-none grid gap-(--e-4)">
          {recursos.map((recurso) => {
            const bloqueado = Date.parse(recurso.liberadoParaDecisaoEm) > agoraMs;
            return (
              <li
                key={recurso.id}
                className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-3)"
              >
                <div className="flex flex-wrap items-center justify-between gap-(--e-2)">
                  <div className="flex flex-wrap items-center gap-(--e-2)">
                    <strong className="text-[1.125rem] text-marfim">{recurso.apelido}</strong>
                    {recurso.vencida && <SeloVencida />}
                  </div>
                  <span className="text-[0.875rem] text-texto-3">
                    Enviado: {formatarDataHora(recurso.enviadoEm)} · Prazo: {formatarDataHora(recurso.prazo)}
                  </span>
                </div>

                <div className="text-[0.9375rem] text-texto-2 grid gap-(--e-1)">
                  <p className="m-0">
                    Motivo do banimento:{" "}
                    <strong className="text-marfim">{rotuloMotivo(recurso.motivoBanimento)}</strong>
                  </p>
                  <p className="m-0 text-texto-3">Regra aplicada: {recurso.regraTexto}</p>
                  <p className="m-0 text-[0.875rem] text-texto-3">Banida em: {formatarDataHora(recurso.banidaEm)}</p>
                </div>

                <div className="p-(--e-3) rounded-(--raio) border border-ceu-600 bg-noite-950">
                  <p className="m-0 text-[0.75rem] font-semibold uppercase tracking-wide text-texto-3">
                    Pedido da pessoa
                  </p>
                  <p className="mt-(--e-1) mb-0 text-marfim whitespace-pre-wrap break-words">{recurso.texto}</p>
                </div>

                {recurso.denunciaId !== null && (
                  <div>
                    <AdminLink
                      to={`/admin/denuncias/${encodeURIComponent(recurso.denunciaId)}`}
                      className={LINK_DE_ACAO}
                    >
                      Ver denúncia original
                    </AdminLink>
                  </div>
                )}

                {bloqueado && (
                  <p
                    role="status"
                    className="m-0 p-(--e-3) rounded-(--raio) border border-ambar bg-noite-950 text-ambar text-[0.875rem]"
                  >
                    Trava de 24 h ativa: decisão liberada em {formatarDataHora(recurso.liberadoParaDecisaoEm)}.
                  </p>
                )}

                <div className="flex flex-wrap gap-(--e-3)">
                  <button
                    type="button"
                    className={BOTAO_PERIGO}
                    aria-disabled={bloqueado ? true : undefined}
                    onClick={seDisponivel(bloqueado, () => {
                      definirErroDialogo(null);
                      definirDecisao({ recurso, tipo: "manter" });
                    })}
                  >
                    Manter banimento
                  </button>
                  <button
                    type="button"
                    className={BOTAO_PRIMARIO}
                    aria-disabled={bloqueado ? true : undefined}
                    onClick={seDisponivel(bloqueado, () => {
                      definirErroDialogo(null);
                      definirDecisao({ recurso, tipo: "reverter" });
                    })}
                  >
                    Reverter banimento
                  </button>
                </div>
              </li>
            );
          })}
        </ul>
      )}

      {(pagina > 0 || recursos.length >= TAMANHO_ESPERADO_PAGINA) && (
        <PaginacaoDaFila
          pagina={pagina}
          temProxima={recursos.length >= TAMANHO_ESPERADO_PAGINA}
          carregando={carregando}
          aoMudarPagina={(novaPagina) => {
            definirPagina(novaPagina);
          }}
        />
      )}

      {decisao !== null && (
        <DialogoDeDecisao
          aberto
          titulo={decisao.tipo === "manter" ? "Manter banimento" : "Reverter banimento"}
          texto={
            decisao.tipo === "manter"
              ? `Manter o banimento de ${decisao.recurso.apelido}? Este pedido não terá nova revisão.`
              : `Reverter o banimento e reativar a conta de ${decisao.recurso.apelido}?`
          }
          acao={enviando ? "Enviando…" : decisao.tipo === "manter" ? "Manter banimento" : "Reverter banimento"}
          perigosa={decisao.tipo === "manter"}
          enviando={enviando}
          erro={erroDialogo}
          aoCancelar={() => {
            definirDecisao(null);
            definirErroDialogo(null);
          }}
          aoConfirmar={(nota) => {
            void executar(nota);
          }}
        />
      )}
    </section>
  );
}
