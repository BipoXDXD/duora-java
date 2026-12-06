// Consultas do TanStack Query que mais de uma tela da casca lê: a mesma chave, o mesmo cache.

import { queryOptions, type DataTag, type QueryClient, type UndefinedInitialDataOptions } from "@tanstack/react-query";
import { obterCenariosDoConvite } from "../api/encontros";
import { obterConta } from "../api/estadoDaConta";
import { obterFila, obterMovimento } from "../api/fila";
import { obterVersoesLegais } from "../api/legal";
import {
  obterLocalizacao,
  obterMeuPerfil,
  obterNamoro,
  obterOrientacao,
  obterPerfilPublico,
  obterPreferencias,
  type PerfilPublico,
} from "../api/perfil";
import { obterVerificacao } from "../api/verificacao";
import { obterDecisao } from "../api/decisao";
import { limparRecusasDasSugestoes } from "../conexao/recusaDaSugestao";

/** A conta da sessão (null quando anônimo). Quem abre ou fecha uma sessão invalida esta chave. */
export const consultaDaConta = queryOptions({ queryKey: ["conta"], queryFn: obterConta });

/**
 * Versões atuais dos documentos legais e o contato, lidas uma vez por carga: o cadastro aceita a
 * versão que mostrou, e o rodapé do layout lê o contato do mesmo cache. Só o TERMOS_DESATUALIZADOS
 * invalida a chave.
 */
export const consultaDasVersoesLegais = queryOptions({
  queryKey: ["legal", "versoes"],
  queryFn: obterVersoesLegais,
  staleTime: Infinity,
});

/** A situação da verificação de idade da conta, lida do servidor a cada chegada à /verificacao. */
export const consultaDaVerificacao = queryOptions({ queryKey: ["conta", "verificacao"], queryFn: obterVerificacao });

// Perfil (Etapa 3): sem staleTime; quem grava invalida a chave ou escreve a resposta no cache.

export const consultaDoMeuPerfil = queryOptions({ queryKey: ["perfil"], queryFn: obterMeuPerfil });

export const consultaDasPreferencias = queryOptions({
  queryKey: ["perfil", "preferencias"],
  queryFn: obterPreferencias,
});

export const consultaDaLocalizacao = queryOptions({ queryKey: ["perfil", "localizacao"], queryFn: obterLocalizacao });

export const consultaDoNamoro = queryOptions({ queryKey: ["perfil", "namoro"], queryFn: obterNamoro });

export const consultaDaOrientacao = queryOptions({ queryKey: ["perfil", "orientacao"], queryFn: obterOrientacao });

/** null quando a pessoa não existe ou não está visível. */
type ConsultaDoPerfilPublico = UndefinedInitialDataOptions<
  PerfilPublico | null,
  Error,
  PerfilPublico | null,
  string[]
> & {
  queryKey: DataTag<string[], PerfilPublico | null, Error>;
};

export function consultaDoPerfilPublico(contaId: string): ConsultaDoPerfilPublico {
  return queryOptions({ queryKey: ["perfis", contaId], queryFn: () => obterPerfilPublico(contaId) });
}

/**
 * Ao sair, excluir a conta ou perder a sessão: tira do cache a conta, tudo de perfil (o próprio e
 * os de outras pessoas), a fila e os encontros, para a próxima sessão no mesmo aparelho não ver dados
 * da anterior.
 */
export function esquecerASessao(cliente: QueryClient): void {
  limparRecusasDasSugestoes();
  cliente.removeQueries({ queryKey: consultaDaConta.queryKey, exact: true });
  cliente.removeQueries({ queryKey: ["perfil"] });
  cliente.removeQueries({ queryKey: ["perfis"] });
  cliente.removeQueries({ queryKey: ["fila"] });
  cliente.removeQueries({ queryKey: ["encontros"] });
  cliente.removeQueries({ queryKey: ["conexoes"] });
}

// Encontros (Etapa 4).

/** O estado na fila (null fora dela). Os eventos fila.estado e fila.pareado escrevem nesta chave. */
export const consultaDaFila = queryOptions({ queryKey: ["fila"], queryFn: () => obterFila() });

/** Espera típica e horários com mais gente: o servidor guarda 5 min em cache, o front também. */
export const consultaDoMovimento = queryOptions({
  queryKey: ["fila", "movimento"],
  queryFn: obterMovimento,
  staleTime: 300_000,
});

export function consultaDaDecisao(encontroId: string) {
  return queryOptions({
    queryKey: ["encontros", encontroId, "decisao"],
    queryFn: () => obterDecisao(encontroId),
  });
}

export const consultaDosCenariosDoConvite = queryOptions({
  queryKey: ["encontros", "cenarios"],
  queryFn: obterCenariosDoConvite,
});
