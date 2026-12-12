// Os textos em português e inglês com a mesma forma. Sem DOM: o service worker também usa.

export type Idioma = "pt" | "en";

/** O mesmo formato de `T`, com qualquer texto no lugar de cada texto. */
export type MesmaForma<T> = T extends string
  ? string
  : T extends (...argumentos: infer A) => string
    ? (...argumentos: A) => string
    : { readonly [K in keyof T]: MesmaForma<T[K]> };

/** Recusa na compilação as chaves de `E` que `T` não tem, em qualquer nível. */
type SemSobra<T, E> = T extends string | ((...argumentos: never) => string)
  ? unknown
  : { readonly [K in keyof E]: K extends keyof T ? SemSobra<T[K], E[K]> : never };

export interface Catalogos<T, E> {
  pt: T;
  en: E & MesmaForma<T> & SemSobra<T, E>;
}

/** Texto faltando ou sobrando em um dos idiomas não compila. */
export function escolherTextos<const T, const E>(idioma: Idioma, catalogos: Catalogos<T, E>): MesmaForma<T> {
  return idioma === "en" ? catalogos.en : (catalogos.pt as MesmaForma<T>);
}
