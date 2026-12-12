// Textos da conta suspensa ou encerrada e do pedido de revisão.

import { emIdioma } from "../idioma/idioma";

export const CONTA_INDISPONIVEL = emIdioma({
  pt: {
    suspensa: "Sua conta está suspensa enquanto analisamos uma denúncia.",
    suspensaComContato: (contato: string): string =>
      `Sua conta está suspensa enquanto analisamos uma denúncia. Se tiver dúvidas, escreva para ${contato}.`,
    banida: "Sua conta foi encerrada por violar os termos de uso.",
    motivo: (motivo: string): string => `Motivo: ${motivo}`,
    revisao: "Enviamos ao seu e-mail um link para pedir revisão.",
    revisaoComContato: (contato: string): string =>
      `Enviamos ao seu e-mail um link para pedir revisão. Se achar que foi um engano, escreva para ${contato}.`,
  },
  en: {
    suspensa: "Your account is suspended while we review a report.",
    suspensaComContato: (contato) =>
      `Your account is suspended while we review a report. If you have questions, write to ${contato}.`,
    banida: "Your account was closed for breaking the Terms of Use.",
    motivo: (motivo) => `Reason: ${motivo}`,
    revisao: "We emailed you a link to appeal.",
    revisaoComContato: (contato) =>
      `We emailed you a link to appeal. If you think this was a mistake, write to ${contato}.`,
  },
});

export const RECURSO = emIdioma({
  pt: {
    titulo: "Pedir revisão",
    tituloDaAba: "Pedir revisão · Duora",
    semToken: "Este link está incompleto ou é inválido. Abra o link completo enviado para o seu e-mail.",
    instrucao: "Explique por que você acha que o encerramento da conta deve ser revisto.",
    rotuloDoTexto: "Seu pedido de revisão",
    ajudaDoTexto: "De 1 a 1000 caracteres.",
    contador: (caracteres: number, limite: number): string => `${String(caracteres)} / ${String(limite)}`,
    enviar: "Enviar pedido",
    enviando: "Enviando…",
    semTexto: "Escreva o motivo do seu pedido de revisão.",
    textoLongo: "O texto pode ter até 1000 caracteres.",
    indisponivel: "Este link de revisão não é válido ou já expirou.",
    falha: "Não conseguimos enviar seu pedido agora. Tente de novo em instantes.",
    voltarAoTerraco: "Voltar ao terraço",
  },
  en: {
    titulo: "Submit an appeal",
    tituloDaAba: "Submit an appeal · Duora",
    semToken: "This link is incomplete or invalid. Open the full link we sent to your email.",
    instrucao: "Tell us why you think we should reconsider closing your account.",
    rotuloDoTexto: "Your appeal",
    ajudaDoTexto: "1 to 1,000 characters.",
    contador: (caracteres, limite) => `${caracteres.toLocaleString("en-US")} / ${limite.toLocaleString("en-US")}`,
    enviar: "Send appeal",
    enviando: "Sending…",
    semTexto: "Write the reason for your appeal.",
    textoLongo: "Your appeal can be up to 1,000 characters long.",
    indisponivel: "This appeal link isn't valid or has expired.",
    falha: "We couldn't send your appeal right now. Try again in a moment.",
    voltarAoTerraco: "Back to the terrace",
  },
});
