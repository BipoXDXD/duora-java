import * as THREE from "three";
import { describe, expect, it, vi } from "vitest";
import { disposeObjeto3D } from "./recursos";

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
