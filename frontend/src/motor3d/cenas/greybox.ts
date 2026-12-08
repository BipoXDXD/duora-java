import * as THREE from "three";
import type { CenarioFront } from "../../cenario/tipos";
import type { Momento } from "../../dominio/dados";
import type { Visao } from "../../dominio/visao";
import { disposeObjeto3D, type CarregadorModelos } from "../recursos";
import { type Cena3DInterna, criarGerenciadorProps, criarLuzesBase, criarTransicaoMomento } from "./base";

const CORES_TERRACO = {
  crepusculoFundo: new THREE.Color(0x132b45),
  noiteFundo: new THREE.Color(0x06101c),
  piso: 0x35495e,
  luzCeuCrepusculo: new THREE.Color(0x7aa0c4),
  luzCeuNoite: new THREE.Color(0x1f3652),
  solCrepusculo: new THREE.Color(0xf2bd70),
  solNoite: new THREE.Color(0x7aa2d4),
} as const;

const CORES_PRAIA = {
  crepusculoFundo: new THREE.Color(0x3a2e4d),
  noiteFundo: new THREE.Color(0x121024),
  piso: 0xc29b6b,
  luzCeuCrepusculo: new THREE.Color(0xffb478),
  luzCeuNoite: new THREE.Color(0x3e3564),
  solCrepusculo: new THREE.Color(0xff9e5e),
  solNoite: new THREE.Color(0xffb878),
} as const;

/**
 * Cena base WebGL2 (walking skeleton / fallback para tema genérico): reutiliza luzes,
 * gerenciador de props e transição de momento de `./base`.
 */
export function criarCenaGreybox(
  scene: THREE.Scene,
  cenario: CenarioFront,
  carregador: CarregadorModelos,
  solicitarRender: () => void,
): Cena3DInterna {
  const temaPraia = cenario.geometria.tema === "praia";
  const paleta = temaPraia ? CORES_PRAIA : CORES_TERRACO;

  const fundoAtual = paleta.crepusculoFundo.clone();
  scene.background = fundoAtual;

  const luzes = criarLuzesBase(scene, {
    luzCeuCrepusculo: paleta.luzCeuCrepusculo,
    luzCeuNoite: paleta.luzCeuNoite,
    chaoLuz: 0x1a1a22,
    solCrepusculo: paleta.solCrepusculo,
    solNoite: paleta.solNoite,
    intensidadeCeuCrepusculo: 0.9,
    intensidadeCeuNoite: 0.9,
    intensidadeSolCrepusculo: 1.8,
    intensidadeSolNoite: 1.1,
    posicaoSol: [4, 7, 5],
  });

  const piso = new THREE.Mesh(
    new THREE.PlaneGeometry(14, 10),
    new THREE.MeshStandardMaterial({ color: paleta.piso, roughness: 0.88, metalness: 0.05 }),
  );
  piso.rotation.x = -Math.PI / 2;
  piso.receiveShadow = true;
  scene.add(piso);

  if (temaPraia) {
    const mar = new THREE.Mesh(
      new THREE.PlaneGeometry(30, 14),
      new THREE.MeshStandardMaterial({ color: 0x1d5073, roughness: 0.3, metalness: 0.2 }),
    );
    mar.rotation.x = -Math.PI / 2;
    mar.position.set(0, -0.05, -10);
    scene.add(mar);
  }

  const gerenciadorProps = criarGerenciadorProps(scene, cenario, carregador, solicitarRender);

  const transicao = criarTransicaoMomento((t) => {
    fundoAtual.copy(paleta.crepusculoFundo).lerp(paleta.noiteFundo, t);
    luzes.aplicarMistura(t);
  });

  return {
    definirMomento(momento: Momento, imediato: boolean) {
      transicao.definir(momento, imediato);
    },
    atualizarVisao(visao: Visao | null) {
      gerenciadorProps.atualizarVisao(visao);
    },
    atualizarLadoEvento(_lado: string | null) {
      // Implementado completamente por terraco.ts / praia.ts.
    },
    atualizar(_tempoSegundos: number, deltaSegundos: number): boolean {
      return transicao.atualizar(deltaSegundos);
    },
    destruir() {
      gerenciadorProps.destruir();
      disposeObjeto3D(scene);
    },
  };
}
