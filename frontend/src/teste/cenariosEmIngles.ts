import praiaJson from "../../../src/main/resources/static/assets/cenarios/praia/textos.en.json?raw";
import terracoJson from "../../../src/main/resources/static/assets/cenarios/terraco/textos.en.json?raw";
import { lerCenario } from "../cenario/ler";
import { aplicarTextos } from "../cenario/textosDoCenario";
import type { CenarioFront } from "../cenario/tipos";
import { jsonsDaPraia } from "./cenarioDaPraia";
import { jsonsDoTerraco } from "./cenarioDoTerraco";

/** Os textos em inglês decodificados de novo a cada chamada: o teste pode alterá-los à vontade. */
export const textosDoTerracoEmIngles = (): unknown => JSON.parse(terracoJson) as unknown;
export const textosDaPraiaEmIngles = (): unknown => JSON.parse(praiaJson) as unknown;

/** Importe este módulo com importarEmIngles: a legenda traduz o lado pelo idioma da página. */
export function terracoEmIngles(): CenarioFront {
  const { cenario, geometria } = jsonsDoTerraco();
  return lerCenario(aplicarTextos(cenario, textosDoTerracoEmIngles()), geometria, "terraco");
}

export function praiaEmIngles(): CenarioFront {
  const { cenario, geometria } = jsonsDaPraia();
  return lerCenario(aplicarTextos(cenario, textosDaPraiaEmIngles()), geometria, "praia");
}
