// As frases do domínio nos dois idiomas. As que dependem do cenário saem inteiras em cada idioma:
// `local` já vem com a preposição ("no terraço", "on the terrace") e `artigo`, com o artigo da peça.

import { emIdioma } from "../idioma/idioma";

export const TEXTOS = emIdioma({
  pt: {
    outraPessoa: "A outra pessoa",
    outraPessoaNoMeio: "a outra pessoa",
    noTerraco: "no terraço",
    pecaAlheia: (dono: string, local: string) => `Essa peça é de ${dono}. Toque nela ${local} para sugerir que mova.`,
    lugarOcupado: (parceiro: string) => `${parceiro} acabou de usar este lugar. Escolha outro.`,
    incompleta: (local: string) => `Ainda faltam peças ${local} para confirmar.`,
    erroDesconhecido: (status: string) => `O servidor não aceitou o pedido (${status}). Tente de novo.`,
    sinalNaPropriaPeca: "Esta peça é sua. Para mover, escolha a peça em Suas peças.",
    sinalEmLugarOcupado: "Este lugar não está mais livre. Escolha outro.",
    esperePrimeiraPeca: (parceiro: string) => `Espere ${parceiro} colocar a primeira peça.`,
    indisponivel: "Indisponível agora.",
    falta1: (local: string) => `Falta 1 peça ${local}.`,
    faltam: (quantas: string, local: string) => `Faltam ${quantas} peças ${local}.`,
    voceConfirmou: (parceiro: string) => `Você confirmou. Esperando ${parceiro}.`,
    parceiroConfirmou: (parceiro: string) => `${parceiro} já confirmou esta composição.`,
    colocou: (nome: string, artigo: string, lugar: string) => `${nome} colocou ${artigo}: ${lugar}.`,
    moveu: (nome: string, artigo: string, lugar: string) => `${nome} moveu ${artigo}: ${lugar}.`,
    voltou: (nome: string) => `${nome} está de volta.`,
    caiu: (nome: string) => `${nome} ficou sem sinal.`,
    esperandoAceite: (parceiro: string) => `Esperando ${parceiro} aceitar.`,
    querAjustar: (parceiro: string) => `${parceiro} quer ajustar a composição.`,
  },
  en: {
    outraPessoa: "The other person",
    outraPessoaNoMeio: "the other person",
    noTerraco: "on the terrace",
    pecaAlheia: (dono: string, local: string) => `This item belongs to ${dono}. Tap it ${local} to suggest moving it.`,
    lugarOcupado: (parceiro: string) => `${parceiro} just took this spot. Choose another one.`,
    incompleta: (local: string) => `There are still items to place ${local} before you can confirm.`,
    erroDesconhecido: (status: string) => `The server didn't accept the request (${status}). Try again.`,
    sinalNaPropriaPeca: "This item is yours. To move it, choose it under Your items.",
    sinalEmLugarOcupado: "This spot is no longer free. Choose another one.",
    esperePrimeiraPeca: (parceiro: string) => `Wait for ${parceiro} to place the first item.`,
    indisponivel: "Not available right now.",
    falta1: (local: string) => `1 item left to place ${local}.`,
    faltam: (quantas: string, local: string) => `${quantas} items left to place ${local}.`,
    voceConfirmou: (parceiro: string) => `You confirmed. Waiting for ${parceiro}.`,
    parceiroConfirmou: (parceiro: string) => `${parceiro} already confirmed this scene.`,
    colocou: (nome: string, artigo: string, lugar: string) => `${nome} placed ${artigo} at the ${lugar}.`,
    moveu: (nome: string, artigo: string, lugar: string) => `${nome} moved ${artigo} to the ${lugar}.`,
    voltou: (nome: string) => `${nome} is back.`,
    caiu: (nome: string) => `${nome} lost connection.`,
    esperandoAceite: (parceiro: string) => `Waiting for ${parceiro} to accept.`,
    querAjustar: (parceiro: string) => `${parceiro} wants to adjust the scene.`,
  },
});

const DO_TERRACO = emIdioma({
  pt: {
    aoLocal: "ao terraço",
    faseInvalida: "Essa ação não vale nesta etapa. O terraço foi atualizado.",
    // O mesmo texto do detalhe do servidor: as peças esperam a abertura acabar.
    abertura: "Espere as lanternas acenderem.",
    tirou: (nome: string, artigo: string) => `${nome} tirou ${artigo} do terraço.`,
  },
  en: {
    aoLocal: "to the terrace",
    faseInvalida: "You can't do that at this stage. The terrace has been updated.",
    abertura: "Wait for the lanterns to light up.",
    tirou: (nome: string, artigo: string) => `${nome} took ${artigo} back.`,
  },
});

const DA_PRAIA: typeof DO_TERRACO = emIdioma({
  pt: {
    aoLocal: "à praia",
    faseInvalida: "Essa ação não vale nesta etapa. A praia foi atualizada.",
    abertura: "Espere as tochas acenderem.",
    tirou: (nome: string, artigo: string) => `${nome} tirou ${artigo} da praia.`,
  },
  en: {
    aoLocal: "to the beach",
    faseInvalida: "You can't do that at this stage. The beach has been updated.",
    abertura: "Wait for the torches to light up.",
    tirou: (nome: string, artigo: string) => `${nome} took ${artigo} back.`,
  },
});

