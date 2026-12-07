import * as THREE from "three";
import { describe, expect, it, vi } from "vitest";
import { cenarioDaPraia } from "../teste/cenarioDaPraia";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { CENARIO_MINIMO } from "../teste/cenarioMinimo";
import { criarCenaDoCenario, criarMotor3D } from "./criarMotor3D";
import type { CarregadorModelos } from "./recursos";

function carregadorFalso(): CarregadorModelos {
  return {
    carregar: () => Promise.resolve(null),
    destruir: () => {},
  };
}

describe("criarCenaDoCenario", () => {
  it("despacha terraco, praia e fallback greybox por cenario.id", () => {
    const sTerraco = new THREE.Scene();
    const cTerraco = criarCenaDoCenario(sTerraco, cenarioDoTerraco(), carregadorFalso(), vi.fn(), vi.fn());
    expect(sTerraco.getObjectByName("terraco-piso")).toBeDefined();
    cTerraco.destruir();

    const sPraia = new THREE.Scene();
    const cPraia = criarCenaDoCenario(sPraia, cenarioDaPraia(), carregadorFalso(), vi.fn(), vi.fn());
    expect(sPraia.getObjectByName("praia-mar")).toBeDefined();
    cPraia.destruir();

    const sMinimo = new THREE.Scene();
    const cMinimo = criarCenaDoCenario(sMinimo, CENARIO_MINIMO, carregadorFalso(), vi.fn(), vi.fn());
    expect(sMinimo.getObjectByName("terraco-piso")).toBeUndefined();
    expect(sMinimo.getObjectByName("praia-mar")).toBeUndefined();
    cMinimo.destruir();
  });
});

describe("criarMotor3D", () => {
  it("entra em fallback quando WebGL2 nao esta disponivel e registra telemetria", () => {
    const fetchFalso = vi.fn<typeof fetch>().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchFalso);
    try {
      const canvas = document.createElement("canvas");
      vi.spyOn(canvas, "getContext").mockReturnValue(null);
      const conteiner = document.createElement("div");
      const cenario = cenarioDaPraia();
      const aoProjetar = vi.fn();
      const aoFicarPronto = vi.fn();
      const aoMudarEstadoWebGL = vi.fn();

      const motor = criarMotor3D({
        canvas,
        conteiner,
        cenario,
        momentoInicial: "crepusculo",
        ladoEventoInicial: null,
        movimentoReduzido: () => true,
        aoProjetar,
        aoEventoPeriodico: vi.fn(),
        aoFicarPronto,
        aoMudarEstadoWebGL,
      });

      expect(aoMudarEstadoWebGL).toHaveBeenCalledWith("fallback");
      expect(aoProjetar).toHaveBeenCalledWith(expect.objectContaining({ C1: cenario.geometria.lugares.C1?.fallback }));
      expect(aoFicarPronto).toHaveBeenCalledOnce();
      expect(fetchFalso).toHaveBeenCalledWith(
        "/api/metricas/cena",
        expect.objectContaining({
          method: "POST",
          body: JSON.stringify({ cenario: "praia", evento: "fallback" }),
        }),
      );
      motor.destruir();
    } finally {
      vi.unstubAllGlobals();
    }
  });
});
