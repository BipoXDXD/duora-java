// Apoio dos testes em inglês: importa uma tela com o cookie `idioma=en` e procura português no que ela mostra.

import { afterEach, vi } from "vitest";

const COOKIE = "idioma";

/** Palavras sem acento que só existem em português e aparecem nas telas. */
const COMUNS = new Set(
  (
    "agora ainda ajuda amizade antes aparelho apelido aqui aviso avisos bloquear cancelar carregando como conta " +
    "continuar convite criar da dados das de depois dos ela ele em encontro entrar enviar enviando essa esse esta " +
    "este excluir fechar fila foi foto mais mensagem meu minha muito na nas namoro navegador nome nos nossa nosso " +
    "nova novo ou outra outro para pela pelo perfil pessoa pode por quando que quem sair salvar sem seu seus sua suas " +
    "tente terraço texto toque uma voltar voz"
  ).split(" "),
);

const ACENTO = /[áàâãéêíóôõúç]/i;

/** As palavras em português de `texto`; `permitidas` são dados da pessoa, como o apelido. */
export function portuguesEm(texto: string, permitidas: readonly string[] = []): string[] {
  const semDados = permitidas.reduce((resto, dado) => resto.replaceAll(dado, " "), texto);
  return (semDados.match(/\p{L}+/gu) ?? []).filter(
    (palavra) => ACENTO.test(palavra) || COMUNS.has(palavra.toLowerCase()),
  );
}

/** Todos os textos de um catálogo. As funções são chamadas com 2 em cada argumento. */
export function textosDe(catalogo: unknown): string[] {
  if (typeof catalogo === "string") {
    return [catalogo];
  }
  if (typeof catalogo === "function") {
    const funcao = catalogo as (...argumentos: unknown[]) => unknown;
    return textosDe(funcao(...Array.from({ length: funcao.length }, () => 2)));
  }
  return typeof catalogo === "object" && catalogo !== null ? Object.values(catalogo).flatMap(textosDe) : [];
}

/**
 * Importa com a página em inglês, na ordem do main.tsx: os módulos primeiro, o inglês do JS inicial depois.
 * Os módulos são novos: compare só com o que vier desta importação.
 */
export async function importarEmIngles<T>(importar: () => Promise<T>): Promise<T> {
  document.cookie = `${COOKIE}=en; path=/`;
  vi.resetModules();
  const modulo = await importar();
  const { aplicarIdioma } = await import("../idioma/inicial");
  await aplicarIdioma();
  return modulo;
}

afterEach(() => {
  if (typeof document !== "undefined" && document.cookie.includes(`${COOKIE}=`)) {
    document.cookie = `${COOKIE}=; path=/; max-age=0`;
    vi.resetModules();
  }
});
