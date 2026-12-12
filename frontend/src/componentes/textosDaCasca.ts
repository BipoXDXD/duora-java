// Textos dos componentes usados só pelas telas carregadas sob demanda, fora do chunk inicial de "/"
// (como estilosDaCasca.ts).

import { emIdioma } from "../idioma/idioma";

export const CANCELAR = emIdioma({ pt: "Cancelar", en: "Cancel" });

export const CARTAO_DO_PERFIL = emIdioma({
  pt: { verificado: "Verificado", fotoDe: (apelido: string): string => `Foto de ${apelido}` },
  en: { verificado: "Verified", fotoDe: (apelido) => `Photo of ${apelido}` },
});
