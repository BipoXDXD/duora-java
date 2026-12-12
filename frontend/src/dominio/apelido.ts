// Validação do apelido no navegador, antes de ir ao servidor (que valida de novo).

import { emIdioma } from "../idioma/idioma";

const ERROS = emIdioma({
  pt: {
    vazio: "Escreva um apelido.",
    longo: "Use no máximo 20 caracteres.",
    controle: "Use só letras, números e símbolos comuns.",
  },
  en: {
    vazio: "Enter a nickname.",
    longo: "Use 20 characters or fewer.",
    controle: "Use only letters, numbers, and common symbols.",
  },
});
const CONTROLE = /\p{Cc}/u;
const TAMANHO_MAXIMO = 20;

/** O texto do erro, ou "" quando o apelido serve. Conta caracteres, não unidades UTF-16. */
export function validarApelido(apelido: string): string {
  // Pontos de código, como o servidor conta: um emoji simples vale 1.
  const tamanho = Array.from(apelido).length;
  if (tamanho === 0) {
    return ERROS.vazio;
  }
  if (tamanho > TAMANHO_MAXIMO) {
    return ERROS.longo;
  }
  if (CONTROLE.test(apelido)) {
    return ERROS.controle;
  }
  return "";
}
