import type { ReactElement } from "react";
import { Link } from "react-router";
import { LINK_DE_SAIDA } from "../componentes/estilosDaCasca";
import { useListaDeConexoes } from "./useConversa";
import { canal, type Canal } from "../eventos/canal";

export function LinkParaConexoes({ eventos = canal }: { eventos?: Canal }): ReactElement {
  const consulta = useListaDeConexoes(false, eventos);
  const total = consulta.data?.reduce((soma, item) => soma + item.naoLidas, 0) ?? 0;
  const descricao = total === 1 ? "1 mensagem não lida" : `${String(total)} mensagens não lidas`;
  return (
    <Link to="/conexoes" className={LINK_DE_SAIDA} aria-label={total > 0 ? `Minhas conexões, ${descricao}` : undefined}>
      Minhas conexões{total > 0 && <span className="ml-(--e-2) text-ambar">{String(total)}</span>}
    </Link>
  );
}