/** As frases que mudam com o cenário; sem cenário, as do terraço. */
export const textosDoLocal = (cenario: string | undefined) => (cenario === "praia" ? DA_PRAIA : DO_TERRACO);

/** Os erros da API cuja frase não depende de nada além do código. */
export const ERROS: Readonly<Record<string, string>> = emIdioma({
  pt: {
    REDE: "Sem conexão com o servidor. Confira se ele está rodando e tente de novo.",
    SERVIDOR: "O servidor falhou ao responder. Tente de novo em instantes.",
    RESPOSTA_INVALIDA: "O servidor falhou ao responder. Tente de novo em instantes.",
    SEM_ASSENTO: "Este navegador não está em nenhum terraço. Crie um ou abra um convite.",
    CONVITE_INVALIDO: "Este convite não vale mais. Peça um link novo ou crie seu próprio terraço.",
    ORIGEM_RECUSADA: "O servidor recusou o pedido. Recarregue a página e tente de novo.",
    VERSAO_OBSOLETA: "A composição mudou; veja a versão atual.",
    ACAO_DE_ENCONTRO_INVALIDA: "Essa ação não vale neste momento do encontro.",
    LUGAR_INVALIDO: "Esse lugar não serve para essa peça. Escolha um dos lugares marcados.",
    PECA_INVALIDA: "Peça desconhecida. Recarregue a página.",
    APELIDO_INVALIDO: "Use de 1 a 20 caracteres no apelido.",
    LIMITE_SALAS: "O servidor já tem 20 terraços abertos. Tente de novo em alguns minutos.",
    SALA_ENCERRADA: "Este terraço terminou. Crie outro ou abra um convite.",
    SALA_INEXISTENTE: "Este terraço não existe mais. Crie outro ou abra um convite.",
  },
  en: {
    REDE: "We can't reach the server. Check your connection and try again.",
    SERVIDOR: "The server couldn't respond. Try again in a moment.",
    RESPOSTA_INVALIDA: "The server couldn't respond. Try again in a moment.",
    SEM_ASSENTO: "This browser isn't on any terrace. Create one or open an invite.",
    CONVITE_INVALIDO: "This invite is no longer valid. Ask for a new link or create your own terrace.",
    ORIGEM_RECUSADA: "The server declined the request. Reload the page and try again.",
    VERSAO_OBSOLETA: "The scene has changed. Here's the latest version.",
    ACAO_DE_ENCONTRO_INVALIDA: "You can't do that at this point in the hangout.",
    LUGAR_INVALIDO: "This item doesn't go in that spot. Choose one of the marked spots.",
    PECA_INVALIDA: "We don't recognize that item. Reload the page.",
    APELIDO_INVALIDO: "Use 1 to 20 characters for your nickname.",
    LIMITE_SALAS: "The server already has 20 terraces open. Try again in a few minutes.",
    SALA_ENCERRADA: "This terrace has closed. Create another one or open an invite.",
    SALA_INEXISTENTE: "This terrace no longer exists. Create another one or open an invite.",
  },
});

/** A confirmação de saída e as telas de encerramento. */
export const DESPEDIDA = emIdioma({
  pt: {
    sairComParceiro: (nome: string) => `Isso encerra o terraço para ${nome} também.`,
    encerrarParaOsDois: "Encerrar para as duas pessoas",
    sairSemParceiro: "Isso encerra o terraço.",
    encerrar: "Encerrar o terraço",
    encontroTerminou: "O encontro terminou",
    terracoEncerrado: "Terraço encerrado",
    voceSaiu: "Você saiu do terraço",
    montaramCom: (nome: string) => `Que bom montar o terraço com ${nome}.`,
    montaramADois: "Que bom montar o terraço a dois.",
    terminouParaOsDois: "O encontro terminou para as duas pessoas.",
    ninguemEntrou: "Ninguém chegou a entrar. Crie outro quando quiser.",
    saiuDoDuora: "A outra pessoa saiu do Duora.",
    expirou: "O terraço expirou depois de 30 minutos sem ações.",
    inexistente: "Este terraço não existe mais (o servidor reiniciou ou ele expirou).",
  },
  en: {
    sairComParceiro: (nome: string) => `This closes the terrace for ${nome} too.`,
    encerrarParaOsDois: "Close it for both of you",
    sairSemParceiro: "This closes the terrace.",
    encerrar: "Close the terrace",
    encontroTerminou: "The hangout is over",
    terracoEncerrado: "Terrace closed",
    voceSaiu: "You left the terrace",
    montaramCom: (nome: string) => `You and ${nome} made a lovely terrace.`,
    montaramADois: "The two of you made a lovely terrace.",
    terminouParaOsDois: "The hangout is over for both of you.",
    ninguemEntrou: "No one joined this time. Create another one whenever you like.",
    saiuDoDuora: "The other person left Duora.",
    expirou: "The terrace closed after 30 minutes with no activity.",
    inexistente: "This terrace no longer exists. Either the server restarted or the terrace expired.",
  },
});
