// Textos do cartão de feedback, depois do encontro.

import { emIdioma } from "../idioma/idioma";

export const FEEDBACK = emIdioma({
  pt: {
    pergunta: "Você gostaria de fazer algo assim de novo com alguém?",
    sim: "Sim",
    talvez: "Talvez",
    nao: "Não",
    rotuloDoComentario: "Quer contar mais?",
    dicaDoComentario: "Opcional — ajuda a melhorar os próximos encontros.",
    enviar: "Enviar",
    enviando: "Enviando…",
    pular: "Pular",
    semResposta: "Escolha uma opção antes de enviar.",
    falha: "Não foi possível registrar seu feedback agora. Tente de novo.",
    tituloDoAgradecimento: "Agradecimento pelo feedback",
    agradecimento: "Recebemos sua resposta. Ela ajuda a melhorar o Duora.",
  },
  en: {
    pergunta: "Would you like to do something like this with someone again?",
    sim: "Yes",
    talvez: "Maybe",
    nao: "No",
    rotuloDoComentario: "Want to tell us more?",
    dicaDoComentario: "Optional. It helps make future hangouts better.",
    enviar: "Send",
    enviando: "Sending…",
    pular: "Skip",
    semResposta: "Choose an option before you send it.",
    falha: "We couldn't save your feedback right now. Try again.",
    tituloDoAgradecimento: "Thanks for your feedback",
    agradecimento: "We got your answer. It helps make Duora better.",
  },
});
