// Apoio dos testes em inglês: o português que sobrou na tela e os textos que ninguém traduziu.

import { portuguesEm, textosDe } from "./emIngles";
import { textosVisiveis } from "./textosVisiveis";

/** As palavras em português na tela; `permitidas` são dados da pessoa, como o apelido. */
export function portuguesNaTela(permitidas: readonly string[] = []): string[] {
  return textosVisiveis().flatMap((texto) => portuguesEm(texto, permitidas));
}

/** Os textos que saem idênticos nos dois idiomas: ou valem nos dois, ou ficaram sem tradução. */
export function textosIguais(pt: unknown, en: unknown): string[] {
  const ingleses = textosDe(en);
  return textosDe(pt).filter((texto, i) => texto === ingleses[i] && /\p{L}/u.test(texto));
}
