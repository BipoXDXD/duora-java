// Textos das conexões: a lista, a conversa, o convite dentro dela, o perfil e a decisão depois do encontro.

import type { Intencao } from "../api/perfil";
import { emIdioma, localeDe } from "../idioma/idioma";

export const CONEXOES = emIdioma({
  pt: {
    titulo: "Conexões",
    tituloDaAba: "Conexões | Duora",
    carregando: "Carregando conexões…",
    falha: "Não foi possível carregar suas conexões.",
    tentarDeNovo: "Tentar de novo",
    vazia: "Suas conexões vão aparecer aqui depois de um sim mútuo.",
    ocultas: "Conversas ocultas",
    carregandoOcultas: "Carregando conversas ocultas…",
    falhaNasOcultas: "Não foi possível carregar as conversas ocultas.",
    semOcultas: "Nenhuma conversa oculta.",
    voltar: "Voltar a Encontrar",
    foto: (apelido: string) => `Foto de ${apelido}`,
    semMensagem: "Comece a conversa.",
    suaVez: "Sua vez",
    digaOi: "Diga oi",
    naoLidas: (total: number) => (total === 1 ? "1 não lida" : `${String(total)} não lidas`),
  },
  en: {
    titulo: "Connections",
    tituloDaAba: "Connections | Duora",
    carregando: "Loading connections…",
    falha: "We couldn't load your connections.",
    tentarDeNovo: "Try again",
    vazia: "Your connections will show up here once you both say yes.",
    ocultas: "Hidden conversations",
    carregandoOcultas: "Loading hidden conversations…",
    falhaNasOcultas: "We couldn't load your hidden conversations.",
    semOcultas: "No hidden conversations.",
    voltar: "Back to Meet someone",
    foto: (apelido: string) => `Photo of ${apelido}`,
    semMensagem: "Start the conversation.",
    suaVez: "Your turn",
    digaOi: "Say hi",
    naoLidas: (total: number) => `${String(total)} unread`,
  },
});

/** O link para as conexões na tela Encontrar, com o total de não lidas. */
export const MINHAS_CONEXOES = emIdioma({
  pt: {
    nome: "Minhas conexões",
    comNaoLidas: (total: number) =>
      `Minhas conexões, ${total === 1 ? "1 mensagem não lida" : `${String(total)} mensagens não lidas`}`,
  },
  en: {
    nome: "My connections",
    comNaoLidas: (total: number) =>
      `My connections, ${total === 1 ? "1 unread message" : `${String(total)} unread messages`}`,
  },
});

