import * as THREE from "three";
import type { CenarioFront } from "../../cenario/tipos";
import type { Momento } from "../../dominio/dados";
import type { Visao } from "../../dominio/visao";
import { disposeObjeto3D, type CarregadorModelos } from "../recursos";

export interface Cena3DInterna {
  definirMomento(momento: Momento, imediato: boolean): void;
  atualizarVisao(visao: Visao | null): void;
  atualizarLadoEvento(lado: string | null): void;
  atualizar(tempoSegundos: number, deltaSegundos: number): boolean;
  destruir(): void;
}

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
 * Cena base WebGL2 (walking skeleton) compartilhada na Fase 3: renderiza chão temático, céu em
 * transição crepúsculo→noite, luzes com sombras e instancia props `.glb` reais (ou geometria
 * simples se o download falhar).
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

  const hemisferio = new THREE.HemisphereLight(paleta.luzCeuCrepusculo.clone(), 0x1a1a22, 0.9);
  scene.add(hemisferio);

  const direcional = new THREE.DirectionalLight(paleta.solCrepusculo.clone(), 1.8);
  direcional.position.set(4, 7, 5);
  direcional.castShadow = true;
  direcional.shadow.mapSize.set(1024, 1024);
  direcional.shadow.camera.near = 0.5;
  direcional.shadow.camera.far = 25;
  direcional.shadow.camera.left = -6;
  direcional.shadow.camera.right = 6;
  direcional.shadow.camera.top = 6;
  direcional.shadow.camera.bottom = -6;
  scene.add(direcional);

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

  const grupoProps = new THREE.Group();
  scene.add(grupoProps);

  let misturaAlvo = 0;
  let misturaAtual = 0;
  let destruido = false;
  let geracaoVisao = 0;
  const instancias = new Map<string, THREE.Object3D>();

  function aplicarMistura(t: number): void {
    fundoAtual.copy(paleta.crepusculoFundo).lerp(paleta.noiteFundo, t);
    hemisferio.color.copy(paleta.luzCeuCrepusculo).lerp(paleta.luzCeuNoite, t);
    direcional.color.copy(paleta.solCrepusculo).lerp(paleta.solNoite, t);
    direcional.intensity = 1.8 - t * 0.7;
  }

  function limparProps(): void {
    for (const obj of instancias.values()) {
      grupoProps.remove(obj);
      disposeObjeto3D(obj);
    }
    instancias.clear();
  }

  async function montarProp(
    chave: string,
    modeloNome: string,
    lugarId: string,
    escala: number,
    rotacaoY: number,
    geracao: number,
  ): Promise<void> {
    const lugar = cenario.geometria.lugares[lugarId];
    if (!lugar) {
      return;
    }
    const carregado = await carregador.carregar(cenario.urlModelo(modeloNome));
    if (destruido || geracao !== geracaoVisao) {
      if (carregado) {
        disposeObjeto3D(carregado);
      }
      return;
    }
    const objeto =
      carregado ??
      new THREE.Mesh(
        new THREE.BoxGeometry(0.6, 0.7, 0.6),
        new THREE.MeshStandardMaterial({ color: 0xe6c88a, roughness: 0.6 }),
      );
    objeto.traverse((filho) => {
      if (filho instanceof THREE.Mesh) {
        filho.castShadow = true;
        filho.receiveShadow = true;
      }
    });
    objeto.position.set(lugar.pos[0], lugar.pos[1], lugar.pos[2]);
    objeto.scale.setScalar(escala);
    objeto.rotation.y = rotacaoY;
    instancias.set(chave, objeto);
    grupoProps.add(objeto);
    solicitarRender();
  }

  return {
    definirMomento(momento, imediato) {
      misturaAlvo = momento === "noite" ? 1 : 0;
      if (imediato) {
        misturaAtual = misturaAlvo;
        aplicarMistura(misturaAtual);
      }
    },
    atualizarVisao(visao) {
      geracaoVisao += 1;
      const geracao = geracaoVisao;
      limparProps();
      if (visao === null || visao.fase === "AGUARDANDO_PAR") {
        return;
      }
      const abertura = cenario.abertura();
      const estadoAbertura = visao.abertura;
      if (abertura && estadoAbertura && visao.fase === "MONTANDO" && (estadoAbertura.ativa || estadoAbertura.acesa)) {
        const propAbertura = cenario.geometria.props[abertura.modelo];
        const rot = propAbertura?.rotacaoY ?? 0;
        void montarProp("abertura-A", abertura.modelo, abertura.lugares.A, abertura.escala, rot, geracao);
        void montarProp("abertura-B", abertura.modelo, abertura.lugares.B, abertura.escala, rot, geracao);
      }
      for (const p of visao.pecas) {
        if (p.lugar === null) {
          continue;
        }
        const prop = cenario.geometria.props[p.peca];
        if (!prop) {
          continue;
        }
        const rot = prop.rotacaoPorLugar?.[p.lugar] ?? prop.rotacaoY;
        void montarProp(`peca-${p.peca}`, prop.modelo, p.lugar, prop.escala, rot, geracao);
      }
    },
    atualizarLadoEvento(_lado) {
      // Implementado completamente por terraco.ts / praia.ts na Fase 4.
    },
    atualizar(_tempoSegundos, deltaSegundos) {
      const diff = misturaAlvo - misturaAtual;
      if (Math.abs(diff) > 0.001) {
        const passo = Math.min(1, deltaSegundos * 1.2);
        misturaAtual += diff * passo;
        aplicarMistura(misturaAtual);
        return true;
      }
      if (misturaAtual !== misturaAlvo) {
        misturaAtual = misturaAlvo;
        aplicarMistura(misturaAtual);
      }
      return false;
    },
    destruir() {
      destruido = true;
      limparProps();
      disposeObjeto3D(scene);
    },
  };
}
