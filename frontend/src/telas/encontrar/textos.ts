// Textos fixos das telas de encontrar (Etapa 4). As mensagens de negócio (CodigoSala) vêm da API.

export const ENCONTRAR = {
  titulo: "Encontrar alguém",
  tituloDaAba: "Encontrar alguém · Duora",
} as const;

export const FILA = {
  titulo: "Na fila",
  tituloDaAba: "Na fila · Duora",
} as const;

export const CRIAR_CONVITE = {
  titulo: "Encontro privado",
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

/** O 409 JA_EM_ENCONTRO nas telas do convite, como na tela Encontrar. */
export const JA_EM_ENCONTRO_NO_CONVITE = {
  texto: "Você já está em um encontro.",
  voltar: "Voltar ao encontro",
} as const;
