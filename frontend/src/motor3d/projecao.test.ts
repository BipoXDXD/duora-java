import * as THREE from "three";
import { describe, expect, it } from "vitest";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { coordenadasFallback, projetarPonto3D } from "./projecao";

describe("projecao", () => {
  it("projeta ponto central no centro normalizado da câmera", () => {
    const camera = new THREE.PerspectiveCamera(45, 16 / 9, 0.1, 100);
    camera.position.set(0, 0, 10);
    camera.lookAt(0, 0, 0);
    camera.updateMatrixWorld();

    const ponto = projetarPonto3D([0, 0, 0], 0, camera);

    expect(ponto.x).toBeCloseTo(0.5, 4);
    expect(ponto.y).toBeCloseTo(0.5, 4);
  });

  it("limita coordenadas projetadas dentro da margem segura do palco", () => {
    const camera = new THREE.PerspectiveCamera(45, 1, 0.1, 100);
    camera.position.set(0, 0, 5);
    camera.lookAt(0, 0, 0);
    camera.updateMatrixWorld();

    const ponto = projetarPonto3D([100, -100, 0], 0, camera);

    expect(ponto.x).toBe(0.96);
    expect(ponto.y).toBe(0.96);
  });

  it("coordenadasFallback usa os pontos normalizados do cena3d.json", () => {
    const c = cenarioDoTerraco();
    const mapa = coordenadasFallback(c.geometria);

    expect(mapa.C1).toEqual(c.geometria.lugares.C1?.fallback);
    expect(mapa.R2).toEqual(c.geometria.lugares.R2?.fallback);
  });
});
