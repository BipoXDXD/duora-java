import { emIdioma } from "../idioma/idioma";

/** O que a cena mostra e lê em voz alta; `artigo` é o nome da peça com artigo. */
export const CENA = emIdioma({
  pt: {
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
  en: {
    voce: "You",
    voceColocou: "You placed it",
    sugeridoMover: "Move suggested",
    ativeParaSugerir: "Activate to suggest moving it",
    mudouAgora: "Just changed",
    mudou: "Changed",
    pecaNoLugar: (peca: string, dono: string, lugar: string) => `${dono}'s ${peca.toLowerCase()}, ${lugar}`,
    queTalAqui: "How about here?",
    sugerir: (artigo: string, lugar: string) => `How about here? Suggest moving ${artigo} to the ${lugar}`,
    colocar: (artigo: string, lugar: string) => `Place ${artigo} at the ${lugar}`,
    outraPessoa: "someone else",
    ocupadoPor: (dono: string) => `taken by ${dono}`,
    lugarOcupado: (bloqueio: string) => `This spot is ${bloqueio}`,
  },
});
