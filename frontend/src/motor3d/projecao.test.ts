import * as THREE from "three";
import { describe, expect, it } from "vitest";
import { cenarioDaPraia } from "../teste/cenarioDaPraia";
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

  it.each([
    { nome: "terraco", carregar: cenarioDoTerraco },
    { nome: "praia", carregar: cenarioDaPraia },
  ])(
    "$nome mantém todos os lugares dentro do palco e sem sobreposição de toque em mobile, landscape e desktop",
    ({ carregar }) => {
      const { geometria } = carregar();
      const viewports = [
        { nome: "mobile", largura: 437, altura: 246 },
        { nome: "landscape", largura: 490, altura: 276 },
        { nome: "desktop", largura: 980, altura: 551 },
      ] as const;

      for (const vp of viewports) {
        const cfg = vp.largura < 640 ? geometria.camera.mobile : geometria.camera.desktop;
        const camera = new THREE.PerspectiveCamera(cfg.fov, vp.largura / vp.altura, 0.1, 120);
        camera.position.set(cfg.pos[0], cfg.pos[1], cfg.pos[2]);
        camera.lookAt(cfg.alvo[0], cfg.alvo[1], cfg.alvo[2]);
        camera.updateMatrixWorld();

        const pontos = Object.entries(geometria.lugares).map(([id, lugar]) => {
          const p = projetarPonto3D(lugar.pos, 0, camera);
          return { id, xPx: p.x * vp.largura, yPx: p.y * vp.altura };
        });

        for (const p of pontos) {
          expect(p.xPx, `${vp.nome}:${p.id}.x`).toBeGreaterThanOrEqual(20);
          expect(p.xPx, `${vp.nome}:${p.id}.x`).toBeLessThanOrEqual(vp.largura - 20);
          expect(p.yPx, `${vp.nome}:${p.id}.y`).toBeGreaterThanOrEqual(20);
          expect(p.yPx, `${vp.nome}:${p.id}.y`).toBeLessThanOrEqual(vp.altura - 20);
        }

        for (let i = 0; i < pontos.length; i += 1) {
          for (let j = i + 1; j < pontos.length; j += 1) {
            const a = pontos[i];
            const b = pontos[j];
            if (!a || !b) {
              continue;
            }
            const dx = Math.abs(a.xPx - b.xPx);
            const dy = Math.abs(a.yPx - b.yPx);
            expect(Math.max(dx, dy), `${vp.nome}:${a.id}-${b.id}`).toBeGreaterThanOrEqual(24);
          }
        }
      }
    },
  );
});
