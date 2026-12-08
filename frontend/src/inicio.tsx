import { type ReactElement, StrictMode } from "react";
import { createRoot, type Root } from "react-dom/client";
import { App } from "./App";
import { carregarCenario, CENARIO_PADRAO } from "./cenario/carregar";
import type { CenarioFront } from "./cenario/tipos";
import { ErroDeCenario } from "./componentes/ErroDeCenario";

const ID_CENARIO_URL = /^[a-z0-9-]+$/;

function lerCenarioInicial(busca: string): string {
  const param = new URLSearchParams(busca).get("cenario");
  return param !== null && ID_CENARIO_URL.test(param) ? param : CENARIO_PADRAO;
}

/**
 * Espera o cenário e só então monta o app; até lá o esqueleto estático do index.html (título e céu
 * da primeira pintura) fica na tela, e o createRoot o troca pelo app ou pela tela de erro.
 * Qualquer falha (cenário inválido ou rede) vira a mensagem em pt-BR; o detalhe vai ao console.
 * Devolve a raiz do React montada (o app ou a tela de erro).
 */
export async function iniciarApp(
  raiz: HTMLElement,
  convite: string | null,
  carregar: (id: string) => Promise<CenarioFront> = carregarCenario,
  acesso: "legado" | "conta" = "legado",
): Promise<Root> {
  const pedido = lerCenarioInicial(typeof location === "object" ? location.search : "");
  let cenario: CenarioFront;
  try {
    cenario = await carregar(pedido);
  } catch (erro) {
    if (pedido !== CENARIO_PADRAO) {
      try {
        cenario = await carregar(CENARIO_PADRAO);
      } catch (erroPadrao) {
        console.error("Não foi possível carregar o cenário:", erroPadrao);
        return montar(raiz, <ErroDeCenario />);
      }
    } else {
      console.error("Não foi possível carregar o cenário:", erro);
      return montar(raiz, <ErroDeCenario />);
    }
  }
  return montar(raiz, <App convite={convite} cenario={cenario} acesso={acesso} carregarCenario={carregar} />);
}

function montar(raiz: HTMLElement, tela: ReactElement): Root {
  const root = createRoot(raiz);
  root.render(<StrictMode>{tela}</StrictMode>);
  return root;
}

/** Documento próprio do encontro com conta; não lê #convite= nem pede o assento legado. */
export function iniciarEncontro(raiz: HTMLElement): Promise<Root> {
  return iniciarApp(raiz, null, carregarCenario, "conta");
}
