import * as THREE from "three";
import type { Geometria3D, Ponto, Posicao3D } from "../dominio/dados";

const MARGEM_MIN = 0.04;
const MARGEM_MAX = 0.96;

function limitar(valor: number): number {
  return Math.min(MARGEM_MAX, Math.max(MARGEM_MIN, valor));
}

/** Projeta uma posição 3D (com altura de âncora em Y) para coordenadas normalizadas [0..1] do palco. */
export function projetarPonto3D(pos: Posicao3D, alturaAncora: number, camera: THREE.Camera): Ponto {
  const vetor = new THREE.Vector3(pos[0], pos[1] + alturaAncora, pos[2]).project(camera);
  return {
    x: limitar((vetor.x + 1) / 2),
    y: limitar((1 - vetor.y) / 2),
  };
}

/** Mapa de coordenadas normalizadas 2D para modo fallback sem WebGL2. */
export function coordenadasFallback(geometria: Geometria3D): Record<string, Ponto> {
  const mapa: Record<string, Ponto> = {};
  for (const [id, lugar] of Object.entries(geometria.lugares)) {
    mapa[id] = lugar.fallback;
  }
  return mapa;
}
