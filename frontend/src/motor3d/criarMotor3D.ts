import * as THREE from "three";
import { RoomEnvironment } from "three/addons/environments/RoomEnvironment.js";
import { EffectComposer } from "three/addons/postprocessing/EffectComposer.js";
import { OutputPass } from "three/addons/postprocessing/OutputPass.js";
import { RenderPass } from "three/addons/postprocessing/RenderPass.js";
import { UnrealBloomPass } from "three/addons/postprocessing/UnrealBloomPass.js";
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

const RENDERIZADOR_SOFTWARE = /swiftshader|llvmpipe|softpipe|lavapipe|software|mesa offscreen|subzero/i;

/** Detecta rasterização em software (ex.: SwiftShader em CI headless) para aliviar `tick()` contínuo. */
export function detectarRenderizadorSoftware(gl: WebGL2RenderingContext): boolean {
  try {
    const info = gl.getExtension("WEBGL_debug_renderer_info") as { UNMASKED_RENDERER_WEBGL?: number } | null;
    const unmasked: unknown =
      info?.UNMASKED_RENDERER_WEBGL !== undefined ? gl.getParameter(info.UNMASKED_RENDERER_WEBGL) : null;
    const basico: unknown = gl.getParameter(gl.RENDERER);
    return [unmasked, basico].some((valor) => typeof valor === "string" && RENDERIZADOR_SOFTWARE.test(valor));
  } catch {
    return false;
  }
}

