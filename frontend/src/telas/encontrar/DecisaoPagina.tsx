import type { ReactElement } from "react";
import { useLoaderData, useNavigate, useParams, useSearchParams } from "react-router";
import type { EstadoDecisao } from "../../api/decisao";
import { DecisaoTela } from "../../conexao/DecisaoTela";

/** Conecta a rota /encontros/:encontroId/decisao do roteador ao componente DecisaoTela. */
export function DecisaoPagina(): ReactElement {
  const { encontroId = "" } = useParams();
  const [parametros] = useSearchParams();
  const estado = useLoaderData<EstadoDecisao>();
  const navegar = useNavigate();
  const apelido = parametros.get("par")?.trim() || "essa pessoa";

  return (
    <DecisaoTela
      encontroId={encontroId}
      apelido={apelido}
      inicial={estado}
      aoSair={() => {
        void navegar("/encontrar");
      }}
      aoConcluirModeracao={(tipo) => {
        void navegar(`/encontrar?aviso=${tipo}`);
      }}
    />
  );
}
