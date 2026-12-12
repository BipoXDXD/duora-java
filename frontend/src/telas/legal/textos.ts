// Textos fixos das telas públicas de /denunciar, /encarregado e dos documentos legais. A mensagem de
// sucesso da denúncia e o texto dos documentos vêm do servidor.

import type { MotivoDaDenuncia } from "../../api/denuncia";
import type { DocumentoLegal } from "../../api/documentoLegal";
import { emIdioma } from "../../idioma/idioma";

export const DENUNCIAR = emIdioma({
  pt: {
    titulo: "Denunciar um problema",
    tituloDaAba: "Denunciar · Duora",
    introducao:
      "Use este canal se você não tem conta ou não consegue denunciar pelo app. Em caso de risco imediato, ligue 190.",
    rotuloDoMotivo: "O que aconteceu",
    motivos: {
      PARECE_MENOR: "Parece menor de idade",
      ABUSO_INFANTIL: "Abuso ou exploração de criança",
      IMAGEM_INTIMA: "Imagem íntima sem consentimento",
      ASSEDIO: "Assédio ou ameaça",
      GOLPE: "Golpe",
      OUTRO: "Outro",
    } satisfies Record<MotivoDaDenuncia, string>,
    rotuloDaDescricao: "Conte o que aconteceu",
    dicaDaDescricao: "De 10 a 2000 caracteres.",
    rotuloDaReferencia: "Apelido ou link, se souber",
    dicaDaReferencia: "Até 200 caracteres.",
    rotuloDoEmail: "Seu e-mail para resposta (opcional)",
    enviar: "Enviar denúncia",
    enviando: "Enviando…",
    /** As recusas por campo, iguais às do servidor (DENUNCIA_PUBLICA_INVALIDA) em cada idioma. */
    semMotivo: "Escolha o que aconteceu.",
    descricaoForaDoTamanho: "Conte o que aconteceu em 10 a 2000 caracteres.",
    referenciaLonga: "Use até 200 caracteres no apelido ou link.",
    emailInvalido: "Confira o e-mail para resposta.",
    /** Falha sem resposta conclusiva (rede, servidor fora do ar). */
    falha: "Não conseguimos confirmar o envio. Tente de novo em instantes.",
  },
  en: {
    titulo: "Report a problem",
    tituloDaAba: "Report · Duora",
    // Sem o 190, que só atende no Brasil.
    introducao:
      "Use this page if you don't have an account or can't report from the app. If someone is in immediate danger, call your local emergency number.",
    rotuloDoMotivo: "What happened",
    motivos: {
      PARECE_MENOR: "Seems to be under 18",
      ABUSO_INFANTIL: "Child abuse or exploitation",
      IMAGEM_INTIMA: "Intimate image shared without consent",
      ASSEDIO: "Harassment or threats",
      GOLPE: "Scam",
      OUTRO: "Other",
    },
    rotuloDaDescricao: "Tell us what happened",
    dicaDaDescricao: "10 to 2,000 characters.",
    rotuloDaReferencia: "Nickname or link, if you know it",
    dicaDaReferencia: "Up to 200 characters.",
    rotuloDoEmail: "Your email for a reply (optional)",
    enviar: "Send report",
    enviando: "Sending…",
    semMotivo: "Choose what happened.",
    descricaoForaDoTamanho: "Tell us what happened in 10 to 2,000 characters.",
    referenciaLonga: "Use up to 200 characters for the nickname or link.",
    emailInvalido: "Check the email address for our reply.",
    falha: "We couldn't confirm that your report was sent. Try again in a moment.",
  },
});

/** "12 de 2000": o contador da descrição. */
export const textoDoContador = emIdioma({
  pt: (caracteres: number, maximo: number): string => `${String(caracteres)} de ${String(maximo)}`,
  en: (caracteres, maximo) => `${caracteres.toLocaleString("en-US")} of ${maximo.toLocaleString("en-US")}`,
});

export const ENCARREGADO = emIdioma({
  pt: {
    titulo: "Encarregado de dados",
    tituloDaAba: "Encarregado de dados · Duora",
    uso: "Use este contato para pedidos sobre seus dados pessoais (acesso, correção, exclusão).",
    nome: "Nome",
    email: "E-mail",
    carregando: "Carregando o contato…",
    falha: "Não conseguimos carregar o contato. Tente de novo em instantes.",
    tentarDeNovo: "Tentar de novo",
  },
  en: {
    titulo: "Data protection contact",
    tituloDaAba: "Data protection contact · Duora",
    uso: "Use this contact for requests about your personal data (access, correction, deletion).",
    nome: "Name",
    email: "Email",
    carregando: "Loading the contact…",
    falha: "We couldn't load the contact. Try again in a moment.",
    tentarDeNovo: "Try again",
  },
});

export const DOCUMENTO = emIdioma({
  pt: {
    titulos: {
      termos: "Termos de uso",
      privacidade: "Política de privacidade",
      seguranca: "Central de segurança",
    } satisfies Record<DocumentoLegal, string>,
    versaoDe: (data: string): string => `Versão de ${data}`,
    carregando: "Carregando o documento…",
    falha: "Não conseguimos carregar o documento. Tente de novo em instantes.",
    tentarDeNovo: "Tentar de novo",
  },
  en: {
    titulos: {
      termos: "Terms of Use",
      privacidade: "Privacy Policy",
      seguranca: "Safety Center",
    },
    versaoDe: (data) => `Version from ${data}`,
    carregando: "Loading the document…",
    falha: "We couldn't load the document. Try again in a moment.",
    tentarDeNovo: "Try again",
  },
});
