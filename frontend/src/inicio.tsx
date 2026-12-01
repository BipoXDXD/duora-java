import { type ReactElement, StrictMode } from "react";
import { createRoot, type Root } from "react-dom/client";
import { App } from "./App";
import { carregarCenario, CENARIO_PADRAO } from "./cenario/carregar";
import type { CenarioFront } from "./cenario/tipos";
import { ErroDeCenario } from "./componentes/ErroDeCenario";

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
  let cenario: CenarioFront;
  try {
    cenario = await carregar(CENARIO_PADRAO);
  } catch (erro) {
    console.error("Não foi possível carregar o cenário:", erro);
    return montar(raiz, <ErroDeCenario />);
  }
  return montar(raiz, <App convite={convite} cenario={cenario} acesso={acesso} />);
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
