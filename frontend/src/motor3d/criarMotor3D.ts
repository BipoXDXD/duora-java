import * as THREE from "three";
import type { CenarioFront } from "../cenario/tipos";
import type { Momento, Ponto } from "../dominio/dados";
import type { Visao } from "../dominio/visao";
import type { Cena3DInterna } from "./cenas/base";
import { criarCenaGreybox } from "./cenas/greybox";
import { criarCenaPraia } from "./cenas/praia";
import { criarCenaTerraco } from "./cenas/terraco";
import { registrarMetricaCena } from "./metricasCena";
import { coordenadasFallback, projetarPonto3D } from "./projecao";
import { type CarregadorModelos, criarCarregadorModelos } from "./recursos";
import type { MotorCena3D, OpcoesMotor3D } from "./tipos";

/** Seleciona a fábrica de cena 3D por id do cenário com fallback seguro em greybox. */
export function criarCenaDoCenario(
  scene: THREE.Scene,
  cenario: CenarioFront,
  carregador: CarregadorModelos,
  solicitarRender: () => void,
  aoEventoPeriodico: () => void,
): Cena3DInterna {
  switch (cenario.id) {
    case "terraco":
      return criarCenaTerraco(scene, cenario, carregador, solicitarRender, aoEventoPeriodico);
    case "praia":
      return criarCenaPraia(scene, cenario, carregador, solicitarRender, aoEventoPeriodico);
    default:
      return criarCenaGreybox(scene, cenario, carregador, solicitarRender);
  }
}

function semWebGL(opcoes: OpcoesMotor3D): MotorCena3D {
  registrarMetricaCena({ cenario: opcoes.cenario.id, evento: "fallback" });
  opcoes.aoMudarEstadoWebGL?.("fallback");
  opcoes.aoProjetar(coordenadasFallback(opcoes.cenario.geometria));
  opcoes.aoFicarPronto();
  return {
    atualizarVisao() {},
    atualizarMomento() {},
    atualizarLadoEvento() {},
    atualizarMovimentoReduzido() {},
    destruir() {},
  };
}

