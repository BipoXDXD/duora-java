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
  /** O nome da região viva com o estado da espera. */
  estado: "Estado da fila",
  tituloDaAbaPareado: "Encontramos alguém · Duora",
  vazioComAvisos: "Ninguém compatível agora. Se você sair, avisamos quando alguém compatível estiver esperando.",
  limiteDosAvisos: "No máximo um aviso por dia, nunca entre 22h e 8h.",
  vazioSemAvisos: "Ninguém compatível agora. Fique nesta tela ou ative os avisos.",
  vazioSemPush: "Ninguém compatível agora. Fique nesta tela para encontrar alguém.",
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
  titulo: "Criar convite",
  tituloDaAba: "Criar convite · Duora",
  explicacao: "Escolha o cenário e crie um convite. O link vale para uma pessoa e uma entrada.",
  legenda: "Cenário",
  sortear: "Sortear",
  dicaDoSorteio: "Escolhemos o cenário que você jogou menos.",
  cenarioUnico: (nome: string) => `Cenário: ${nome}.`,
  criar: "Criar convite",
  criando: "Criando…",
  limiteDeContaNova: "Contas novas criam até 3 convites por dia. Tente de novo amanhã.",
  cenarioInvalido: "Esse cenário não está disponível agora. Escolha outro.",
  falha: "Não conseguimos criar o convite. Confira a conexão e tente de novo.",
  voltar: "Voltar para Encontrar alguém",
} as const;

export const ENTRAR_POR_CONVITE = {
  titulo: "Convite para um encontro",
  tituloDaAba: "Convite · Duora",
  chamado: "Alguém chamou você para um encontro privado no Duora.",
  entrar: "Entrar no encontro",
  entrando: "Entrando…",
  anonimo: "Para entrar no encontro, entre na sua conta.",
  entrarNaConta: "Entrar",
  guardado: "O convite fica guardado neste aparelho por 1 hora.",
  cadastro: "Termine seu cadastro para usar o convite.",
  continuarCadastro: "Continuar cadastro",
  semConvite: "Não encontramos o convite nesta página. Abra o link de novo.",
  conviteInvalido: "Este convite não vale mais. Peça um novo a quem chamou você.",
  conviteProprio: "Este convite é seu. Mande o link para a outra pessoa.",
  capacidadeCheia: "Todos os encontros estão ocupados. O convite continua valendo. Tente de novo em 1 minuto.",
  falha: "Não conseguimos entrar agora. Confira a conexão e tente de novo.",
} as const;

/** O botão que ativa os avisos no navegador (fila e Minha conta) e o texto de cada resultado. */
export const AVISOS = {
  ativar: "Ativar avisos",
  ativando: "Ativando…",
  resultado: {
    ativado: "Avisos ativados.",
    negado:
      "Os avisos estão bloqueados neste navegador. Libere as notificações do Duora nas configurações do navegador.",
    adiado: "Tudo bem. Você pode ativar os avisos depois.",
    indisponivel: "Este navegador não recebe avisos.",
    telaDeInicio: "No iPhone, adicione o Duora à Tela de Início para receber avisos.",
    desligado: "Os avisos não estão disponíveis agora.",
    atualizar: "Feche todas as abas do Duora e abra de novo para ativar os avisos.",
    falhou: "Não conseguimos ativar os avisos. Tente de novo em instantes.",
  },
} as const;

/** O 409 JA_EM_ENCONTRO nas telas do convite, como na tela Encontrar. */
export const JA_EM_ENCONTRO_NO_CONVITE = {
  texto: "Você já está em um encontro.",
  voltar: "Voltar ao encontro",
} as const;

export const ENCERRAMENTO = { contaExcluida: "A outra pessoa saiu do Duora." } as const;
