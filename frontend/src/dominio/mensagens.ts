// Textos montados no cliente a partir dos códigos e dados estruturados da API.

import type { CenarioFront } from "../cenario/tipos";
import type { Assento, Visao } from "./visao";

/** O que as mensagens leem de um erro da API (o ErroApi do cliente satisfaz este tipo). */
export interface ErroComCodigo {
  codigo: string;
  status: number;
  motivo: string | null;
}

/**
 * O nome do parceiro num texto, no começo da frase. Sem parceiro na visão (a invariante quebrou ou
 * a visão é de transição), "A outra pessoa": o texto nunca diz "undefined".
 */
export const nomeDoParceiro = (visao: Visao | null | undefined): string => visao?.parceiro?.nome ?? "A outra pessoa";

/** O mesmo nome no meio da frase: o substituto vem em minúscula. */
export const nomeDoParceiroNoMeio = (visao: Visao | null | undefined): string =>
  visao?.parceiro?.nome ?? "a outra pessoa";

export const localNoTexto = (c?: CenarioFront): string => (c ? c.textos.noLocal.toLowerCase() : "no terraço");

export const doLocalTexto = (c?: CenarioFront): string => (c?.id === "praia" ? "da praia" : "do terraço");

export const aoLocalTexto = (c?: CenarioFront): string => (c?.id === "praia" ? "à praia" : "ao terraço");

export const itensAberturaTexto = (c?: CenarioFront): string => (c?.id === "praia" ? "as tochas" : "as lanternas");

/** Mensagem curta para um ErroApi: diz o que aconteceu e o que fazer. */
export function mensagemDeErro(erro: ErroComCodigo, visao: Visao | null | undefined, c?: CenarioFront): string {
  const parceiro = nomeDoParceiro(visao);
  switch (erro.codigo) {
    case "REDE":
      return "Sem conexão com o servidor. Confira se ele está rodando e tente de novo.";
    case "SERVIDOR":
    case "RESPOSTA_INVALIDA":
      return "O servidor falhou ao responder. Tente de novo em instantes.";
    case "SEM_ASSENTO":
      return "Este navegador não está em nenhum terraço. Crie um ou abra um convite.";
    case "CONVITE_INVALIDO":
      return "Este convite não vale mais. Peça um link novo ou crie seu próprio terraço.";
    case "PECA_ALHEIA":
      return `Essa peça é de ${nomeDoParceiroNoMeio(visao)}. Toque nela ${localNoTexto(c)} para sugerir que mova.`;
    case "ORIGEM_RECUSADA":
      return "O servidor recusou o pedido. Recarregue a página e tente de novo.";
    case "LUGAR_OCUPADO":
      return `${parceiro} acabou de usar este lugar. Escolha outro.`;
    case "VERSAO_OBSOLETA":
      return "A composição mudou; veja a versão atual.";
    case "ESPERE_PRIMEIRA_PECA":
      return textoBloqueio("ESPERE_PRIMEIRA_PECA", visao);
    case "FASE_INVALIDA":
      return c?.id === "praia"
        ? "Essa ação não vale nesta etapa. A praia foi atualizada."
        : "Essa ação não vale nesta etapa. O terraço foi atualizado.";
    case "ACAO_DE_ENCONTRO_INVALIDA":
      return "Essa ação não vale neste momento do encontro.";
    case "ABERTURA_EM_ANDAMENTO":
      // O mesmo texto do detalhe do servidor: as peças esperam a abertura acabar.
      return `Espere ${itensAberturaTexto(c)} acenderem.`;
    case "INCOMPLETA":
      return `Ainda faltam peças ${localNoTexto(c)} para confirmar.`;
    case "LUGAR_INVALIDO":
      return "Esse lugar não serve para essa peça. Escolha um dos lugares marcados.";
    case "PECA_INVALIDA":
      return "Peça desconhecida. Recarregue a página.";
    case "APELIDO_INVALIDO":
      return "Use de 1 a 20 caracteres no apelido.";
    case "LIMITE_SALAS":
      return "O servidor já tem 20 terraços abertos. Tente de novo em alguns minutos.";
    case "SALA_ENCERRADA":
      return "Este terraço terminou. Crie outro ou abra um convite.";
    case "SALA_INEXISTENTE":
      return "Este terraço não existe mais. Crie outro ou abra um convite.";
    default:
      return `O servidor não aceitou o pedido (${String(erro.status)}). Tente de novo.`;
  }
}

/**
 * A recusa de um sinal. Os textos gerais de PECA_ALHEIA e LUGAR_OCUPADO falam de colocar a própria
 * peça; aqui a peça é do parceiro e o lugar pode estar ocupado por qualquer um dos dois.
 */
export function textoRecusaDoSinal(erro: ErroComCodigo, visao: Visao | null, c?: CenarioFront): string {
  switch (erro.codigo) {
    case "PECA_ALHEIA":
      return "Esta peça é sua. Para mover, escolha a peça em Suas peças.";
    case "LUGAR_OCUPADO":
      return "Este lugar não está mais livre. Escolha outro.";
    default:
      return mensagemDeErro(erro, visao, c);
  }
}

/** Texto de estado para uma peça própria que não pode ser colocada agora. */
export function textoBloqueio(codigo: string, visao: Visao | null | undefined): string {
  if (codigo === "ESPERE_PRIMEIRA_PECA") {
    return `Espere ${nomeDoParceiroNoMeio(visao)} colocar a primeira peça.`;
  }
  return "Indisponível agora.";
}

