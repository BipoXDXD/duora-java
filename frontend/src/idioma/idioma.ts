// O idioma da página: português ou inglês, resolvido uma vez por carga a partir do cookie `idioma`, que
// o servidor também lê (IdiomaDoPedido). Trocar de idioma recarrega a página, então os textos podem
// ser constantes de módulo.

export type Idioma = "pt" | "en";

const PADRAO: Idioma = "pt";
const NOME_DO_COOKIE = "idioma";

/** O mesmo formato de `T`, com qualquer texto no lugar de cada texto. */
type MesmaForma<T> = T extends string
  ? string
  : T extends (...argumentos: infer A) => string
    ? (...argumentos: A) => string
    : { readonly [K in keyof T]: MesmaForma<T[K]> };

/** Recusa na compilação as chaves de `E` que `T` não tem, em qualquer nível. */
type SemSobra<T, E> = T extends string | ((...argumentos: never) => string)
  ? unknown
  : { readonly [K in keyof E]: K extends keyof T ? SemSobra<T[K], E[K]> : never };

interface Catalogos<T, E> {
  pt: T;
  en: E & MesmaForma<T> & SemSobra<T, E>;
}

/** Como no servidor: vale o primeiro cookie `idioma`; ausente ou desconhecido dá português. */
export function lerIdioma(cookies: string): Idioma {
  const valor = cookies
    .split(";")
    .map((cookie) => cookie.trim())
    .find((cookie) => cookie.startsWith(`${NOME_DO_COOKIE}=`))
    ?.slice(NOME_DO_COOKIE.length + 1);
  return valor === "en" || valor === "pt" ? valor : PADRAO;
}

/** Os testes do build rodam sem DOM. */
export const idiomaDaPagina: Idioma = typeof document === "undefined" ? PADRAO : lerIdioma(document.cookie);

/** O locale das datas e números e do `<html lang>`. */
export function localeDe(idioma: Idioma): "pt-BR" | "en-US" {
  return idioma === "en" ? "en-US" : "pt-BR";
}

export function escolherTextos<const T, const E>(idioma: Idioma, catalogos: Catalogos<T, E>): MesmaForma<T> {
  return idioma === "en" ? catalogos.en : (catalogos.pt as MesmaForma<T>);
}

/** Os textos no idioma da página. Texto faltando ou sobrando em um dos idiomas não compila. */
export function emIdioma<const T, const E>(catalogos: Catalogos<T, E>): MesmaForma<T> {
  return escolherTextos(idiomaDaPagina, catalogos);
}