/** Seleciona a fábrica de cena 3D por id do cenário com fallback seguro em greybox. */
export function criarCenaDoCenario(
  scene: THREE.Scene,
  cenario: CenarioFront,
  carregador: CarregadorModelos,
  solicitarRender: () => void,
  aoEventoPeriodico: () => void,
  modoLeve = false,
): Cena3DInterna {
  switch (cenario.id) {
    case "terraco":
      return criarCenaTerraco(scene, cenario, carregador, solicitarRender, aoEventoPeriodico, modoLeve);
    case "praia":
      return criarCenaPraia(scene, cenario, carregador, solicitarRender, aoEventoPeriodico, modoLeve);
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

  const renderizadorSoftware = detectarRenderizadorSoftware(contexto);
  const navegadorAutomatizado = typeof navigator !== "undefined" && navigator.webdriver;
  const qualidadeCompleta =
    typeof document !== "undefined" && document.documentElement.dataset.qualidade3d === "completa";
  const modoLeveSoftware = (renderizadorSoftware || navegadorAutomatizado) && !qualidadeCompleta;
  const renderer = new THREE.WebGLRenderer({
    canvas,
    context: contexto,
    antialias: true,
    powerPreference: "high-performance",
  });
  renderer.setPixelRatio(modoLeveSoftware ? 1 : Math.min(window.devicePixelRatio || 1, 2));
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.06;
  renderer.shadowMap.enabled = !modoLeveSoftware;
  renderer.shadowMap.type = THREE.PCFShadowMap;
  renderer.shadowMap.autoUpdate = false;
  renderer.shadowMap.needsUpdate = renderer.shadowMap.enabled;

  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(40, 16 / 9, 0.1, 140);

  let envRT: THREE.WebGLRenderTarget | null = null;
  if (!modoLeveSoftware) {
    try {
      const pmrem = new THREE.PMREMGenerator(renderer);
      const ambiente = new RoomEnvironment();
      envRT = pmrem.fromScene(ambiente, 0.04);
      ambiente.dispose();
      pmrem.dispose();
      scene.environment = envRT.texture;
      scene.environmentIntensity = 0.55;
    } catch {
      envRT = null;
    }
  }

  let composer: EffectComposer | null = null;
  let composerRT: THREE.WebGLRenderTarget | null = null;
  let bloomPass: UnrealBloomPass | null = null;
  let outputPass: OutputPass | null = null;
  if (!modoLeveSoftware) {
    try {
      const larguraInicial = conteiner.clientWidth || 1280;
      const alturaInicial = conteiner.clientHeight || 720;
      try {
        composerRT = new THREE.WebGLRenderTarget(larguraInicial, alturaInicial, {
          type: THREE.HalfFloatType,
          samples: 4,
        });
      } catch {
        composerRT = new THREE.WebGLRenderTarget(larguraInicial, alturaInicial, {
          type: THREE.HalfFloatType,
        });
      }
      composer = new EffectComposer(renderer, composerRT);
      composer.setPixelRatio(renderer.getPixelRatio());
      composer.addPass(new RenderPass(scene, camera));
      bloomPass = new UnrealBloomPass(new THREE.Vector2(larguraInicial, alturaInicial), 0.28, 0.35, 1.08);
      composer.addPass(bloomPass);
      outputPass = new OutputPass();
      composer.addPass(outputPass);
    } catch {
      composer?.dispose();
      composerRT?.dispose();
      bloomPass?.dispose();
      outputPass?.dispose();
      composer = null;
      composerRT = null;
      bloomPass = null;
      outputPass = null;
    }
  }

  const basePos = new THREE.Vector3();
  const alvoPos = new THREE.Vector3();
  let parallaxX = 0;
  let parallaxY = 0;
  let larguraAtual = 0;
  let alturaAtual = 0;
  let dprAtual = 0;
  let cameraSuja = true;
  let destruido = false;
  let contextoPerdido = false;
  let prontoEmitido = false;
  let rafId = 0;
  let ultimoMs = 0;
  let tempoAcumulado = 0;
  let proximoRenderPermitidoMs = 0;

  function invalidarSombras(): void {
    if (renderer.shadowMap.enabled) {
      renderer.shadowMap.needsUpdate = true;
    }
  }

  const maxAniso = Math.min(8, renderer.capabilities.getMaxAnisotropy());
  canvas.dataset.assetsPendentes = "0";
  const carregador = criarCarregadorModelos(maxAniso, (pendentes) => {
    if (destruido) {
      return;
    }
    if (pendentes === 0) {
      invalidarSombras();
      solicitarRender(true);
    }
    canvas.dataset.assetsPendentes = String(pendentes);
  });

  function redimensionarSeNecessario(): boolean {
    const largura = conteiner.clientWidth || 1280;
    const altura = conteiner.clientHeight || 720;
    const dpr = modoLeveSoftware ? 1 : Math.min(window.devicePixelRatio || 1, 2);
    if (largura === larguraAtual && altura === alturaAtual && dpr === dprAtual) {
      return false;
    }
    larguraAtual = largura;
    alturaAtual = altura;
    dprAtual = dpr;
    const cfg = largura < 640 ? cenario.geometria.camera.mobile : cenario.geometria.camera.desktop;
    camera.fov = cfg.fov;
    camera.aspect = Math.max(0.2, largura / Math.max(1, altura));
    camera.updateProjectionMatrix();
    basePos.set(cfg.pos[0], cfg.pos[1], cfg.pos[2]);
    alvoPos.set(cfg.alvo[0], cfg.alvo[1], cfg.alvo[2]);
    renderer.setPixelRatio(dpr);
    renderer.setSize(largura, altura, false);
    if (composer) {
      composer.setPixelRatio(dpr);
      composer.setSize(largura, altura);
      bloomPass?.resolution.set(largura, altura);
    }
    cameraSuja = true;
    return true;
  }

  function atualizarCamera(): boolean {
    if (!cameraSuja) {
      return false;
    }
    const [maxX, maxY] = cenario.geometria.camera.parallaxMax;
    const fator = movimentoReduzido() ? 0 : 1;
    camera.position.set(basePos.x + parallaxX * maxX * fator, basePos.y + parallaxY * maxY * fator, basePos.z);
    camera.lookAt(alvoPos);
    camera.updateMatrixWorld();
    cameraSuja = false;
    return true;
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
    if (composer) {
      composer.render();
    } else {
      renderer.render(scene, camera);
    }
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

  function solicitarRender(forcarImediato = false): void {
    if (destruido || contextoPerdido) {
      return;
    }
    if (forcarImediato) {
      proximoRenderPermitidoMs = 0;
    }
    if (movimentoReduzido()) {
      redimensionarSeNecessario();
      if (atualizarCamera()) {
        emitirProjecao();
      }
      cena.atualizar(0, 0, true);
      renderizarFrame();
      return;
    }
    agendarTick();
  }

  const carregadorCena: CarregadorModelos = modoLeveSoftware
    ? {
        carregar: (url: string) => carregador.carregar(url),
        destruir: () => {
          carregador.destruir();
        },
      }
    : carregador;

  const cena = criarCenaDoCenario(
    scene,
    cenario,
    carregadorCena,
    () => {
      solicitarRender(false);
    },
    opcoes.aoEventoPeriodico,
    modoLeveSoftware,
  );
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
    if (atualizarCamera()) {
      emitirProjecao();
    }
    const animando = cena.atualizar(tempoAcumulado, delta, false);
    const agoraPerf = performance.now();
    const precisaRenderizar = !prontoEmitido || agoraPerf >= proximoRenderPermitidoMs;
    if (precisaRenderizar) {
      renderizarFrame();
      const fimRender = performance.now();
      const duracaoRenderMs = fimRender - agoraPerf;
      const intervaloMs = modoLeveSoftware
        ? Math.max(500, duracaoRenderMs * 2)
        : duracaoRenderMs > 25
          ? Math.min(2_000, Math.max(120, duracaoRenderMs * 4))
          : 0;
      proximoRenderPermitidoMs = fimRender + intervaloMs;
    }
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
    if (redimensionarSeNecessario()) {
      atualizarCamera();
      emitirProjecao();
      renderizarFrame();
    }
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
    cameraSuja = true;
    solicitarRender(true);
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
    invalidarSombras();
    aoMudarEstadoWebGL?.("pronto");
    solicitarRender(true);
  };

  const aoMudarVisibilidade = () => {
    if (document.visibilityState === "visible") {
      ultimoMs = 0;
      solicitarRender(true);
    }
  };

  conteiner.addEventListener("pointermove", aoMoverPonteiro);
  canvas.addEventListener("webglcontextlost", aoPerderContexto);
  canvas.addEventListener("webglcontextrestored", aoRestaurarContexto);
  document.addEventListener("visibilitychange", aoMudarVisibilidade);

  redimensionarSeNecessario();
  atualizarCamera();
  emitirProjecao();
  cena.atualizar(0, 0, movimentoReduzido());
  if (movimentoReduzido()) {
    renderizarFrame();
  } else {
    agendarTick();
  }

  return {
    atualizarVisao(visao: Visao | null, _marcas) {
      cena.atualizarVisao(visao);
      invalidarSombras();
      solicitarRender(true);
    },
    atualizarMomento(momento: Momento) {
      cena.definirMomento(momento, movimentoReduzido());
      invalidarSombras();
      solicitarRender(true);
    },
    atualizarLadoEvento(lado: string | null) {
      cena.atualizarLadoEvento(lado);
      solicitarRender(true);
    },
    atualizarMovimentoReduzido() {
      if (movimentoReduzido()) {
        parallaxX = 0;
        parallaxY = 0;
        cena.atualizar(0, 0, true);
      }
      cameraSuja = true;
      solicitarRender(true);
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
      delete canvas.dataset.assetsPendentes;
      carregador.destruir();
      cena.destruir();
      composer?.dispose();
      composerRT?.dispose();
      bloomPass?.dispose();
      outputPass?.dispose();
      envRT?.dispose();
      renderer.dispose();
    },
  };
}
