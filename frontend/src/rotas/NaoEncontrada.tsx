import { LINK_DE_ACAO, TITULO_DA_CASCA } from "../componentes/estilos";
import { emIdioma } from "../idioma/idioma";

// Aqui, e não num textos.ts: este arquivo tem chunk próprio (casca-comum, em vite.config.ts).
const NAO_ENCONTRADA = emIdioma({
  pt: {
    titulo: "Página não encontrada",
    tituloDaAba: "Página não encontrada · Duora",
    texto: "Este endereço não leva a nenhuma página do Duora. Confira se o link chegou completo.",
    voltarAoTerraco: "Voltar ao terraço",
  },
  en: {
    titulo: "Page not found",
    tituloDaAba: "Page not found · Duora",
    texto: "This address doesn't lead to any page on Duora. Check that you have the full link.",
    voltarAoTerraco: "Back to the terrace",
  },
});

/**
 * Endereço fora das rotas da casca. O link volta ao terraço com recarga completa (um <a> comum, não
 * o Link do router): "/" é o app do encontro, que a casca não monta.
 */
export function NaoEncontrada() {
  return (
    <>
      <title>{NAO_ENCONTRADA.tituloDaAba}</title>
      <h1 className={TITULO_DA_CASCA}>{NAO_ENCONTRADA.titulo}</h1>
      <p className="mt-(--e-4) mb-0 text-texto-2 text-[1.125rem] leading-[1.5]">{NAO_ENCONTRADA.texto}</p>
      <a href="/" className={`mt-(--e-6) ${LINK_DE_ACAO}`}>
        {NAO_ENCONTRADA.voltarAoTerraco}
      </a>
    </>
  );
}