/** Instancia o motor WebGL2 em Three.js fora do React, com loop sob demanda e dispose completo. */
export function criarMotor3D(opcoes: OpcoesMotor3D): MotorCena3D {
  const { canvas, conteiner, cenario, movimentoReduzido, aoProjetar, aoFicarPronto, aoMudarEstadoWebGL } = opcoes;
  const contexto = canvas.getContext("webgl2", {
    antialias: true,
    alpha: false,
    powerPreference: "high-performance",
  });
  if (!contexto) {
    return semWebGL(opcoes);
  }

  const renderer = new THREE.WebGLRenderer({
    canvas,
    context: contexto,
    antialias: true,
    powerPreference: "high-performance",
  });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.0;
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFShadowMap;

  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(40, 16 / 9, 0.1, 120);
  const basePos = new THREE.Vector3();
  const alvoPos = new THREE.Vector3();
  let parallaxX = 0;
  let parallaxY = 0;
  let destruido = false;
  let contextoPerdido = false;
  let prontoEmitido = false;
  let rafId = 0;
  let ultimoMs = 0;
  let tempoAcumulado = 0;

  const carregador = criarCarregadorModelos();

  function atualizarCamera(): void {
    const largura = conteiner.clientWidth || 1280;
    const altura = conteiner.clientHeight || 720;
    const cfg = largura < 640 ? cenario.geometria.camera.mobile : cenario.geometria.camera.desktop;
    camera.fov = cfg.fov;
    camera.aspect = Math.max(0.2, largura / Math.max(1, altura));
    camera.updateProjectionMatrix();
    basePos.set(cfg.pos[0], cfg.pos[1], cfg.pos[2]);
    alvoPos.set(cfg.alvo[0], cfg.alvo[1], cfg.alvo[2]);
    const [maxX, maxY] = cenario.geometria.camera.parallaxMax;
    const fator = movimentoReduzido() ? 0 : 1;
    camera.position.set(basePos.x + parallaxX * maxX * fator, basePos.y + parallaxY * maxY * fator, basePos.z);
    camera.lookAt(alvoPos);
    camera.updateMatrixWorld();
    renderer.setSize(largura, altura, false);
  }

  /**
   * As elipses `.lugar` e os botões `.peca` ancoram na base no piso (`y = 0`); `alturaAncora` em
   * `cena3d.json` descreve a altura de referência do prop na documentação do cenário.
   */
  function emitirProjecao(): void {
    const mapa: Record<string, Ponto> = {};
    for (const [id, lugar] of Object.entries(cenario.geometria.lugares)) {
      mapa[id] = projetarPonto3D(lugar.pos, 0, camera);
    }
    aoProjetar(mapa);
  }

  function renderizarFrame(): void {
    if (destruido || contextoPerdido) {
      return;
    }
    renderer.render(scene, camera);
    if (!prontoEmitido) {
      prontoEmitido = true;
      const inicio = opcoes.inicioCargaMs;
      const duracaoMs = inicio !== undefined ? performance.now() - inicio : undefined;
      registrarMetricaCena({ cenario: cenario.id, evento: "carga", duracaoMs });
      aoMudarEstadoWebGL?.("pronto");
      aoFicarPronto();
    }
  }

  function agendarTick(): void {
    if (destruido || contextoPerdido || rafId !== 0) {
      return;
    }
    rafId = requestAnimationFrame(tick);
  }

  function solicitarRender(): void {
    if (destruido || contextoPerdido) {
      return;
    }
    if (movimentoReduzido()) {
      atualizarCamera();
      emitirProjecao();
      cena.atualizar(0, 0, true);
      renderizarFrame();
      return;
    }
    agendarTick();
  }

  const cena = criarCenaDoCenario(scene, cenario, carregador, solicitarRender, opcoes.aoEventoPeriodico);
  cena.definirMomento(opcoes.momentoInicial, true);
  cena.atualizarLadoEvento(opcoes.ladoEventoInicial);

  function tick(agoraMs: number): void {
    rafId = 0;
    if (destruido || contextoPerdido || document.visibilityState === "hidden") {
      return;
    }
    const delta = ultimoMs === 0 ? 0 : Math.min(0.1, (agoraMs - ultimoMs) / 1000);
    ultimoMs = agoraMs;
    tempoAcumulado += delta;
    atualizarCamera();
    emitirProjecao();
    const animando = cena.atualizar(tempoAcumulado, delta, false);
    renderizarFrame();
    if (!movimentoReduzido() && animando) {
      agendarTick();
    } else {
      ultimoMs = 0;
    }
  }

  const observador = new ResizeObserver(() => {
    if (destruido || contextoPerdido) {
      return;
    }
    atualizarCamera();
    emitirProjecao();
    renderizarFrame();
  });
  observador.observe(conteiner);

  const aoMoverPonteiro = (evento: PointerEvent) => {
    if (movimentoReduzido()) {
      return;
    }
    const ret = conteiner.getBoundingClientRect();
    if (ret.width <= 0 || ret.height <= 0) {
      return;
    }
    parallaxX = ((evento.clientX - ret.left) / ret.width - 0.5) * 2;
    parallaxY = -(((evento.clientY - ret.top) / ret.height - 0.5) * 2);
    solicitarRender();
  };

  const aoPerderContexto = (evento: Event) => {
    evento.preventDefault();
    contextoPerdido = true;
    if (rafId !== 0) {
      cancelAnimationFrame(rafId);
      rafId = 0;
    }
    registrarMetricaCena({ cenario: cenario.id, evento: "contexto_perdido" });
    aoMudarEstadoWebGL?.("contexto_perdido");
    aoProjetar(coordenadasFallback(cenario.geometria));
  };

  const aoRestaurarContexto = () => {
    contextoPerdido = false;
    aoMudarEstadoWebGL?.("pronto");
    solicitarRender();
  };

  const aoMudarVisibilidade = () => {
    if (document.visibilityState === "visible") {
      ultimoMs = 0;
      solicitarRender();
    }
  };

  conteiner.addEventListener("pointermove", aoMoverPonteiro);
  canvas.addEventListener("webglcontextlost", aoPerderContexto);
  canvas.addEventListener("webglcontextrestored", aoRestaurarContexto);
  document.addEventListener("visibilitychange", aoMudarVisibilidade);

  atualizarCamera();
  emitirProjecao();
  cena.atualizar(0, 0, movimentoReduzido());
  renderizarFrame();
  if (!movimentoReduzido()) {
    agendarTick();
  }

  return {
    atualizarVisao(visao: Visao | null, _marcas) {
      cena.atualizarVisao(visao);
      solicitarRender();
    },
    atualizarMomento(momento: Momento) {
      cena.definirMomento(momento, movimentoReduzido());
      solicitarRender();
    },
    atualizarLadoEvento(lado: string | null) {
      cena.atualizarLadoEvento(lado);
      solicitarRender();
    },
    atualizarMovimentoReduzido() {
      if (movimentoReduzido()) {
        parallaxX = 0;
        parallaxY = 0;
        cena.atualizar(0, 0, true);
      }
      solicitarRender();
    },
    destruir() {
      destruido = true;
      if (rafId !== 0) {
        cancelAnimationFrame(rafId);
        rafId = 0;
      }
      observador.disconnect();
      conteiner.removeEventListener("pointermove", aoMoverPonteiro);
      canvas.removeEventListener("webglcontextlost", aoPerderContexto);
      canvas.removeEventListener("webglcontextrestored", aoRestaurarContexto);
      document.removeEventListener("visibilitychange", aoMudarVisibilidade);
      carregador.destruir();
      cena.destruir();
      renderer.dispose();
    },
  };
}
