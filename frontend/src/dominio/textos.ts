// As frases do domínio nos dois idiomas. As que dependem do cenário saem inteiras em cada idioma:
// `local` já vem com a preposição ("no terraço", "on the terrace") e `artigo`, com o artigo da peça.

export const dominio = {
  APELIDO: {
    vazio: "Escreva um apelido.",
    longo: "Use no máximo 20 caracteres.",
    controle: "Use só letras, números e símbolos comuns.",
  },

  TEXTOS: {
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

  DO_TERRACO: {
    aoLocal: "ao terraço",
    faseInvalida: "Essa ação não vale nesta etapa. O terraço foi atualizado.",
    // O mesmo texto do detalhe do servidor: as peças esperam a abertura acabar.
    abertura: "Espere as lanternas acenderem.",
    tirou: (nome: string, artigo: string) => `${nome} tirou ${artigo} do terraço.`,
  },

  DA_PRAIA: {
    aoLocal: "à praia",
    faseInvalida: "Essa ação não vale nesta etapa. A praia foi atualizada.",
    abertura: "Espere as tochas acenderem.",
    tirou: (nome: string, artigo: string) => `${nome} tirou ${artigo} da praia.`,
  },

  /** Os erros da API cuja frase não depende de nada além do código. */
  ERROS: {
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

  /** A confirmação de saída e as telas de encerramento. */
  DESPEDIDA: {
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
};

export type TextosDoDominio = typeof dominio;

export const { APELIDO, TEXTOS, DESPEDIDA } = dominio;
/** Buscado pelo código que vem da API, que pode ser um que o site não conhece. */
export const ERROS: Readonly<Record<string, string>> = dominio.ERROS;

/** As frases que mudam com o cenário; sem cenário, as do terraço. */
export const textosDoLocal = (cenario: string | undefined) =>
  cenario === "praia" ? dominio.DA_PRAIA : dominio.DO_TERRACO;
