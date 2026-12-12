/** O que a cena mostra e lê em voz alta; `artigo` é o nome da peça com artigo. */
export const cena = {
  CENA: {
    voce: "Você",
    voceColocou: "Você colocou",
    sugeridoMover: "Sugerido mover",
    ativeParaSugerir: "Ative para sugerir que mova",
    mudouAgora: "Mudou agora",
    mudou: "Mudou",
    pecaNoLugar: (peca: string, dono: string, lugar: string) => `${peca} de ${dono}, ${lugar}`,
    queTalAqui: "Que tal aqui?",
    sugerir: (artigo: string, lugar: string) => `Que tal aqui? Sugerir ${artigo}: ${lugar}`,
    colocar: (artigo: string, lugar: string) => `Colocar ${artigo}: ${lugar}`,
    outraPessoa: "outra pessoa",
    ocupadoPor: (dono: string) => `ocupado por ${dono}`,
    lugarOcupado: (bloqueio: string) => `Este lugar está ${bloqueio}`,
  },
};

export type TextosDaCena = typeof cena;

export const { CENA } = cena;
