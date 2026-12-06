import { useCallback, useState, type ReactElement } from "react";
import { ErroHttp } from "../api/http";
import { BOTAO_PRIMARIO, BOTAO_SECUNDARIO_SEM_MARGEM, TITULO_DA_CASCA } from "../componentes/estilos";
import { listarDenunciasPublicasAdmin, resolverDenunciaPublicaAdmin, type DenunciaPublicaNaFila } from "./api";
import { DialogoDeDecisao } from "./DialogoDeDecisao";
import { formatarDataHora, formatarIdadeEmHoras, rotuloMotivo } from "./formatacao";
import { EstadoDeCarregamento, EstadoDeErro, EstadoVazio, PaginacaoDaFila, SeloDeSeveridade, SeloVencida } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

const TAMANHO_ESPERADO_PAGINA = 20;

export function DenunciasPublicasTela(): ReactElement {
  const [pagina, definirPagina] = useState(0);
  const buscar = useCallback(() => listarDenunciasPublicasAdmin(pagina), [pagina]);
  const { dados, carregando, erro, agoraMs, recarregar, atualizarDados } = useConsultaAdmin(buscar);
  const itens = dados ?? [];

  const [aviso, definirAviso] = useState<string | null>(null);
  const [selecionada, definirSelecionada] = useState<DenunciaPublicaNaFila | null>(null);
  const [enviando, definirEnviando] = useState(false);
  const [erroDialogo, definirErroDialogo] = useState<string | null>(null);

  async function resolver(nota?: string): Promise<void> {
    if (selecionada === null || enviando) {
      return;
    }
    definirEnviando(true);
    definirErroDialogo(null);
    try {
      await resolverDenunciaPublicaAdmin(selecionada.id, nota);
      const idResolvido = selecionada.id;
      atualizarDados((atual) => (atual ?? []).filter((item) => item.id !== idResolvido));
      definirSelecionada(null);
      definirAviso("Denúncia pública marcada como resolvida.");
    } catch (causa: unknown) {
      definirErroDialogo(
        causa instanceof ErroHttp && causa.mensagem !== null ? causa.mensagem : "Não foi possível resolver.",
      );
    } finally {
      definirEnviando(false);
    }
  }

  return (
    <section aria-labelledby="titulo-denuncias-publicas" className="grid gap-(--e-5)">
      <title>Denúncias públicas · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <div>
          <h1 id="titulo-denuncias-publicas" className={TITULO_DA_CASCA}>
            Denúncias públicas
          </h1>
          <p className="mt-(--e-1) mb-0 text-texto-2">Relatos enviados pelo canal aberto em /denunciar.</p>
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

      {carregando && dados === null && <EstadoDeCarregamento texto="Carregando denúncias públicas…" />}
      {erro !== null && (
        <EstadoDeErro mensagem="Não foi possível carregar as denúncias públicas." aoTentarDeNovo={recarregar} />
      )}
      {dados !== null && erro === null && itens.length === 0 && (
        <EstadoVazio texto="Nenhuma denúncia pública aguardando análise." />
      )}

      {itens.length > 0 && (
        <ul role="list" className="m-0 p-0 list-none grid gap-(--e-3)">
          {itens.map((item) => (
            <li
              key={item.id}
              className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-3)"
            >
              <div className="flex flex-wrap items-center justify-between gap-(--e-2)">
                <div className="flex flex-wrap items-center gap-(--e-2)">
                  <SeloDeSeveridade severidade={item.severidade} />
                  {item.vencida && <SeloVencida />}
                  <strong className="text-marfim">{rotuloMotivo(item.motivo)}</strong>
                </div>
                <span className="text-[0.875rem] text-texto-3">
                  {formatarIdadeEmHoras(item.criadaEm, agoraMs)} · Prazo: {formatarDataHora(item.prazo)}
                </span>
              </div>
              <p className="m-0 text-texto-2 break-words">{item.descricao}</p>
              <div className="flex flex-wrap items-center gap-(--e-4) text-[0.875rem] text-texto-3">
                {item.referencia !== null && <span>Referência: {item.referencia}</span>}
                {item.emailContato !== null && <span>Contato: {item.emailContato}</span>}
              </div>
              <div className="justify-self-start">
                <button
                  type="button"
                  className={BOTAO_PRIMARIO}
                  onClick={() => {
                    definirErroDialogo(null);
                    definirSelecionada(item);
                  }}
                >
                  Resolver
                </button>
              </div>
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

      {selecionada !== null && (
        <DialogoDeDecisao
          aberto
          titulo="Resolver denúncia pública"
          texto={`Marcar a denúncia pública (${rotuloMotivo(selecionada.motivo)}) como resolvida?`}
          acao={enviando ? "Resolvendo…" : "Resolver"}
          perigosa={false}
          enviando={enviando}
          erro={erroDialogo}
          aoCancelar={() => {
            definirSelecionada(null);
            definirErroDialogo(null);
          }}
          aoConfirmar={(nota) => {
            void resolver(nota);
          }}
        />
      )}
    </section>
  );
}
