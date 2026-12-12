import { emIdioma } from "../idioma/idioma";

// As partes do encontro que o painel mostra e vão no JS inicial; o resto fica em textosDaConversa.ts.

export const ENCONTRO = emIdioma({
  pt: {
    fotoDe: (nome: string) => `Foto de ${nome}`,
    restante: (minutos: string) => `Faltam ${minutos} min`,
    faltam5: "Faltam 5 minutos.",
    tentarDeNovo: "Tentar de novo",
    entrarDeNovo: "Entrar de novo",
    encontrarPessoas: "Encontrar pessoas",
    pediuParaEncerrar: (parceiro: string) => `Você pediu para encerrar agora. Esperando ${parceiro} responder.`,
    querEncerrar: (parceiro: string) => `${parceiro} quer encerrar o encontro agora.`,
    encerrar: "Encerrar",
    continuar: "Continuar",
    sair: "Sair",
    confirmarSaida: "Sair agora? Você vai direto para a sua decisão.",
    sairAgora: "Sair agora",
    saindo: "Enviando…",
  },
  en: {
    fotoDe: (nome: string) => `Photo of ${nome}`,
    restante: (minutos: string) => `${minutos} min left`,
    faltam5: "5 minutes left.",
    tentarDeNovo: "Try again",
    entrarDeNovo: "Sign in again",
    encontrarPessoas: "Meet people",
    pediuParaEncerrar: (parceiro: string) => `You asked to end now. Waiting for ${parceiro} to reply.`,
    querEncerrar: (parceiro: string) => `${parceiro} wants to end the hangout now.`,
    encerrar: "End",
    continuar: "Keep going",
    sair: "Leave",
    confirmarSaida: "Leave now? You'll go straight to your decision.",
    sairAgora: "Leave now",
    saindo: "Leaving…",
  },
});
