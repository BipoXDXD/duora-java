import * as THREE from "three";
import { describe, expect, it, vi } from "vitest";
import type { Visao } from "../../dominio/visao";
import { cenarioDoTerraco } from "../../teste/cenarioDoTerraco";
import type { CarregadorModelos } from "../recursos";
import { criarCenaTerraco } from "./terraco";

function carregadorFalso(): CarregadorModelos {
  return {
    async carregar() {
      const grupo = new THREE.Group();
      grupo.add(new THREE.Mesh(new THREE.BoxGeometry(0.4, 0.6, 0.4), new THREE.MeshStandardMaterial()));
      return Promise.resolve(grupo);
    },
    destruir() {},
  };
}

function criarVisaoBase(overrides: Partial<Visao> = {}): Visao {
  return {
    fase: "MONTANDO",
    versao: 1,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bruno", conectado: true },
    convite: null,
    pecas: [
      { peca: "telescopio", assento: "A", lugar: "C1" },
      { peca: "banco", assento: "B", lugar: "C2" },
      { peca: "lanterna", assento: "B", lugar: "R2" },
      { peca: "garrafa", assento: "B", lugar: "R1" },
    ],
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 0 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "resumo",
    ...overrides,
  };
}

function contarDrawCallsVisiveis(scene: THREE.Scene): number {
  let total = 0;
  scene.traverseVisible((obj) => {
    if (obj instanceof THREE.Mesh || obj instanceof THREE.Points || obj instanceof THREE.Line) {
      total += 1;
    }
  });
  return total;
}

