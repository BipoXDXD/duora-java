// As partes do encontro que o painel mostra e vão no JS inicial; o resto fica em textosDaConversa.ts.
export const encontro = {
  ENCONTRO: {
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
};

export type TextosDoEncontro = typeof encontro;

export const { ENCONTRO } = encontro;
