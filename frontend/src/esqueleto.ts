import { TOPO } from "./componentes/textos";
import { idiomaDaPagina, localeDe } from "./idioma/idioma";

/**
 * Passa para o idioma da página o que o index.html, um arquivo só para os dois idiomas, já pintou: o
 * `lang`, o título da aba e o do esqueleto, que fica na tela até o cenário chegar.
 */
export function escreverEsqueleto(documento: Document): void {
  documento.documentElement.lang = localeDe(idiomaDaPagina);
  documento.title = TOPO.titulo;
  const titulo = documento.querySelector("#raiz .titulo");
  if (titulo !== null) {
    titulo.textContent = TOPO.titulo;
  }
}
