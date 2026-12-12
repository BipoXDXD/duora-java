import { expect, it } from "vitest";
import { nomePeloCodigo } from "../telas/encontrar/textos";
import { CONVITE_NA_CONVERSA, PROXIMO_PASSO } from "./textos";

// A conversa recebe só o código do cenário; a frase não depende do gênero do nome.
it.each([
  ["terraco", "O Terraço Estrelado"],
  ["praia", "O Pôr do Sol Vermelho"],
])("os convites da conversa dizem o nome do cenário %s", (codigo, nome) => {
  expect(CONVITE_NA_CONVERSA.recebido(nomePeloCodigo(codigo))).toBe(`Convite para um encontro. Cenário: ${nome}.`);
  expect(PROXIMO_PASSO.sugestao(nomePeloCodigo(codigo))).toBe(`Que tal um segundo encontro? Cenário: ${nome}.`);
});
