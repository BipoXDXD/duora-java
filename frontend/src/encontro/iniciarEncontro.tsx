import { StrictMode } from "react";
import { createRoot, type Root } from "react-dom/client";
import { carregarCenario, CENARIO_PADRAO } from "../cenario/carregar";
import type { CenarioFront } from "../cenario/tipos";
import { ErroDeCenario } from "../componentes/ErroDeCenario";
import { TelaDoEncontro } from "./TelaDoEncontro";

const ID_CENARIO_VALIDO = /^[a-z0-9-]+$/;

async function descobrirCenarioDoEncontro(): Promise<string> {
  try {
    const resp = await fetch("/api/encontro", {
      method: "GET",
      headers: { "X-Duora": "1", Accept: "application/json" },
      credentials: "same-origin",
      cache: "no-store",
    });
    if (resp.status !== 200) {
      return CENARIO_PADRAO;
    }
    const dados = (await resp.json()) as { cenario?: unknown } | null;
    if (typeof dados?.cenario === "string" && ID_CENARIO_VALIDO.test(dados.cenario)) {
      return dados.cenario;
    }
  } catch {
    // Fallback seguro para o cenário padrão; a TelaDoEncontro trata a conexão e sincroniza se preciso.
  }
  return CENARIO_PADRAO;
}

/** Ponto de entrada preguiçoso da rota /encontro, separado do bundle inicial da raiz. */
export async function iniciarEncontro(
  raiz: HTMLElement,
  carregar: (id: string) => Promise<CenarioFront> = carregarCenario,
): Promise<Root> {
  const root = createRoot(raiz);
  const pedido = await descobrirCenarioDoEncontro();
  let cenario: CenarioFront;
  try {
    cenario = await carregar(pedido);
  } catch (erro) {
    if (pedido !== CENARIO_PADRAO) {
      try {
        cenario = await carregar(CENARIO_PADRAO);
      } catch (erroPadrao) {
        console.error("Não foi possível carregar o cenário:", erroPadrao);
        root.render(
          <StrictMode>
            <ErroDeCenario />
          </StrictMode>,
        );
        return root;
      }
    } else {
      console.error("Não foi possível carregar o cenário:", erro);
      root.render(
        <StrictMode>
          <ErroDeCenario />
        </StrictMode>,
      );
      return root;
    }
  }
  root.render(
    <StrictMode>
      <TelaDoEncontro cenario={cenario} carregarCenario={carregar} />
    </StrictMode>,
  );
  return root;
}
