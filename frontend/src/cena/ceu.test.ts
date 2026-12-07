import { describe, expect, it } from "vitest";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { urlsDosPosters } from "./ceu";

const c = cenarioDoTerraco();

describe("posters de fallback", () => {
  it("pré-carrega os posters de crepúsculo e noite", () => {
    expect(urlsDosPosters(c)).toEqual([
      "/assets/cenarios/terraco/posters/poster-crepusculo.webp",
      "/assets/cenarios/terraco/posters/poster-noite.webp",
    ]);
  });
});
