import * as THREE from "three";
import { describe, expect, it, vi } from "vitest";
import type { Visao } from "../../dominio/visao";
import { cenarioDoTerraco } from "../../teste/cenarioDoTerraco";
import type { CarregadorModelos } from "../recursos";
import { criarGerenciadorProps } from "./base";

function criarVisaoPecas(pecas: Visao["pecas"]): Visao {
  return {
    fase: "MONTANDO",
    versao: 1,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bruno", conectado: true },
    convite: null,
    pecas,
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 3 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "resumo",
  };
}

describe("criarGerenciadorProps", () => {
  it("reconcilia props por diff sem recarregar nem descartar recursos do cache", async () => {
    const cenario = cenarioDoTerraco();
    const scene = new THREE.Scene();

    const geoCache = new THREE.BoxGeometry(0.4, 0.5, 0.4);
    const matCache = new THREE.MeshStandardMaterial();
    const disposeGeo = vi.spyOn(geoCache, "dispose");
    const disposeMat = vi.spyOn(matCache, "dispose");

    const carregar = vi.fn(() => {
      const raiz = new THREE.Group();
      raiz.add(new THREE.Mesh(geoCache, matCache));
      return Promise.resolve(raiz);
    });
    const carregador: CarregadorModelos = { carregar, destruir: vi.fn() };

    const gerenciador = criarGerenciadorProps(scene, cenario, carregador, vi.fn());

    gerenciador.atualizarVisao(
      criarVisaoPecas([
        { peca: "telescopio", assento: "A", lugar: "C1" },
        { peca: "banco", assento: "B", lugar: "C2" },
      ]),
    );
    await vi.waitFor(() => {
      expect(scene.getObjectByName("prop-peca-telescopio")).toBeDefined();
      expect(scene.getObjectByName("prop-peca-banco")).toBeDefined();
    });
    expect(carregar).toHaveBeenCalledTimes(2);

    const refTelescopioAntes = scene.getObjectByName("prop-peca-telescopio");

    // Nova visão mantendo os mesmos props não recarrega nem remove objetos da cena
    gerenciador.atualizarVisao(
      criarVisaoPecas([
        { peca: "telescopio", assento: "A", lugar: "C1" },
        { peca: "banco", assento: "B", lugar: "C2" },
      ]),
    );
    expect(carregar).toHaveBeenCalledTimes(2);
    expect(scene.getObjectByName("prop-peca-telescopio")).toBe(refTelescopioAntes);

    // Remover um prop retira da cena sem chamar dispose nos recursos do cache
    gerenciador.atualizarVisao(criarVisaoPecas([{ peca: "telescopio", assento: "A", lugar: "C1" }]));
    expect(scene.getObjectByName("prop-peca-banco")).toBeUndefined();
    expect(scene.getObjectByName("prop-peca-telescopio")).toBe(refTelescopioAntes);
    expect(disposeGeo).not.toHaveBeenCalled();
    expect(disposeMat).not.toHaveBeenCalled();

    // Destruir o gerenciador também preserva recursos compartilhados do carregador
    gerenciador.destruir();
    expect(scene.getObjectByName("prop-peca-telescopio")).toBeUndefined();
    expect(disposeGeo).not.toHaveBeenCalled();
    expect(disposeMat).not.toHaveBeenCalled();
  });

  it("descarta geometria e material de box fallback criado localmente ao remover ou destruir", async () => {
    const cenario = cenarioDoTerraco();
    const scene = new THREE.Scene();
    const carregador: CarregadorModelos = {
      carregar: vi.fn(() => Promise.resolve(null)),
      destruir: vi.fn(),
    };

    const gerenciador = criarGerenciadorProps(scene, cenario, carregador, vi.fn());
    gerenciador.atualizarVisao(criarVisaoPecas([{ peca: "manta", assento: "A", lugar: "L1" }]));

    await vi.waitFor(() => {
      expect(scene.getObjectByName("prop-peca-manta")).toBeDefined();
    });

    const fallback = scene.getObjectByName("prop-peca-manta") as THREE.Mesh;
    const disposeGeo = vi.spyOn(fallback.geometry, "dispose");
    const disposeMat = vi.spyOn(fallback.material as THREE.Material, "dispose");

    gerenciador.destruir();
    expect(disposeGeo).toHaveBeenCalledTimes(1);
    expect(disposeMat).toHaveBeenCalledTimes(1);
  });
});
