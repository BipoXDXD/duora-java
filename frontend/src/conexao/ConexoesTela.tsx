import { useRef, useState, type ReactElement } from "react";
import { Link } from "react-router";
import type { ConexaoResumo } from "../api/conexoes";
import { BOTAO_SECUNDARIO_SEM_MARGEM, DICA, FOCAVEL_POR_SCRIPT, TITULO_DA_CASCA } from "../componentes/estilos";
import { LINK_DE_SAIDA } from "../componentes/estilosDaCasca";
import { FotoOuSilhueta } from "../componentes/FotoOuSilhueta";
import { canal, type Canal } from "../eventos/canal";
import { useFocoNaChegada } from "../rotas/useFocoNaChegada";
import { useListaDeConexoes } from "./useConversa";

export function ConexoesTela({ canalEventos = canal }: { canalEventos?: Canal }): ReactElement {
  const titulo = useRef<HTMLHeadingElement>(null);
  const [mostrandoOcultas, definirMostrandoOcultas] = useState(false);
  useFocoNaChegada(titulo);
  const consulta = useListaDeConexoes(false, canalEventos);
  const ocultas = useListaDeConexoes(true, canalEventos, mostrandoOcultas);
  const atualizar = () => {
    void consulta.refetch();
  };

  return (
    <>
      <title>Conexões | Duora</title>
      <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
        Conexões
      </h1>
      {consulta.isPending && (
        <p role="status" className={`${DICA} mt-(--e-5)`}>
          Carregando conexões…
        </p>
      )}
      {consulta.isError && (
        <div className="mt-(--e-5) grid gap-(--e-3) justify-items-start">
          <p role="alert" className={DICA}>
            Não foi possível carregar suas conexões.
          </p>
          <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={atualizar}>
            Tentar de novo
          </button>
        </div>
      )}
      {consulta.data?.length === 0 && (
        <p className={`${DICA} mt-(--e-5)`}>Suas conexões vão aparecer aqui depois de um sim mútuo.</p>
      )}
      <ListaDeConexoes itens={consulta.data ?? []} />
      <button
        type="button"
        className={`${BOTAO_SECUNDARIO_SEM_MARGEM} mt-(--e-5)`}
        aria-expanded={mostrandoOcultas}
        aria-controls="conversas-ocultas"
        onClick={() => {
          definirMostrandoOcultas((atual) => !atual);
        }}
      >
        Conversas ocultas
      </button>
      {mostrandoOcultas && (
        <div id="conversas-ocultas">
          <h2 className="mt-(--e-4) font-titulo text-[1.25rem]">Conversas ocultas</h2>
          {ocultas.isPending && <p className={DICA}>Carregando conversas ocultas…</p>}
          {ocultas.isError && (
            <div>
              <p role="alert" className={DICA}>
                Não foi possível carregar as conversas ocultas.
              </p>
              <button
                type="button"
                className={BOTAO_SECUNDARIO_SEM_MARGEM}
                onClick={() => {
                  void ocultas.refetch();
                }}
              >
                Tentar de novo
              </button>
            </div>
          )}
          {ocultas.data?.length === 0 && <p className={DICA}>Nenhuma conversa oculta.</p>}
          <ListaDeConexoes itens={ocultas.data ?? []} />
        </div>
      )}
      <p className="mt-(--e-7) mb-0">
        <Link to="/encontrar" className={LINK_DE_SAIDA}>
          Voltar a Encontrar
        </Link>
      </p>
    </>
  );
}

function ListaDeConexoes({ itens }: { itens: ConexaoResumo[] }): ReactElement | null {
  if (itens.length === 0) return null;
  return (
    <ul role="list" className="mt-(--e-6) mb-0 p-0 list-none grid gap-(--e-3)">
      {itens.map((item) => (
        <li key={item.id}>
          <Link
            to={`/conexoes/${encodeURIComponent(item.id)}`}
            className="flex items-start gap-(--e-4) p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-950 text-marfim no-underline hover:border-ambar"
          >
            <FotoOuSilhueta url={item.fotoUrl} alt={`Foto de ${item.apelido}`} tamanho="pequeno" />
            <div className="grid min-w-0 gap-(--e-1)">
              <span className="font-titulo font-semibold text-[1.25rem] [overflow-wrap:anywhere]">{item.apelido}</span>
              <span className="text-texto-2 break-words">{item.ultimaMensagem ?? "Comece a conversa."}</span>
              {item.lembrete !== null && (
                <span className="text-verde-agua">{item.lembrete === "SUA_VEZ" ? "Sua vez" : "Diga oi"}</span>
              )}
              {item.naoLidas > 0 && (
                <span className="text-ambar">
                  {item.naoLidas === 1 ? "1 não lida" : `${String(item.naoLidas)} não lidas`}
                </span>
              )}
            </div>
          </Link>
        </li>
      ))}
    </ul>
  );
}