export const CONVERSA = emIdioma({
  pt: {
    titulo: "Conversa",
    tituloCom: (apelido: string) => `Conversa com ${apelido}`,
    tituloDaAba: "Conversa | Duora",
    indisponivel: "Conexão indisponível",
    tituloDaAbaIndisponivel: "Conexão indisponível | Duora",
    explicacaoDoIndisponivel: "Esta conexão não está mais disponível.",
    voltar: "Voltar às conexões",
    semApelido: "esta pessoa",
    verPerfil: "Ver perfil",
    denunciaEnviada: "Denúncia enviada.",
    carregando: "Carregando mensagens…",
    carregarAnteriores: "Carregar mensagens anteriores",
    carregandoAnteriores: "Carregando…",
    vazia: "Nenhuma mensagem ainda.",
    mensagens: "Mensagens",
    denunciarMensagem: "Denunciar mensagem",
    mensagem: "Mensagem",
    contador: (caracteres: number) => `${String(caracteres)} / 1000`,
    semTexto: "Escreva uma mensagem antes de enviar.",
    textoLongo: "A mensagem pode ter no máximo 1000 caracteres.",
    enviar: "Enviar",
    enviando: "Enviando…",
    tentarDeNovo: "Tentar de novo",
    falhaAoAtualizar: "Não foi possível atualizar a conversa. Tente de novo.",
    desfazer: "Desfazer conexão",
    tituloDoDesfazer: "Desfazer conexão?",
    textoDoDesfazer: "A conversa e o perfil deixam de ficar disponíveis para vocês.",
    acaoDoDesfazer: "Desfazer",
    desfazendo: "Desfazendo…",
    falhaAoDesfazer: "Não foi possível desfazer a conexão. Tente de novo.",
  },
  en: {
    titulo: "Conversation",
    tituloCom: (apelido: string) => `Conversation with ${apelido}`,
    tituloDaAba: "Conversation | Duora",
    indisponivel: "Connection unavailable",
    tituloDaAbaIndisponivel: "Connection unavailable | Duora",
    explicacaoDoIndisponivel: "This connection is no longer available.",
    voltar: "Back to connections",
    semApelido: "this person",
    verPerfil: "View profile",
    denunciaEnviada: "Report sent.",
    carregando: "Loading messages…",
    carregarAnteriores: "Load earlier messages",
    carregandoAnteriores: "Loading…",
    vazia: "No messages yet.",
    mensagens: "Messages",
    denunciarMensagem: "Report message",
    mensagem: "Message",
    contador: (caracteres: number) => `${caracteres.toLocaleString(localeDe("en"))} / 1,000`,
    semTexto: "Write a message before you send it.",
    textoLongo: "Messages can be up to 1,000 characters long.",
    enviar: "Send",
    enviando: "Sending…",
    tentarDeNovo: "Try again",
    falhaAoAtualizar: "We couldn't update the conversation. Try again.",
    desfazer: "Remove connection",
    tituloDoDesfazer: "Remove this connection?",
    textoDoDesfazer: "You'll both lose access to the conversation and to each other's profile.",
    acaoDoDesfazer: "Remove",
    desfazendo: "Removing…",
    falhaAoDesfazer: "We couldn't remove the connection. Try again.",
  },
});

export const OPCOES_DA_CONVERSA = emIdioma({
  pt: {
    botao: "Opções da conversa",
    rotulo: "Preferências da conversa",
    mostrar: "Mostrar conversa",
    ocultar: "Ocultar conversa",
    avisos: "Avisos desta conversa",
    explicacao: "Ocultar conversa e receber avisos são escolhas independentes.",
    carregando: "Carregando opções da conversa…",
    falha: "Não foi possível alterar as opções da conversa. Tente de novo.",
  },
  en: {
    botao: "Conversation options",
    rotulo: "Conversation preferences",
    mostrar: "Show conversation",
    ocultar: "Hide conversation",
    avisos: "Notifications for this conversation",
    explicacao: "Hiding a conversation doesn't change its notifications. You choose each one separately.",
    carregando: "Loading conversation options…",
    falha: "We couldn't change the conversation options. Try again.",
  },
});

/** A sugestão de um segundo encontro. O cenário chega já com o nome no idioma da página. */
export const PROXIMO_PASSO = emIdioma({
  pt: {
    sugestao: (cenario: string) => `Que tal um segundo encontro? Cenário: ${cenario}.`,
    convidar: "Convidar",
    agoraNao: "Agora não",
    falha: "Não foi possível enviar o convite. Tente de novo.",
  },
  en: {
    sugestao: (cenario: string) => `How about a second hangout at ${cenario}?`,
    convidar: "Invite",
    agoraNao: "Not now",
    falha: "We couldn't send the invite. Try again.",
  },
});

