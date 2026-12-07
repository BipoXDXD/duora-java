// Classes usadas somente pelas telas carregadas sob demanda (casca de conta, piloto e admin),
// mantidas fora de estilos.ts para não entrar no chunk inicial de "/".

/** Título de uma seção (h2) dentro de uma tela da casca. */
export const TITULO_DE_SECAO = "m-0 font-titulo font-semibold text-[1.375rem] leading-[1.2]";

/** Saída rebaixada de uma tela da casca (Minha conta, o terraço): texto sublinhado, sem cor de ação. */
export const LINK_DE_SAIDA =
  "inline-flex items-center min-h-[44px] text-[0.9375rem] text-texto-2 underline underline-offset-4 hover:text-marfim";
