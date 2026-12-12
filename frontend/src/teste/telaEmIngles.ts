// Apoio dos testes em inglês: o português que sobrou na tela e os textos que ninguém traduziu.

import { portuguesEm, textosDe } from "./emIngles";

/** Textos das pastas traduzidas em paralelo que aparecem dentro de outras telas. Esvazie ao juntar as frentes. */
const DE_OUTRAS_PASTAS = [
  "Foto de",
  "Sem foto",
  "Verificado",
  "Cancelar",
  "Muitas tentativas. Tente de novo em",
  "minutos",
] as const;

const ATRIBUTOS = ["aria-label", "aria-description", "alt", "title", "placeholder"] as const;

/** O que a pessoa lê ou ouve agora: cada texto, os nomes acessíveis e o título da aba. */
function textosDaTela(): string[] {
  const textos = [document.title];
  const nos = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  while (nos.nextNode() !== null) {
    textos.push(nos.currentNode.textContent ?? "");
  }
  for (const elemento of document.body.querySelectorAll("*")) {
    textos.push(...ATRIBUTOS.map((nome) => elemento.getAttribute(nome) ?? ""));
  }
  return textos;
}

/** As palavras em português na tela; `permitidas` são dados da pessoa, como o apelido. */
export function portuguesNaTela(permitidas: readonly string[] = []): string[] {
  return textosDaTela().flatMap((texto) => portuguesEm(texto, [...permitidas, ...DE_OUTRAS_PASTAS]));
}

/** Os textos que saem idênticos nos dois idiomas: ou valem nos dois, ou ficaram sem tradução. */
export function textosIguais(pt: unknown, en: unknown): string[] {
  const ingleses = textosDe(en);
  return textosDe(pt).filter((texto, i) => texto === ingleses[i] && /\p{L}/u.test(texto));
}
