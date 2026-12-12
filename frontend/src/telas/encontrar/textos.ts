// Textos fixos das telas de encontrar (Etapa 4). As mensagens de negócio (CodigoSala) vêm da API.

import { emIdioma } from "../../idioma/idioma";

export const ENCONTRAR = emIdioma({
  pt: {
    titulo: "Encontrar alguém",
    tituloDaAba: "Encontrar alguém · Duora",
    /** A volta depois de denunciar ou bloquear, no topo da tela. */
    denunciaEnviada: "Denúncia enviada.",
    pessoaBloqueada: "Pessoa bloqueada.",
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
  },
  en: {
    titulo: "Meet someone",
    tituloDaAba: "Meet someone · Duora",
    denunciaEnviada: "Report sent.",
    pessoaBloqueada: "Person blocked.",
    tituloDoPublico: "Public hangout",
    explicacaoDoPublico: "Join the queue and meet someone who fits your preferences.",
    entrarNaFila: "Join the queue",
    entrando: "Joining…",
    tituloDoPrivado: "Private hangout",
    explicacaoDoPrivado: "Create an invite and send the link to the person you want to meet.",
    criarConvite: "Create invite",
    contaPausada: "Your account is paused. Make yourself visible again in My profile to join the queue.",
    perfilPendente: "Save your profile to join the queue.",
    namoroPendente: "Fill in your dating information to join the queue.",
    meuPerfil: "My profile",
    dadosDeNamoro: "Dating information",
    jaNaFila: "You're already in the queue.",
    voltarParaAFila: "Back to the queue",
    jaEmEncontro: "You're already in a hangout.",
    voltarAoEncontro: "Back to the hangout",
    falhaAoEntrar: "We couldn't add you to the queue. Check your connection and try again.",
    minhaConta: "My account",
  },
});

export const FILA = emIdioma({
  pt: {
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
  },
  en: {
    titulo: "In the queue",
    tituloDaAba: "In the queue · Duora",
    estado: "Queue status",
    tituloDaAbaPareado: "We found someone · Duora",
    vazioComAvisos: "No one compatible right now. If you leave, we'll notify you when someone compatible is waiting.",
    limiteDosAvisos: "At most one notification a day, never between 10 PM and 8 AM Brasília time.",
    vazioSemAvisos: "No one compatible right now. Stay on this page or turn on notifications.",
    vazioSemPush: "No one compatible right now. Stay on this page to meet someone.",
    pareado: "We found someone. Opening your hangout…",
    assentoPerdido: "The hangout didn't start in time, so you're no longer in the queue.",
    conexaoInstavel: "Your connection is unstable. Trying to reconnect…",
    substituido: "The queue is open in another tab.",
    usarEstaAba: "Use this tab",
    sairDaFila: "Leave the queue",
    saindo: "Leaving…",
    falhaAoSair: "We couldn't take you out of the queue. Try again.",
    foraDaFila: "You're no longer in the queue.",
    entrarDeNovo: "Join the queue again",
  },
});

export const CRIAR_CONVITE = emIdioma({
  pt: {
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
  },
  en: {
    titulo: "Create invite",
    tituloDaAba: "Create invite · Duora",
    explicacao: "Choose a scene and create an invite. The link works for one person, one time.",
    legenda: "Scene",
    sortear: "Surprise me",
    dicaDoSorteio: "We'll pick the scene you've played least.",
    cenarioUnico: (nome: string) => `Scene: ${nome}.`,
    criar: "Create invite",
    criando: "Creating…",
    limiteDeContaNova: "New accounts can create up to 3 invites a day. Try again tomorrow.",
    cenarioInvalido: "That scene isn't available right now. Choose another one.",
    falha: "We couldn't create the invite. Check your connection and try again.",
    voltar: "Back to Meet someone",
  },
});

export const ENTRAR_POR_CONVITE = emIdioma({
  pt: {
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
  },
  en: {
    titulo: "Invite to a hangout",
    tituloDaAba: "Invite · Duora",
    chamado: "Someone invited you to a private hangout on Duora.",
    entrar: "Join the hangout",
    entrando: "Joining…",
    anonimo: "To join the hangout, sign in to your account.",
    entrarNaConta: "Sign in",
    guardado: "We'll keep the invite on this device for 1 hour.",
    cadastro: "Finish signing up to use the invite.",
    continuarCadastro: "Continue signing up",
    semConvite: "We couldn't find the invite on this page. Open the link again.",
    conviteInvalido: "This invite is no longer valid. Ask the person who invited you for a new one.",
    conviteProprio: "This invite is yours. Send the link to the other person.",
    capacidadeCheia: "All hangouts are full right now. Your invite is still valid. Try again in 1 minute.",
    falha: "We couldn't get you in right now. Check your connection and try again.",
  },
});

/** O botão que ativa os avisos no navegador (fila e Minha conta) e o texto de cada resultado. */
export const AVISOS = emIdioma({
  pt: {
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
  },
  en: {
    ativar: "Turn on notifications",
    ativando: "Turning on…",
    resultado: {
      ativado: "Notifications are on.",
      negado: "Notifications are blocked in this browser. Allow notifications from Duora in your browser settings.",
      adiado: "That's OK. You can turn on notifications later.",
      indisponivel: "This browser can't receive notifications.",
      telaDeInicio: "On iPhone, add Duora to your Home Screen to get notifications.",
      desligado: "Notifications aren't available right now.",
      atualizar: "Close all Duora tabs and open Duora again to turn on notifications.",
      falhou: "We couldn't turn on notifications. Try again in a moment.",
    },
  },
});

/** O 401 nas telas do convite. */
export const SESSAO_EXPIRADA = emIdioma({
  pt: {
    texto: "Sua sessão terminou. Entre de novo para continuar.",
    entrarDeNovo: "Entrar de novo",
  },
  en: {
    texto: "Your session ended. Sign in again to continue.",
    entrarDeNovo: "Sign in again",
  },
});

/** O 409 JA_EM_ENCONTRO nas telas do convite, como na tela Encontrar. */
export const JA_EM_ENCONTRO_NO_CONVITE = emIdioma({
  pt: {
    texto: "Você já está em um encontro.",
    voltar: "Voltar ao encontro",
  },
  en: {
    texto: "You're already in a hangout.",
    voltar: "Back to the hangout",
  },
});

/** A decisão aberta sem o apelido no endereço. */
export const DECISAO = emIdioma({
  pt: { semApelido: "essa pessoa" },
  en: { semApelido: "this person" },
});

export const ENCERRAMENTO = emIdioma({
  pt: { contaExcluida: "A outra pessoa saiu do Duora." },
  en: { contaExcluida: "The other person left Duora." },
});

/** Os nomes dos cenários, para quem só tem o código dele (a conversa). */
const NOMES_DOS_CENARIOS: ReadonlyMap<string, string> = new Map(
  emIdioma({
    pt: [
      ["terraco", "O Terraço Estrelado"],
      ["praia", "O Pôr do Sol Vermelho"],
    ],
    en: [
      ["terraco", "The Starlit Terrace"],
      ["praia", "The Red Sunset"],
    ],
  }),
);

export function nomePeloCodigo(codigo: string): string {
  return NOMES_DOS_CENARIOS.get(codigo) ?? codigo;
}

/** A API manda o nome em português. Um cenário sem tradução aqui aparece com esse nome. */
export const nomeDoCenario = emIdioma({
  pt: (_id: string, nome: string) => nome,
  en: (id: string, nome: string) => NOMES_DOS_CENARIOS.get(id) ?? nome,
});
