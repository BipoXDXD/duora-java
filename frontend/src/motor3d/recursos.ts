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

export interface OpcoesTextura {
  srgb?: boolean;
  repeat?: readonly [number, number];
  wrap?: boolean;
  anisotropia?: number;
}

export interface CarregadorModelos {
  carregar(url: string): Promise<THREE.Group | null>;
  carregarTextura?(url: string, opcoes?: OpcoesTextura): Promise<THREE.Texture | null>;
  destruir(): void;
}

/** Carrega `.glb` e texturas com cache por URL e descarte automático caso destruído durante o download. */
export function criarCarregadorModelos(
  maxAnisotropia = 4,
  aoMudarPendentes?: (pendentes: number) => void,
): CarregadorModelos {
  const loader = new GLTFLoader();
  const textureLoader = new THREE.TextureLoader();
  const cache = new Map<string, Promise<THREE.Group | null>>();
  const cacheTexturas = new Map<string, Promise<THREE.Texture | null>>();
  let destruido = false;
  let pendentes = 0;
  const estaDestruido = () => destruido;

  const iniciarPendencia = (): boolean => {
    if (estaDestruido()) {
      return false;
    }
    pendentes += 1;
    aoMudarPendentes?.(pendentes);
    return true;
  };

  const concluirPendencia = (): void => {
    void Promise.resolve()
      .then(() => Promise.resolve())
      .then(() => {
        if (estaDestruido()) {
          return;
        }
        pendentes = Math.max(0, pendentes - 1);
        aoMudarPendentes?.(pendentes);
      });
  };

  return {
    async carregar(url) {
      if (!iniciarPendencia()) {
        return null;
      }
      try {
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
      } finally {
        concluirPendencia();
      }
    },
    async carregarTextura(url, opcoes) {
      if (!iniciarPendencia()) {
        return null;
      }
      try {
        const chave = `${url}|${opcoes?.srgb === false ? "linear" : "srgb"}|${opcoes?.wrap ? "wrap" : "clamp"}|${opcoes?.repeat ? opcoes.repeat.join(",") : "1,1"}`;
        let promessa = cacheTexturas.get(chave);
        if (!promessa) {
          promessa = textureLoader
            .loadAsync(url)
            .then((tex) => {
              if (estaDestruido()) {
                tex.dispose();
                return null;
              }
              tex.colorSpace = opcoes?.srgb === false ? THREE.NoColorSpace : THREE.SRGBColorSpace;
              const modoWrap = opcoes?.wrap ? THREE.RepeatWrapping : THREE.ClampToEdgeWrapping;
              tex.wrapS = modoWrap;
              tex.wrapT = modoWrap;
              if (opcoes?.repeat) {
                tex.repeat.set(opcoes.repeat[0], opcoes.repeat[1]);
              }
              tex.anisotropy = Math.min(maxAnisotropia, opcoes?.anisotropia ?? maxAnisotropia);
              tex.needsUpdate = true;
              return tex;
            })
            .catch(() => null);
          cacheTexturas.set(chave, promessa);
        }
        const textura = await promessa;
        if (estaDestruido() || textura === null) {
          return null;
        }
        return textura;
      } finally {
        concluirPendencia();
      }
    },
    destruir() {
      destruido = true;
      pendentes = 0;
      aoMudarPendentes?.(0);
      for (const promessa of cache.values()) {
        void promessa.then((modelo) => {
          if (modelo) {
            disposeObjeto3D(modelo);
          }
        });
      }
      cache.clear();
      for (const promessa of cacheTexturas.values()) {
        void promessa.then((tex) => {
          tex?.dispose();
        });
      }
      cacheTexturas.clear();
    },
  };
}
