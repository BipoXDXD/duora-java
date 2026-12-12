import type { TextosDaCena } from "./textos";

export const cena: TextosDaCena = {
  CENA: {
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
};
