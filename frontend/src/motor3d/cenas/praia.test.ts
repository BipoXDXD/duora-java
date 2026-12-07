import * as THREE from "three";
import { describe, expect, it, vi } from "vitest";
import type { Visao } from "../../dominio/visao";
import { cenarioDaPraia } from "../../teste/cenarioDaPraia";
import type { CarregadorModelos } from "../recursos";
import { criarCenaPraia } from "./praia";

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

function criarVisaoPraia(overrides: Partial<Visao> = {}): Visao {
  return {
    fase: "MONTANDO",
    versao: 1,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bruno", conectado: true },
    convite: null,
    pecas: [
      { peca: "cadeira", assento: "A", lugar: "C1" },
      { peca: "fogueira", assento: "B", lugar: "C2" },
      { peca: "tocha", assento: "B", lugar: "R2" },
      { peca: "violao", assento: "A", lugar: "L1" },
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

describe("criarCenaPraia", () => {
  it("monta areia modelada, shader de mar, skydome de por do sol, sol, estrelas e luz unica com sombra", () => {
    const cenario = cenarioDaPraia();
    const scene = new THREE.Scene();
    const cena = criarCenaPraia(scene, cenario, carregadorFalso(), vi.fn(), vi.fn());

    const areia = scene.getObjectByName("praia-areia") as THREE.Mesh | undefined;
    expect(areia).toBeInstanceOf(THREE.Mesh);
    const posAreia = areia?.geometry.getAttribute("position") as THREE.BufferAttribute;
    let temVariacaoAltura = false;
    for (let i = 0; i < posAreia.count; i++) {
      if (Math.abs(posAreia.getY(i)) > 0.01) {
        temVariacaoAltura = true;
        break;
      }
    }
    expect(temVariacaoAltura).toBe(true);

    const mar = scene.getObjectByName("praia-mar") as THREE.Mesh | undefined;
    expect(mar).toBeInstanceOf(THREE.Mesh);
    expect(mar?.material).toBeInstanceOf(THREE.ShaderMaterial);

    expect(scene.getObjectByName("praia-ceu")).toBeDefined();
    expect(scene.getObjectByName("praia-sol")).toBeDefined();
    expect(scene.getObjectByName("praia-estrelas")).toBeDefined();

    const luzesComSombra: THREE.Light[] = [];
    let temHemisferio = false;
    scene.traverse((obj) => {
      if (obj instanceof THREE.HemisphereLight) temHemisferio = true;
      if (obj instanceof THREE.Light && obj.castShadow) luzesComSombra.push(obj);
    });
    expect(temHemisferio).toBe(true);
    expect(luzesComSombra).toHaveLength(1);
    expect(luzesComSombra[0]).toBeInstanceOf(THREE.DirectionalLight);
    expect(contarDrawCallsVisiveis(scene)).toBeLessThanOrEqual(30);

    cena.destruir();
  });

  it("abre com duas tochas em L2 e R2 na abertura acender-junto", async () => {
    const cenario = cenarioDaPraia();
    const scene = new THREE.Scene();
    const cena = criarCenaPraia(scene, cenario, carregadorFalso(), vi.fn(), vi.fn());

    cena.atualizarVisao(
      criarVisaoPraia({
        pecas: [],
        abertura: { ativa: false, voceTocou: true, outroTocou: true, acesa: true },
      }),
    );

    await vi.waitFor(() => {
      expect(scene.getObjectByName("prop-abertura-A")).toBeDefined();
      expect(scene.getObjectByName("prop-abertura-B")).toBeDefined();
    });

    const tochaA = scene.getObjectByName("prop-abertura-A");
    const tochaB = scene.getObjectByName("prop-abertura-B");
    expect(tochaA?.scale.x).toBeCloseTo(0.55, 4);
    expect(tochaB?.scale.x).toBeCloseTo(0.55, 4);
    expect(tochaA?.position.x).toBeCloseTo(cenario.geometria.lugares.L2?.pos[0] ?? 0, 4);
    expect(tochaB?.position.x).toBeCloseTo(cenario.geometria.lugares.R2?.pos[0] ?? 0, 4);

    cena.destruir();
  });

  it("congela uTempo em 0 sob movimentoReduzido e acende fogueira, brasas e onda no ladoCadeira", async () => {
    const cenario = cenarioDaPraia();
    const scene = new THREE.Scene();
    const aoEventoPeriodico = vi.fn();
    const cena = criarCenaPraia(scene, cenario, carregadorFalso(), vi.fn(), aoEventoPeriodico);

    cena.atualizarVisao(criarVisaoPraia({ fase: "REVELADO" }));
    cena.definirMomento("noite", true);
    cena.atualizarLadoEvento("esquerdo");

    await vi.waitFor(() => {
      expect(scene.getObjectByName("prop-peca-fogueira")).toBeDefined();
      expect(scene.getObjectByName("prop-peca-tocha")).toBeDefined();
    });

    cena.atualizar(12.5, 0.1, true);

    const mar = scene.getObjectByName("praia-mar") as THREE.Mesh;
    const matMar = mar.material as THREE.ShaderMaterial;
    expect(matMar.uniforms.uTempo?.value).toBe(0);
    expect(matMar.uniforms.uMistura?.value).toBe(1);
    expect(matMar.uniforms.uLadoOnda?.value).toBe(-1);
    expect(matMar.uniforms.uOndaProgresso?.value).toBeGreaterThan(0);

    const luzFogueira = scene.getObjectByName("praia-luz-fogueira") as THREE.PointLight;
    expect(luzFogueira.intensity).toBeGreaterThan(0);

    const brasas = scene.getObjectByName("praia-brasas") as THREE.Points;
    expect(brasas.visible).toBe(true);
    expect((brasas.material as THREE.ShaderMaterial).uniforms.uTempo?.value).toBe(0);
    expect(aoEventoPeriodico).not.toHaveBeenCalled();

    cena.atualizarLadoEvento("direito");
    cena.atualizar(0, 0, true);
    expect(matMar.uniforms.uLadoOnda?.value).toBe(1);

    // Sem movimento reduzido, uTempo avança e evento periódico dispara
    cena.atualizar(3.5, 0.1, false);
    expect(matMar.uniforms.uTempo?.value).toBeCloseTo(3.5, 4);
    expect(aoEventoPeriodico).toHaveBeenCalled();

    expect(contarDrawCallsVisiveis(scene)).toBeLessThanOrEqual(30);

    cena.destruir();
  });

  it("destruir libera geometrias, materiais e texturas sem vazamentos", () => {
    const cenario = cenarioDaPraia();
    const scene = new THREE.Scene();
    const cena = criarCenaPraia(scene, cenario, carregadorFalso(), vi.fn(), vi.fn());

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
