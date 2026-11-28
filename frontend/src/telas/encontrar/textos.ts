// Textos fixos das telas de encontrar (Etapa 4). As mensagens de negócio (CodigoSala) vêm da API.

export const ENCONTRAR = {
  titulo: "Encontrar alguém",
  tituloDaAba: "Encontrar alguém · Duora",
  tituloDoPublico: "Encontro público",
  explicacaoDoPublico: "Entre na fila e encontre alguém compatível com seus ajustes de busca.",
  entrarNaFila: "Entrar na fila",
  entrando: "Entrando…",
  tituloDoPrivado: "Encontro privado",
  explicacaoDoPrivado: "Crie um convite e mande o link para quem você quer encontrar.",
  criarConvite: "Criar convite",
  /** A mesma mensagem do CONTA_PAUSADA da API. */
  contaPausada: "Sua conta está pausada. Volte a aparecer em Meu perfil para entrar na fila.",
  perfilPendente: "Salve seu perfil para entrar na fila.",
  namoroPendente: "Preencha os dados de namoro para entrar na fila.",
  meuPerfil: "Meu perfil",
  dadosDeNamoro: "Dados de namoro",
  jaNaFila: "Você já está na fila.",
  voltarParaAFila: "Voltar para a fila",
  jaEmEncontro: "Você já está em um encontro.",
  voltarAoEncontro: "Voltar ao encontro",
  falhaAoEntrar: "Não conseguimos entrar na fila. Confira a conexão e tente de novo.",
  minhaConta: "Minha conta",
} as const;

export const FILA = {
  titulo: "Na fila",
  tituloDaAba: "Na fila · Duora",
  tituloDaAbaPareado: "Encontramos alguém · Duora",
  vazioComAvisos: "Ninguém compatível agora. Se você sair, avisamos quando alguém compatível estiver esperando.",
  limiteDosAvisos: "No máximo um aviso por dia, nunca entre 22h e 8h.",
  vazioSemAvisos: "Ninguém compatível agora. Fique nesta tela ou ative os avisos.",
  pareado: "Encontramos alguém. Abrindo o encontro…",
  assentoPerdido: "O encontro não começou a tempo e você saiu da fila.",
  conexaoInstavel: "Conexão instável. Tentando reconectar…",
  substituido: "A fila está aberta em outra aba.",
  usarEstaAba: "Usar esta aba",
  sairDaFila: "Sair da fila",
  saindo: "Saindo…",
  falhaAoSair: "Não conseguimos tirar você da fila. Tente de novo.",
  foraDaFila: "Você não está mais na fila.",
  entrarDeNovo: "Entrar na fila de novo",
} as const;

export const CRIAR_CONVITE = {
  titulo: "Encontro privado",
  tituloDaAba: "Criar convite · Duora",
} as const;

export const ENTRAR_POR_CONVITE = {
  titulo: "Convite para um encontro",
  tituloDaAba: "Convite · Duora",
} as const;
