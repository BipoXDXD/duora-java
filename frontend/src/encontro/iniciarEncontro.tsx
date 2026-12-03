import { StrictMode } from "react";
import { createRoot, type Root } from "react-dom/client";
import { carregarCenario, CENARIO_PADRAO } from "../cenario/carregar";
import type { CenarioFront } from "../cenario/tipos";
import { ErroDeCenario } from "../componentes/ErroDeCenario";
import { TelaDoEncontro } from "./TelaDoEncontro";

/** Ponto de entrada preguiçoso da rota /encontro, separado do bundle inicial da raiz. */
export async function iniciarEncontro(
  raiz: HTMLElement,
  carregar: (id: string) => Promise<CenarioFront> = carregarCenario,
): Promise<Root> {
  const root = createRoot(raiz);
  let cenario: CenarioFront;
  try {
    cenario = await carregar(CENARIO_PADRAO);
  } catch (erro) {
    console.error("Não foi possível carregar o cenário:", erro);
    root.render(
      <StrictMode>
        <ErroDeCenario />
      </StrictMode>,
    );
    return root;
  }
  root.render(
    <StrictMode>
      <TelaDoEncontro cenario={cenario} />
    </StrictMode>,
  );
  return root;
}
