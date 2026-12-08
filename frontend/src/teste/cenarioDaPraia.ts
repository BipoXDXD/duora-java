import cenarioJson from "../../../src/main/resources/static/assets/cenarios/praia/cenario.json?raw";
import cenaJson from "../../../src/main/resources/static/assets/cenarios/praia/cena/cena3d.json?raw";
import { lerCenario } from "../cenario/ler";
import type { CenarioFront } from "../cenario/tipos";

/** Os dois JSON da praia decodificados de novo a cada chamada. */
export function jsonsDaPraia(): { cenario: unknown; geometria: unknown } {
  return { cenario: JSON.parse(cenarioJson) as unknown, geometria: JSON.parse(cenaJson) as unknown };
}

/** A praia lida dos arquivos servidos, como o front recebe do carregarCenario. */
export function cenarioDaPraia(): CenarioFront {
  const { cenario, geometria } = jsonsDaPraia();
  return lerCenario(cenario, geometria, "praia");
}
