// Os catálogos do JS inicial, que tem teto de tamanho (TamanhoDoJsInicialTest). O português vai nele; o
// inglês é um chunk à parte, aplicado por cima antes de a página montar. Por isso, um módulo do JS inicial
// lê o texto na hora de usar, nunca no topo do arquivo. Catálogo de tela sob demanda usa emIdioma.

import { cena } from "../cena/textos";
import { componentes } from "../componentes/textos";
import { dominio } from "../dominio/textos";
import { encontro } from "../encontro/textos";
import { sessao } from "../sessao/textos";
import { idiomaDaPagina } from "./idioma";

type Grupos = Record<string, object>;

/** Texto faltando ou sobrando em inglês não compila: cada textos.en.ts tem o tipo do português. */
const CATALOGOS: Record<keyof typeof import("./inicial.en"), Grupos> = {
  cena,
  componentes,
  dominio,
  encontro,
  sessao,
};

/** Põe os catálogos do JS inicial no idioma da página. O main.tsx espera isto antes de montar. */
export async function aplicarIdioma(): Promise<void> {
  if (idiomaDaPagina !== "en") {
    return;
  }
  try {
    const ingles: Record<string, Grupos> = { ...(await import("./inicial.en")) };
    for (const [parte, grupos] of Object.entries(CATALOGOS)) {
      for (const [grupo, textos] of Object.entries(grupos)) {
        Object.assign(textos, ingles[parte]?.[grupo]);
      }
    }
  } catch (erro) {
    // Página em português serve melhor que página em branco.
    console.warn("Os textos em inglês não carregaram:", erro);
  }
}
