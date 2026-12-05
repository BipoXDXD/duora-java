import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useRef, type ReactElement } from "react";
import { Link } from "react-router";
import {
  analisarConexaoDesfeita,
  analisarLeituraDaConexao,
  analisarReferenciaDaConexao,
  listarConexoes,
} from "../api/conexoes";
import { analisarConexaoCriada } from "../api/decisao";
import {
  BOTAO_SECUNDARIO_SEM_MARGEM,
  DICA,
  FOCAVEL_POR_SCRIPT,
  LINK_DE_SAIDA,
  TITULO_DA_CASCA,
} from "../componentes/estilos";
import { FotoOuSilhueta } from "../componentes/FotoOuSilhueta";
import { canal, type Canal } from "../eventos/canal";
import { useAoReconectar, useEvento } from "../eventos/useEvento";
import { useFocoNaChegada } from "../rotas/useFocoNaChegada";
import { conexaoIndisponivel, invalidarConexao } from "./useConversa";

export function ConexoesTela({ canalEventos = canal }: { canalEventos?: Canal }): ReactElement {
  const cliente = useQueryClient();
  const titulo = useRef<HTMLHeadingElement>(null);
  useFocoNaChegada(titulo);
  const consulta = useQuery({
    queryKey: ["conexoes", "lista"],
    gcTime: 0,
    retry: false,
    queryFn: async ({ signal }) => {
      const conexoes = await listarConexoes(signal);
      if (signal.aborted) throw new DOMException("Pedido cancelado", "AbortError");
      return conexoes.filter((item) => !conexaoIndisponivel(cliente, item.id));
    },
  });
  const atualizar = () => {
    void consulta.refetch();
  };
  useAoReconectar(atualizar, canalEventos);
  useEvento<unknown>(
    "chat.conexao.mensagem",
    (dados) => {
      if (analisarReferenciaDaConexao(dados) !== null) atualizar();
    },
    canalEventos,
  );
  useEvento<unknown>(
    "chat.conexao.lida",
    (dados) => {
      if (analisarLeituraDaConexao(dados) !== null) atualizar();
    },
    canalEventos,
  );
  useEvento<unknown>(
    "conexao.criada",
    (dados) => {
      if (analisarConexaoCriada(dados) !== null) atualizar();
    },
    canalEventos,
  );
  useEvento<unknown>(
    "conexao.desfeita",
    (dados) => {
      const desfeita = analisarConexaoDesfeita(dados);
      if (desfeita !== null) {
        invalidarConexao(cliente, desfeita.conexaoId);
        atualizar();
      }
    },
    canalEventos,
  );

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
      {consulta.data !== undefined && consulta.data.length > 0 && (
        <ul role="list" className="mt-(--e-6) mb-0 p-0 list-none grid gap-(--e-3)">
          {consulta.data.map((item) => (
            <li key={item.id}>
              <Link
                to={`/conexoes/${encodeURIComponent(item.id)}`}
                className="flex items-start gap-(--e-4) p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-950 text-marfim no-underline hover:border-ambar"
              >
                <FotoOuSilhueta url={item.fotoUrl} alt={`Foto de ${item.apelido}`} tamanho="pequeno" />
                <div className="grid min-w-0 gap-(--e-1)">
                  <span className="font-titulo font-semibold text-[1.25rem] [overflow-wrap:anywhere]">
                    {item.apelido}
                  </span>
                  <span className="text-texto-2 break-words">{item.ultimaMensagem ?? "Comece a conversa."}</span>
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
      )}
      <p className="mt-(--e-7) mb-0">
        <Link to="/encontrar" className={LINK_DE_SAIDA}>
          Voltar a Encontrar
        </Link>
      </p>
    </>
  );
}
