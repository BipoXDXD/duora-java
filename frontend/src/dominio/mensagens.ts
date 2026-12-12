// Textos montados no cliente a partir dos códigos e dados estruturados da API.

import type { CenarioFront } from "../cenario/tipos";
import { DESPEDIDA, ERROS, TEXTOS, textosDoLocal } from "./textos";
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
export const nomeDoParceiro = (visao: Visao | null | undefined): string => visao?.parceiro?.nome ?? TEXTOS.outraPessoa;

/** O mesmo nome no meio da frase: o substituto vem em minúscula. */
export const nomeDoParceiroNoMeio = (visao: Visao | null | undefined): string =>
  visao?.parceiro?.nome ?? TEXTOS.outraPessoaNoMeio;

export const localNoTexto = (c?: CenarioFront): string => (c ? c.textos.noLocal.toLowerCase() : TEXTOS.noTerraco);

export const aoLocalTexto = (c?: CenarioFront): string => textosDoLocal(c?.id).aoLocal;

/** Mensagem curta para um ErroApi: diz o que aconteceu e o que fazer. */
export function mensagemDeErro(erro: ErroComCodigo, visao: Visao | null | undefined, c?: CenarioFront): string {
  switch (erro.codigo) {
    case "PECA_ALHEIA":
      return TEXTOS.pecaAlheia(nomeDoParceiroNoMeio(visao), localNoTexto(c));
    case "LUGAR_OCUPADO":
      return TEXTOS.lugarOcupado(nomeDoParceiro(visao));
    case "ESPERE_PRIMEIRA_PECA":
      return textoBloqueio("ESPERE_PRIMEIRA_PECA", visao);
    case "FASE_INVALIDA":
      return textosDoLocal(c?.id).faseInvalida;
    case "ABERTURA_EM_ANDAMENTO":
      return textosDoLocal(c?.id).abertura;
    case "INCOMPLETA":
      return TEXTOS.incompleta(localNoTexto(c));
    default:
      // Só chaves próprias: um código "toString" não é um erro conhecido.
      return (
        (Object.hasOwn(ERROS, erro.codigo) ? ERROS[erro.codigo] : undefined) ??
        TEXTOS.erroDesconhecido(String(erro.status))
      );
  }
}

/**
 * A recusa de um sinal. Os textos gerais de PECA_ALHEIA e LUGAR_OCUPADO falam de colocar a própria
 * peça; aqui a peça é do parceiro e o lugar pode estar ocupado por qualquer um dos dois.
 */
export function textoRecusaDoSinal(erro: ErroComCodigo, visao: Visao | null, c?: CenarioFront): string {
  switch (erro.codigo) {
    case "PECA_ALHEIA":
      return TEXTOS.sinalNaPropriaPeca;
    case "LUGAR_OCUPADO":
      return TEXTOS.sinalEmLugarOcupado;
    default:
      return mensagemDeErro(erro, visao, c);
  }
}

/** Texto de estado para uma peça própria que não pode ser colocada agora. */
export function textoBloqueio(codigo: string, visao: Visao | null | undefined): string {
  return codigo === "ESPERE_PRIMEIRA_PECA"
    ? TEXTOS.esperePrimeiraPeca(nomeDoParceiroNoMeio(visao))
    : TEXTOS.indisponivel;
}

/** Aviso e ação do bloco que confirma a saída; sem parceiro, só o próprio terraço acaba. */
export function textoConfirmarSaida(nomeParceiro: string | null | undefined): { aviso: string; acao: string } {
  return nomeParceiro
    ? { aviso: DESPEDIDA.sairComParceiro(nomeParceiro), acao: DESPEDIDA.encerrarParaOsDois }
    : { aviso: DESPEDIDA.sairSemParceiro, acao: DESPEDIDA.encerrar };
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
        titulo: DESPEDIDA.encontroTerminou,
        texto: nomeParceiro ? DESPEDIDA.montaramCom(nomeParceiro) : DESPEDIDA.montaramADois,
      };
    case "VOCE_SAIU":
      return { titulo: DESPEDIDA.voceSaiu, texto: DESPEDIDA.terminouParaOsDois };
    case "SEM_ENCONTRO":
      return { titulo: DESPEDIDA.terracoEncerrado, texto: DESPEDIDA.ninguemEntrou };
    case "CONTA_EXCLUIDA":
      return { titulo: DESPEDIDA.encontroTerminou, texto: DESPEDIDA.saiuDoDuora };
    case "EXPIROU":
      return { titulo: DESPEDIDA.terracoEncerrado, texto: DESPEDIDA.expirou };
    default:
      return { titulo: DESPEDIDA.terracoEncerrado, texto: DESPEDIDA.inexistente };
  }
}

export function textoMotivoConfirmacao(visao: Visao, c?: CenarioFront): string {
  const { faltam } = visao.confirmacao;
  if (faltam > 0) {
    const local = localNoTexto(c);
    return faltam === 1 ? TEXTOS.falta1(local) : TEXTOS.faltam(String(faltam), local);
  }
  if (visao.prontos.voce && !visao.prontos.parceiro) {
    return TEXTOS.voceConfirmou(nomeDoParceiroNoMeio(visao));
  }
  if (visao.prontos.parceiro && !visao.prontos.voce) {
    return TEXTOS.parceiroConfirmou(nomeDoParceiro(visao));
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
      frases.push(textosDoLocal(c.id).tirou(nome, artigo));
    } else {
      frases.push((antes ? TEXTOS.moveu : TEXTOS.colocou)(nome, artigo, c.lugar(agora).nome));
    }
  }
  return frases.length ? frases.join(" ") : null;
}

/** Presença do parceiro: só quando muda entre duas visões. */
export function textoConexaoDoParceiro(anterior: Visao, visao: Visao): string | null {
  if (!anterior.parceiro || !visao.parceiro || anterior.parceiro.conectado === visao.parceiro.conectado) {
    return null;
  }
  return (visao.parceiro.conectado ? TEXTOS.voltou : TEXTOS.caiu)(visao.parceiro.nome);
}