/** Aviso e ação do bloco que confirma a saída; sem parceiro, só o próprio terraço acaba. */
export function textoConfirmarSaida(nomeParceiro: string | null | undefined): { aviso: string; acao: string } {
  return nomeParceiro
    ? { aviso: `Isso encerra o terraço para ${nomeParceiro} também.`, acao: "Encerrar para as duas pessoas" }
    : { aviso: "Isso encerra o terraço.", acao: "Encerrar o terraço" };
}

/**
 * motivo: SAIU | EXPIROU | CONTA_EXCLUIDA | SALA_INEXISTENTE (vêm do servidor; outro valor cai no último texto), ou
 * VOCE_SAIU e SEM_ENCONTRO, decididos no cliente. Quem fica (SAIU) não ouve quem saiu: a despedida
 * agradece o encontro, sem culpa. SEM_ENCONTRO: o terraço acabou antes de alguém entrar.
 */
export function textoEncerrado(motivo: string, nomeParceiro?: string | null): { titulo: string; texto: string } {
  switch (motivo) {
    case "SAIU":
      return {
        titulo: "O encontro terminou",
        texto: `Que bom montar o terraço ${nomeParceiro ? `com ${nomeParceiro}` : "a dois"}.`,
      };
    case "VOCE_SAIU":
      return { titulo: "Você saiu do terraço", texto: "O encontro terminou para as duas pessoas." };
    case "SEM_ENCONTRO":
      return { titulo: "Terraço encerrado", texto: "Ninguém chegou a entrar. Crie outro quando quiser." };
    case "CONTA_EXCLUIDA":
      return { titulo: "O encontro terminou", texto: "A outra pessoa saiu do Duora." };
    case "EXPIROU":
      return { titulo: "Terraço encerrado", texto: "O terraço expirou depois de 30 minutos sem ações." };
    default:
      return {
        titulo: "Terraço encerrado",
        texto: "Este terraço não existe mais (o servidor reiniciou ou ele expirou).",
      };
  }
}

export function textoMotivoConfirmacao(visao: Visao, c?: CenarioFront): string {
  const { faltam } = visao.confirmacao;
  if (faltam > 0) {
    const local = localNoTexto(c);
    return faltam === 1 ? `Falta 1 peça ${local}.` : `Faltam ${String(faltam)} peças ${local}.`;
  }
  if (visao.prontos.voce && !visao.prontos.parceiro) {
    return `Você confirmou. Esperando ${nomeDoParceiroNoMeio(visao)}.`;
  }
  if (visao.prontos.parceiro && !visao.prontos.voce) {
    return `${nomeDoParceiro(visao)} já confirmou esta composição.`;
  }
  return "";
}

/**
 * Título e texto da noite revelada: a legenda do cenário preenchida com o resultado e os nomes,
 * seguida das frases das peças que ficaram perto uma da outra.
 */
export function textoResultado(c: CenarioFront, visao: Visao): { titulo: string; texto: string } {
  if (visao.resultado === null) {
    throw new Error("Visão sem resultado: a noite ainda não foi revelada");
  }
  const { titulo, texto } = c.legenda(visao.resultado, { A: nomeNoAssento(visao, "A"), B: nomeNoAssento(visao, "B") });
  const colocadas = visao.pecas.flatMap((p) => (p.lugar === null ? [] : [{ peca: p.peca, lugar: p.lugar }]));
  return { titulo, texto: [texto, ...c.frasesDeRelacao(colocadas)].join(" ") };
}

/** Nome de quem ocupa o assento; a noite só é revelada com os dois assentos ocupados. */
function nomeNoAssento(visao: Visao, assento: Assento): string {
  if (visao.voce.assento === assento) {
    return visao.voce.nome;
  }
  if (visao.parceiro?.assento === assento) {
    return visao.parceiro.nome;
  }
  throw new Error(`Visão revelada sem quem está no assento ${assento}`);
}

/** O que o parceiro fez com as peças dele entre duas visões; null se nada mudou. */
export function textoPecasDoParceiro(c: CenarioFront, anterior: Visao, visao: Visao): string | null {
  const nome = nomeDoParceiro(visao);
  const lugarAntes = new Map(anterior.pecas.map((p) => [p.peca, p.lugar]));
  const frases: string[] = [];
  for (const p of visao.pecas) {
    if (p.assento === visao.voce.assento || !lugarAntes.has(p.peca)) {
      continue;
    }
    const antes = lugarAntes.get(p.peca);
    const agora = p.lugar;
    if (antes === agora) {
      continue;
    }
    const { artigo } = c.peca(p.peca);
    if (!agora) {
      frases.push(`${nome} tirou ${artigo} ${doLocalTexto(c)}.`);
    } else {
      frases.push(`${nome} ${antes ? "moveu" : "colocou"} ${artigo}: ${c.lugar(agora).nome}.`);
    }
  }
  return frases.length ? frases.join(" ") : null;
}

/** Presença do parceiro: só quando muda entre duas visões. */
export function textoConexaoDoParceiro(anterior: Visao, visao: Visao): string | null {
  if (!anterior.parceiro || !visao.parceiro || anterior.parceiro.conectado === visao.parceiro.conectado) {
    return null;
  }
  return visao.parceiro.conectado ? `${visao.parceiro.nome} está de volta.` : `${visao.parceiro.nome} ficou sem sinal.`;
}
