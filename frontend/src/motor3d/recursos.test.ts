import * as THREE from "three";
import { GLTFLoader, type GLTF } from "three/addons/loaders/GLTFLoader.js";
import { describe, expect, it, vi } from "vitest";
import { criarCarregadorModelos, disposeObjeto3D } from "./recursos";

describe("disposeObjeto3D", () => {
  it("libera geometria, material e texturas recursivamente", () => {
    const grupo = new THREE.Group();
    const geo = new THREE.BoxGeometry(1, 1, 1);
    const tex = new THREE.DataTexture(new Uint8Array([255, 255, 255, 255]), 1, 1);
    const mat = new THREE.MeshStandardMaterial({ map: tex });
    const mesh = new THREE.Mesh(geo, mat);
    grupo.add(mesh);

    const spyGeo = vi.spyOn(geo, "dispose");
    const spyTex = vi.spyOn(tex, "dispose");
    const spyMat = vi.spyOn(mat, "dispose");

    disposeObjeto3D(grupo);

    expect(spyGeo).toHaveBeenCalledOnce();
    expect(spyTex).toHaveBeenCalledOnce();
    expect(spyMat).toHaveBeenCalledOnce();
  });
});

describe("criarCarregadorModelos.carregarTextura", () => {
  it("configura srgb/linear/wrap/repeat/anisotropia em cache e descarta em destruir", async () => {
    const texFake = new THREE.Texture(document.createElement("img"));
    const spyDispose = vi.spyOn(texFake, "dispose");
    const spyLoadAsync = vi.spyOn(THREE.TextureLoader.prototype, "loadAsync").mockResolvedValue(texFake);

    try {
      const carregador = criarCarregadorModelos(8);
      const tex = await carregador.carregarTextura?.("/assets/teste-normal.webp", {
        srgb: false,
        wrap: true,
        repeat: [4, 3],
        anisotropia: 6,
      });

      expect(tex).toBe(texFake);
      expect(texFake.colorSpace).toBe(THREE.NoColorSpace);
      expect(texFake.wrapS).toBe(THREE.RepeatWrapping);
      expect(texFake.wrapT).toBe(THREE.RepeatWrapping);
      expect(texFake.repeat.x).toBe(4);
      expect(texFake.repeat.y).toBe(3);
      expect(texFake.anisotropy).toBe(6);

      carregador.destruir();
      await Promise.resolve();
      expect(spyDispose).toHaveBeenCalledOnce();
      expect(await carregador.carregarTextura?.("/assets/teste-normal.webp")).toBeNull();
    } finally {
      spyLoadAsync.mockRestore();
    }
  });
});

describe("criarCarregadorModelos.carregar (pendências)", () => {
  it("notifica transição 1 -> 0 após conclusão do GLB e resolução dos callbacks do chamador", async () => {
    const grupoFake = new THREE.Group();
    const spyLoadAsync = vi
      .spyOn(GLTFLoader.prototype, "loadAsync")
      .mockResolvedValue({ scene: grupoFake } as unknown as GLTF);
    const historico: number[] = [];

    try {
      const carregador = criarCarregadorModelos(4, (pendentes) => {
        historico.push(pendentes);
      });
      const promessa = carregador.carregar("/assets/teste.glb");
      expect(historico).toEqual([1]);

      const modelo = await promessa;
      expect(modelo).not.toBeNull();
      await vi.waitFor(() => {
        expect(historico).toEqual([1, 0]);
      });
      carregador.destruir();
    } finally {
      spyLoadAsync.mockRestore();
    }
  });
});
