import * as THREE from "three";
import { GLTFLoader } from "three/addons/loaders/GLTFLoader.js";

function liberarMaterial(material: THREE.Material): void {
  for (const valor of Object.values(material as unknown as Record<string, unknown>)) {
    if (valor instanceof THREE.Texture) {
      valor.dispose();
    }
  }
  material.dispose();
}

/** Libera recursivamente geometrias, materiais, texturas e estado do renderer de uma árvore 3D. */
export function disposeObjeto3D(raiz: THREE.Object3D): void {
  raiz.traverse((filho) => {
    if ("dispose" in filho && typeof (filho as { dispose?: unknown }).dispose === "function") {
      (filho as { dispose: () => void }).dispose();
    }
    if (filho instanceof THREE.Mesh || filho instanceof THREE.Line || filho instanceof THREE.Points) {
      const geometria = filho.geometry as THREE.BufferGeometry | undefined;
      geometria?.dispose();
      const materiais: unknown = filho.material;
      if (Array.isArray(materiais)) {
        for (const item of materiais) {
          if (item instanceof THREE.Material) {
            liberarMaterial(item as THREE.Material);
          }
        }
      } else if (materiais instanceof THREE.Material) {
        liberarMaterial(materiais as THREE.Material);
      }
    }
  });
}

export interface CarregadorModelos {
  carregar(url: string): Promise<THREE.Group | null>;
  destruir(): void;
}

/** Carrega `.glb` com cache por URL e descarte automático caso destruído durante o download. */
export function criarCarregadorModelos(): CarregadorModelos {
  const loader = new GLTFLoader();
  const cache = new Map<string, Promise<THREE.Group | null>>();
  let destruido = false;
  const estaDestruido = () => destruido;

  return {
    async carregar(url) {
      if (estaDestruido()) {
        return null;
      }
      let promessa = cache.get(url);
      if (!promessa) {
        promessa = loader
          .loadAsync(url)
          .then((gltf) => {
            if (estaDestruido()) {
              disposeObjeto3D(gltf.scene);
              return null;
            }
            return gltf.scene;
          })
          .catch(() => null);
        cache.set(url, promessa);
      }
      const modelo = await promessa;
      if (estaDestruido() || modelo === null) {
        return null;
      }
      return modelo.clone(true);
    },
    destruir() {
      destruido = true;
      for (const promessa of cache.values()) {
        void promessa.then((modelo) => {
          if (modelo) {
            disposeObjeto3D(modelo);
          }
        });
      }
      cache.clear();
    },
  };
}
