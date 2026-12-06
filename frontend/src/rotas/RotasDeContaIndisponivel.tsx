import { useQuery } from "@tanstack/react-query";
import type { ReactElement } from "react";
import { useLoaderData, useLocation } from "react-router";
import { lerDetalhesContaIndisponivel } from "../api/http";
import { ContaIndisponivelTela } from "../conta/ContaIndisponivelTela";
import { lerContaIndisponivel } from "../conta/estadoIndisponivel";
import { PedirRevisaoTela } from "../conta/PedirRevisaoTela";
import { consultaDasVersoesLegais } from "./consultas";

export interface DadosDoRecurso {
  token: string | null;
}

/** Rota `/conta/indisponivel`: lê situação/motivo do state ou sessionStorage e contato do cache. */
export function ContaIndisponivelRota(): ReactElement {
  const localizacao = useLocation();
  const doEstado = lerDetalhesContaIndisponivel(localizacao.state);
  const doArmazenamento = lerContaIndisponivel();
  const versoes = useQuery(consultaDasVersoesLegais);
  return (
    <ContaIndisponivelTela
      situacao={doEstado.situacao ?? doArmazenamento.situacao}
      motivo={doEstado.motivo ?? doArmazenamento.motivo}
      contato={versoes.data?.contato ?? null}
    />
  );
}

/** Rota `/recurso`: o token vem do loader, que o toma da casca uma única vez. */
export function PedirRevisaoRota(): ReactElement {
  const { token } = useLoaderData<DadosDoRecurso>();
  return <PedirRevisaoTela token={token} />;
}
