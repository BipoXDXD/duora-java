import { describe, expect, it } from "vitest";
import type { Geometria3D } from "./dados";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";

describe("dados 3D", () => {
  it("geometria do terraço traz câmeras desktop e mobile e posters", () => {
    const g: Geometria3D = cenarioDoTerraco().geometria;

    expect(g.versao).toBe(1);
    expect(g.camera.desktop.fov).toBeGreaterThan(0);
    expect(g.camera.mobile.fov).toBeGreaterThan(0);
    expect(g.posters.crepusculo).toContain("poster-crepusculo.webp");
  });
});