describe("criarCenaTerraco", () => {
  it("monta arquitetura 3D completa com luz direcional unica com sombra e estrelas deterministicas", () => {
    const cenario = cenarioDoTerraco();
    const sceneA = new THREE.Scene();
    const sceneB = new THREE.Scene();

    const cenaA = criarCenaTerraco(sceneA, cenario, carregadorFalso(), vi.fn(), vi.fn());
    const cenaB = criarCenaTerraco(sceneB, cenario, carregadorFalso(), vi.fn(), vi.fn());

    expect(sceneA.getObjectByName("terraco-piso")).toBeDefined();
    expect(sceneA.getObjectByName("terraco-mureta")).toBeDefined();
    expect(sceneA.getObjectByName("terraco-guarda-corpo")).toBeDefined();
    expect(sceneA.getObjectByName("terraco-horizonte")).toBeDefined();
    expect(sceneA.getObjectByName("terraco-ceu")).toBeDefined();
    expect(sceneA.getObjectByName("terraco-lua")).toBeDefined();

    const estrelasA = sceneA.getObjectByName("terraco-estrelas") as THREE.Points | undefined;
    const estrelasB = sceneB.getObjectByName("terraco-estrelas") as THREE.Points | undefined;
    expect(estrelasA).toBeInstanceOf(THREE.Points);
    expect(estrelasB).toBeInstanceOf(THREE.Points);
    const posA = Array.from((estrelasA?.geometry.getAttribute("position") as THREE.BufferAttribute).array);
    const posB = Array.from((estrelasB?.geometry.getAttribute("position") as THREE.BufferAttribute).array);
    expect(posA).toEqual(posB);

    const luzesComSombra: THREE.Light[] = [];
    let temHemisferio = false;
    sceneA.traverse((obj) => {
      if (obj instanceof THREE.HemisphereLight) temHemisferio = true;
      if (obj instanceof THREE.Light && obj.castShadow) luzesComSombra.push(obj);
    });
    expect(temHemisferio).toBe(true);
    expect(luzesComSombra).toHaveLength(1);
    expect(luzesComSombra[0]).toBeInstanceOf(THREE.DirectionalLight);

    expect(contarDrawCallsVisiveis(sceneA)).toBeLessThanOrEqual(30);

    cenaA.destruir();
    cenaB.destruir();
  });

  it("abre com duas lanternas em escala 0.5 em L2 e R2 na abertura acender-junto", async () => {
    const cenario = cenarioDoTerraco();
    const scene = new THREE.Scene();
    const cena = criarCenaTerraco(scene, cenario, carregadorFalso(), vi.fn(), vi.fn());

    cena.atualizarVisao(
      criarVisaoBase({
        pecas: [],
        abertura: { ativa: false, voceTocou: true, outroTocou: true, acesa: true },
      }),
    );

    await vi.waitFor(() => {
      expect(scene.getObjectByName("prop-abertura-A")).toBeDefined();
      expect(scene.getObjectByName("prop-abertura-B")).toBeDefined();
    });

    const lanternaA = scene.getObjectByName("prop-abertura-A");
    const lanternaB = scene.getObjectByName("prop-abertura-B");
    expect(lanternaA?.scale.x).toBeCloseTo(0.5, 4);
    expect(lanternaB?.scale.x).toBeCloseTo(0.5, 4);
    expect(lanternaA?.position.x).toBeCloseTo(cenario.geometria.lugares.L2?.pos[0] ?? 0, 4);
    expect(lanternaB?.position.x).toBeCloseTo(cenario.geometria.lugares.R2?.pos[0] ?? 0, 4);

    cena.destruir();
  });

  it("na revelacao mostra chama na lanterna, vapor na garrafa e 4 meteoros deterministicos no ladoTelescopio", async () => {
    const cenario = cenarioDoTerraco();
    const scene = new THREE.Scene();
    const aoEventoPeriodico = vi.fn();
    const cena = criarCenaTerraco(scene, cenario, carregadorFalso(), vi.fn(), aoEventoPeriodico);

    cena.atualizarVisao(criarVisaoBase({ fase: "REVELADO" }));
    cena.definirMomento("noite", true);
    cena.atualizarLadoEvento("esquerdo");

    await vi.waitFor(() => {
      expect(scene.getObjectByName("prop-peca-lanterna")).toBeDefined();
      expect(scene.getObjectByName("prop-peca-garrafa")).toBeDefined();
    });

    cena.atualizar(0, 0, true);

    const ceu = scene.getObjectByName("terraco-ceu") as THREE.Mesh;
    const matCeu = ceu.material as THREE.ShaderMaterial;
    expect(matCeu.uniforms.uMistura?.value).toBe(1);
    expect(matCeu.uniforms.uTempo?.value).toBe(0);

    const vapor = scene.getObjectByName("terraco-vapor") as THREE.Points;
    expect(vapor.visible).toBe(true);
    expect((vapor.material as THREE.ShaderMaterial).uniforms.uTempo?.value).toBe(0);

    const chama = scene.getObjectByName("terraco-chama-lanterna");
    expect(chama?.visible).toBe(true);

    const meteoros = scene.getObjectByName("terraco-meteoros") as THREE.InstancedMesh;
    expect(meteoros).toBeInstanceOf(THREE.InstancedMesh);
    expect(meteoros.visible).toBe(true);
    expect(meteoros.count).toBe(4);
    const matriz = new THREE.Matrix4();
    const pos = new THREE.Vector3();
    for (let i = 0; i < 4; i++) {
      meteoros.getMatrixAt(i, matriz);
      pos.setFromMatrixPosition(matriz);
      expect(pos.x).toBeLessThan(0);
    }
    expect(aoEventoPeriodico).not.toHaveBeenCalled();

    // Espelhar para o lado direito move os 4 meteoros para x > 0
    cena.atualizarLadoEvento("direito");
    cena.atualizar(0, 0, true);
    for (let i = 0; i < 4; i++) {
      meteoros.getMatrixAt(i, matriz);
      pos.setFromMatrixPosition(matriz);
      expect(pos.x).toBeGreaterThan(0);
    }

    // Sem movimento reduzido, avancar o tempo anima shaders e dispara evento periodico
    cena.atualizar(3.5, 0.1, false);
    expect(matCeu.uniforms.uTempo?.value).toBeCloseTo(3.5, 4);
    expect(aoEventoPeriodico).toHaveBeenCalled();

    expect(contarDrawCallsVisiveis(scene)).toBeLessThanOrEqual(30);

    cena.destruir();
  });

  it("destruir libera todas as geometrias, materiais e texturas sem sobras na cena", () => {
    const cenario = cenarioDoTerraco();
    const scene = new THREE.Scene();
    const cena = criarCenaTerraco(scene, cenario, carregadorFalso(), vi.fn(), vi.fn());

    const spies: Array<ReturnType<typeof vi.spyOn>> = [];
    scene.traverse((obj) => {
      if (obj instanceof THREE.Mesh || obj instanceof THREE.Points || obj instanceof THREE.Line) {
        spies.push(vi.spyOn(obj.geometry, "dispose"));
        const mats = Array.isArray(obj.material) ? obj.material : [obj.material];
        for (const mat of mats) {
          if (mat instanceof THREE.Material) {
            spies.push(vi.spyOn(mat, "dispose"));
          }
        }
      }
    });

    expect(spies.length).toBeGreaterThan(0);
    cena.destruir();

    for (const spy of spies) {
      expect(spy).toHaveBeenCalled();
    }
  });
});
