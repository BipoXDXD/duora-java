import type { TextosDoEncontro } from "./textos";

export const encontro: TextosDoEncontro = {
  ENCONTRO: {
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
};
