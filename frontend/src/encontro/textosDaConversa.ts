import { emIdioma } from "../idioma/idioma";

export const TELA = emIdioma({
  pt: {
    cabecalho: "Cabeçalho do encontro",
    aguardando: "Aguardando outra pessoa",
    essaPessoa: "essa pessoa",
    estaPessoa: "esta pessoa",
    secoes: "Seções do encontro",
    cenario: "Cenário",
    conversa: "Conversa",
    conversaComNaoLidas: (quantas: string) => `Conversa (${quantas})`,
    conversaDoEncontro: "Conversa do encontro",
  },
  en: {
    cabecalho: "Hangout header",
    aguardando: "Waiting for the other person",
    essaPessoa: "this person",
    estaPessoa: "this person",
    secoes: "Hangout sections",
    cenario: "Scene",
    conversa: "Chat",
    conversaComNaoLidas: (quantas: string) => `Chat (${quantas})`,
    conversaDoEncontro: "Hangout chat",
  },
});

export const CHAT = emIdioma({
  pt: {
    nome: "Conversa",
    vazio: "Nenhuma mensagem ainda.",
    campo: "Mensagem",
    dica: "Escreva uma mensagem",
    enviar: "Enviar",
    enviando: "Enviando…",
    semTexto: "Escreva uma mensagem antes de enviar.",
    longa: "A mensagem pode ter no máximo 500 caracteres.",
    falhaAoCarregar: "Não foi possível carregar as mensagens.",
    falhaAoEnviar: "Não foi possível enviar a mensagem.",
  },
  en: {
    nome: "Chat",
    vazio: "No messages yet.",
    campo: "Message",
    dica: "Write a message",
    enviar: "Send",
    enviando: "Sending…",
    semTexto: "Write a message before you send it.",
    longa: "Messages can be up to 500 characters long.",
    falhaAoCarregar: "We couldn't load the messages.",
    falhaAoEnviar: "We couldn't send your message.",
  },
});

export const IMAGENS = emIdioma({
  pt: {
    permitir: "Permitir imagens",
    desligar: "Desligar imagens",
    esperando: "Você permitiu imagens. Esperando a outra pessoa aceitar.",
    escolher: "Escolher imagem",
    enviar: "Enviar imagem",
    enviando: "Enviando imagem…",
    falhaAoPermitir: "Não foi possível atualizar a permissão de imagens.",
    falhaAoEnviar: "Não foi possível enviar a imagem.",
    descricao: "Imagem enviada na conversa",
    descricaoBorrada: "Imagem enviada na conversa, borrada até você escolher ver",
    ver: "Ver imagem",
    denunciar: "Denunciar imagem",
  },
  en: {
    permitir: "Allow images",
    desligar: "Turn off images",
    esperando: "You allowed images. Waiting for the other person to accept.",
    escolher: "Choose image",
    enviar: "Send image",
    enviando: "Sending image…",
    falhaAoPermitir: "We couldn't update your image settings.",
    falhaAoEnviar: "We couldn't send the image.",
    descricao: "Image sent in the chat",
    descricaoBorrada: "Image sent in the chat, blurred until you choose to view it",
    ver: "View image",
    denunciar: "Report image",
  },
});

export const AVISO_DE_IMAGENS = emIdioma({
  pt: {
    titulo: "Permitir envio de imagens",
    regras:
      "As imagens só ligam quando os dois aceitam, chegam borradas para proteger você, podem ser desligadas a qualquer hora e qualquer imagem pode ser denunciada.",
    entendi: "Entendi as regras",
    cancelar: "Cancelar",
    permitir: "Permitir",
    permitindo: "Permitindo…",
  },
  en: {
    titulo: "Allow image sharing",
    regras:
      "Images turn on only when you both agree. They arrive blurred to protect you. You can turn them off anytime and report any image.",
    entendi: "I understand the rules",
    cancelar: "Cancel",
    permitir: "Allow",
    permitindo: "Allowing…",
  },
});

export const AVISO_DE_SAIDA = emIdioma({
  pt: {
    titulo: "Você vai sair do Duora",
    levaPara: "Este link leva para",
    voltar: "Voltar",
    denunciar: "Denunciar link",
    abrir: (dominio: string) => `Abrir ${dominio}`,
  },
  en: {
    titulo: "You're about to leave Duora",
    levaPara: "This link goes to",
    voltar: "Go back",
    denunciar: "Report link",
    abrir: (dominio: string) => `Open ${dominio}`,
  },
});
