import { useRef, type ReactElement } from "react";
import { Link, useParams } from "react-router";
import { CartaoDoPerfil } from "../componentes/CartaoDoPerfil";
import { BOTAO_SECUNDARIO_SEM_MARGEM, DICA, FOCAVEL_POR_SCRIPT, TITULO_DA_CASCA } from "../componentes/estilos";
import { LINK_DE_SAIDA } from "../componentes/estilosDaCasca";
import { canal, type Canal } from "../eventos/canal";
import { useFocoNaChegada } from "../rotas/useFocoNaChegada";
import { usePerfilDaConexao } from "./useConversa";

export function PerfilDaConexaoTela({
  conexaoId,
  canalEventos = canal,
}: {
  conexaoId?: string;
  canalEventos?: Canal;
}): ReactElement {
  const parametros = useParams();
  const id = conexaoId ?? parametros.id ?? "";
  const consulta = usePerfilDaConexao(id, canalEventos);
  const titulo = useRef<HTMLHeadingElement>(null);
  useFocoNaChegada(titulo);
  const perfil = consulta.data;
  return (
    <>
      <title>Perfil da conexão | Duora</title>
      <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT} [overflow-wrap:anywhere]`}>
        {consulta.indisponivel ? "Perfil indisponível" : (perfil?.apelido ?? "Perfil da conexão")}
      </h1>
      {consulta.indisponivel ? (
        <p role="status" className={`${DICA} mt-(--e-4)`}>
          Esta conexão não está mais disponível.
        </p>
      ) : perfil !== undefined ? (
        <div className="mt-(--e-5) grid gap-(--e-4)">
          <CartaoDoPerfil
            perfil={{
              apelido: perfil.apelido,
              foto: perfil.fotoUrl,
              pronomes: perfil.pronomes,
              verificado: perfil.verificado,
            }}
            semApelido
          />
          <p className="m-0 text-marfim">{perfil.idade} anos</p>
          <p className={DICA}>
            {perfil.intencao.map((item) => (item === "AMIZADE" ? "Amizade" : "Namoro")).join(" · ")}
          </p>
          {perfil.bio !== "" && (
            <p className="m-0 whitespace-pre-wrap break-words text-texto-2 leading-[1.5]">{perfil.bio}</p>
          )}
          {perfil.orientacao !== null && <p className={DICA}>{perfil.orientacao}</p>}
        </div>
      ) : consulta.isError ? (
        <div className="mt-(--e-4) grid gap-(--e-3) justify-items-start">
          <p role="alert" className={DICA}>
            Não foi possível carregar o perfil.
          </p>
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            onClick={() => {
              void consulta.refetch();
            }}
          >
            Tentar de novo
          </button>
        </div>
      ) : (
        <p role="status" className={`${DICA} mt-(--e-4)`}>
          Carregando perfil…
        </p>
      )}
      <p className="mt-(--e-7) mb-0">
        <Link
          to={consulta.indisponivel ? "/conexoes" : `/conexoes/${encodeURIComponent(id)}`}
          className={LINK_DE_SAIDA}
        >
          {consulta.indisponivel ? "Voltar às conexões" : "Voltar à conversa"}
        </Link>
      </p>
    </>
  );
}