export const CONVITE_NA_CONVERSA = emIdioma({
  pt: {
    enviado: "Convite enviado.",
    indisponivel: "Convite indisponível.",
    carregando: "Carregando convite…",
    falhaAoCarregar: "Não foi possível carregar o convite.",
    tentarCarregar: "Tentar carregar convite",
    recebido: (cenario: string) => `Convite para um encontro. Cenário: ${cenario}.`,
    entrar: "Entrar",
    falhaAoEntrar: "Não foi possível entrar no encontro. Tente de novo.",
  },
  en: {
    enviado: "Invite sent.",
    indisponivel: "Invite unavailable.",
    carregando: "Loading invite…",
    falhaAoCarregar: "We couldn't load the invite.",
    tentarCarregar: "Try loading the invite again",
    recebido: (cenario: string) => `Invite to a hangout at ${cenario}.`,
    entrar: "Join",
    falhaAoEntrar: "We couldn't get you into the hangout. Try again.",
  },
});

export const LEMBRETE = emIdioma({
  pt: {
    primeiraMensagem: "Vocês se conectaram. Que tal dizer oi?",
    respondeu: (apelido: string, dias: number) =>
      `${apelido} respondeu há ${String(dias)} ${dias === 1 ? "dia" : "dias"}.`,
    continuacao: "Quer continuar? Se não quiser, tudo bem: você pode desfazer a conexão.",
  },
  en: {
    primeiraMensagem: "You two connected. How about saying hi?",
    respondeu: (apelido: string, dias: number) =>
      `${apelido} replied ${dias < 1 ? "less than a day" : dias === 1 ? "1 day" : `${String(dias)} days`} ago.`,
    continuacao: "Want to keep going? If not, that's OK. You can remove the connection.",
  },
});

export const DECISAO = emIdioma({
  pt: {
    pergunta: (apelido: string) => `Quer continuar a conversa com ${apelido}?`,
    sim: "Sim, quero me conectar",
    nao: "Agora não",
    outroEncontro: "Topo outro encontro antes de decidir",
    registrada: (apelido: string) => `Resposta registrada. Se for mútuo, ${apelido} aparece nas suas conexões.`,
    conectada: "Vocês se conectaram.",
    agoraConexao: (apelido: string) => `${apelido} agora faz parte das suas conexões.`,
    verConexoes: "Ver conexões",
    falha: "Não foi possível registrar sua resposta agora. Tente de novo.",
  },
  en: {
    pergunta: (apelido: string) => `Want to keep talking with ${apelido}?`,
    sim: "Yes, I want to connect",
    nao: "Not now",
    outroEncontro: "I'd like another hangout before I decide",
    registrada: (apelido: string) => `Your answer is saved. If it's mutual, you'll see ${apelido} in your connections.`,
    conectada: "You two are connected.",
    agoraConexao: (apelido: string) => `You'll find ${apelido} in your connections.`,
    verConexoes: "View connections",
    falha: "We couldn't save your answer right now. Try again.",
  },
});

export const PERFIL_DA_CONEXAO = emIdioma({
  pt: {
    titulo: "Perfil da conexão",
    tituloDaAba: "Perfil da conexão | Duora",
    indisponivel: "Perfil indisponível",
    explicacaoDoIndisponivel: "Esta conexão não está mais disponível.",
    idade: (anos: number) => `${String(anos)} anos`,
    falha: "Não foi possível carregar o perfil.",
    tentarDeNovo: "Tentar de novo",
    carregando: "Carregando perfil…",
    voltarAsConexoes: "Voltar às conexões",
    voltarAConversa: "Voltar à conversa",
  },
  en: {
    titulo: "Connection profile",
    tituloDaAba: "Connection profile | Duora",
    indisponivel: "Profile unavailable",
    explicacaoDoIndisponivel: "This connection is no longer available.",
    idade: (anos: number) => `${String(anos)} years old`,
    falha: "We couldn't load the profile.",
    tentarDeNovo: "Try again",
    carregando: "Loading profile…",
    voltarAsConexoes: "Back to connections",
    voltarAConversa: "Back to the conversation",
  },
});

export const INTENCOES_DA_CONEXAO = emIdioma({
  pt: { AMIZADE: "Amizade", NAMORO: "Namoro" } satisfies Record<Intencao, string>,
  en: { AMIZADE: "Friendship", NAMORO: "Dating" },
});
