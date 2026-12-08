import * as THREE from "three";
import { describe, expect, it, vi } from "vitest";
import { cenarioDaPraia } from "../teste/cenarioDaPraia";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { CENARIO_MINIMO } from "../teste/cenarioMinimo";
import { criarCenaDoCenario, criarMotor3D, detectarRenderizadorSoftware } from "./criarMotor3D";
import type { CarregadorModelos } from "./recursos";

function carregadorFalso(): CarregadorModelos {
  return {
    carregar: () => Promise.resolve(null),
    destruir: () => {},
  };
}

describe("criarCenaDoCenario", () => {
  it("despacha terraco, praia e fallback greybox por cenario.id", () => {
    const sTerraco = new THREE.Scene();
    const cTerraco = criarCenaDoCenario(sTerraco, cenarioDoTerraco(), carregadorFalso(), vi.fn(), vi.fn());
    expect(sTerraco.getObjectByName("terraco-piso")).toBeDefined();
    cTerraco.destruir();

    const sPraia = new THREE.Scene();
    const cPraia = criarCenaDoCenario(sPraia, cenarioDaPraia(), carregadorFalso(), vi.fn(), vi.fn());
    expect(sPraia.getObjectByName("praia-mar")).toBeDefined();
    cPraia.destruir();

    const sMinimo = new THREE.Scene();
    const cMinimo = criarCenaDoCenario(sMinimo, CENARIO_MINIMO, carregadorFalso(), vi.fn(), vi.fn());
    expect(sMinimo.getObjectByName("terraco-piso")).toBeUndefined();
    expect(sMinimo.getObjectByName("praia-mar")).toBeUndefined();
    cMinimo.destruir();
  });
});

describe("criarMotor3D", () => {
  it("entra em fallback quando WebGL2 nao esta disponivel e registra telemetria", () => {
    const fetchFalso = vi.fn<typeof fetch>().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchFalso);
    try {
      const canvas = document.createElement("canvas");
      vi.spyOn(canvas, "getContext").mockReturnValue(null);
      const conteiner = document.createElement("div");
      const cenario = cenarioDaPraia();
      const aoProjetar = vi.fn();
      const aoFicarPronto = vi.fn();
      const aoMudarEstadoWebGL = vi.fn();

      const motor = criarMotor3D({
        canvas,
        conteiner,
        cenario,
        momentoInicial: "crepusculo",
        ladoEventoInicial: null,
        movimentoReduzido: () => true,
        aoProjetar,
        aoEventoPeriodico: vi.fn(),
        aoFicarPronto,
        aoMudarEstadoWebGL,
      });

      expect(aoMudarEstadoWebGL).toHaveBeenCalledWith("fallback");
      expect(aoProjetar).toHaveBeenCalledWith(expect.objectContaining({ C1: cenario.geometria.lugares.C1?.fallback }));
      expect(aoFicarPronto).toHaveBeenCalledOnce();
      expect(fetchFalso).toHaveBeenCalledWith(
        "/api/metricas/cena",
        expect.objectContaining({
          method: "POST",
          body: JSON.stringify({ cenario: "praia", evento: "fallback" }),
        }),
      );
      motor.destruir();
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it("nao chama setSize durante ticks continuos quando as dimensoes nao mudam", async () => {
    const setSizeSpy = vi.fn();
    const setPixelRatioSpy = vi.fn();
    const renderSpy = vi.fn();
    const callbacksRaf: FrameRequestCallback[] = [];

    vi.resetModules();
    vi.doMock("three", async () => {
      const real = await vi.importActual<typeof import("three")>("three");
      class WebGLRendererFake {
        capabilities = { getMaxAnisotropy: () => 4 };
        shadowMap = { enabled: false, type: real.PCFShadowMap, autoUpdate: true, needsUpdate: false };
        toneMapping = real.NoToneMapping;
        toneMappingExposure = 1;
        setPixelRatio = setPixelRatioSpy;
        setSize = setSizeSpy;
        getPixelRatio = () => 1;
        render = renderSpy;
        dispose = vi.fn();
      }
      class PMREMGeneratorFake {
        fromScene = () => ({ texture: new real.Texture(), dispose: vi.fn() });
        dispose = vi.fn();
      }
      return {
        ...real,
        WebGLRenderer: WebGLRendererFake,
        PMREMGenerator: PMREMGeneratorFake,
      };
    });
    vi.doMock("three/addons/postprocessing/EffectComposer.js", () => ({
      EffectComposer: class {
        setPixelRatio = vi.fn();
        setSize = vi.fn();
        addPass = vi.fn();
        render = renderSpy;
        dispose = vi.fn();
      },
    }));
    vi.doMock("three/addons/postprocessing/RenderPass.js", () => ({
      RenderPass: class {
        enabled = true;
      },
    }));
    vi.doMock("three/addons/postprocessing/UnrealBloomPass.js", () => ({
      UnrealBloomPass: class {
        resolution = new THREE.Vector2();
        dispose = vi.fn();
      },
    }));
    vi.doMock("three/addons/postprocessing/OutputPass.js", () => ({
      OutputPass: class {
        dispose = vi.fn();
      },
    }));

    vi.stubGlobal(
      "ResizeObserver",
      class {
        observe = vi.fn();
        disconnect = vi.fn();
      },
    );
    vi.stubGlobal("requestAnimationFrame", (cb: FrameRequestCallback) => {
      callbacksRaf.push(cb);
      return callbacksRaf.length;
    });
    vi.stubGlobal("cancelAnimationFrame", vi.fn());
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(null, { status: 204 })));

    try {
      const { criarMotor3D: criarMotorMockado } = await import("./criarMotor3D");
      const canvas = document.createElement("canvas");
      const glFake = {
        RENDERER: 0x1f01,
        getExtension: () => null,
        getParameter: () => "Apple GPU",
      } as unknown as WebGL2RenderingContext;
      const getContextFalso = ((id: string) => (id === "webgl2" ? glFake : null)) as HTMLCanvasElement["getContext"];
      vi.spyOn(canvas, "getContext").mockImplementation(getContextFalso);

      const conteiner = document.createElement("div");
      Object.defineProperty(conteiner, "clientWidth", { value: 1280, configurable: true });
      Object.defineProperty(conteiner, "clientHeight", { value: 720, configurable: true });

      const motor = criarMotorMockado({
        canvas,
        conteiner,
        cenario: cenarioDaPraia(),
        momentoInicial: "crepusculo",
        ladoEventoInicial: null,
        movimentoReduzido: () => false,
        aoProjetar: vi.fn(),
        aoEventoPeriodico: vi.fn(),
        aoFicarPronto: vi.fn(),
      });

      expect(setSizeSpy).toHaveBeenCalledTimes(1);
      setSizeSpy.mockClear();
      setPixelRatioSpy.mockClear();

      for (let i = 0; i < 5; i++) {
        const proximo = callbacksRaf.shift();
        proximo?.(16 * (i + 1));
      }

      expect(setSizeSpy).not.toHaveBeenCalled();
      expect(setPixelRatioSpy).not.toHaveBeenCalled();
      expect(renderSpy.mock.calls.length).toBeGreaterThanOrEqual(5);
      motor.destruir();
    } finally {
      vi.doUnmock("three");
      vi.doUnmock("three/addons/postprocessing/EffectComposer.js");
      vi.doUnmock("three/addons/postprocessing/RenderPass.js");
      vi.doUnmock("three/addons/postprocessing/UnrealBloomPass.js");
      vi.doUnmock("three/addons/postprocessing/OutputPass.js");
      vi.resetModules();
      vi.unstubAllGlobals();
    }
  });

  it("aplica pacing adaptativo quando o render ultrapassa 25 ms e reseta ao atualizar visao", async () => {
    let agoraPerf = 1_000;
    const renderSpy = vi.fn(() => {
      agoraPerf += 40;
    });
    const callbacksRaf: FrameRequestCallback[] = [];

    vi.resetModules();
    vi.doMock("three", async () => {
      const real = await vi.importActual<typeof import("three")>("three");
      class WebGLRendererFake {
        capabilities = { getMaxAnisotropy: () => 4 };
        shadowMap = { enabled: false, type: real.PCFShadowMap, autoUpdate: true, needsUpdate: false };
        toneMapping = real.NoToneMapping;
        toneMappingExposure = 1;
        setPixelRatio = vi.fn();
        setSize = vi.fn();
        getPixelRatio = () => 1;
        render = renderSpy;
        dispose = vi.fn();
      }
      class PMREMGeneratorFake {
        fromScene = () => ({ texture: new real.Texture(), dispose: vi.fn() });
        dispose = vi.fn();
      }
      return {
        ...real,
        WebGLRenderer: WebGLRendererFake,
        PMREMGenerator: PMREMGeneratorFake,
      };
    });
    vi.doMock("three/addons/postprocessing/EffectComposer.js", () => ({
      EffectComposer: class {
        setPixelRatio = vi.fn();
        setSize = vi.fn();
        addPass = vi.fn();
        render = renderSpy;
        dispose = vi.fn();
      },
    }));
    vi.doMock("three/addons/postprocessing/RenderPass.js", () => ({
      RenderPass: class {
        enabled = true;
      },
    }));
    vi.doMock("three/addons/postprocessing/UnrealBloomPass.js", () => ({
      UnrealBloomPass: class {
        resolution = new THREE.Vector2();
        dispose = vi.fn();
      },
    }));
    vi.doMock("three/addons/postprocessing/OutputPass.js", () => ({
      OutputPass: class {
        dispose = vi.fn();
      },
    }));

    vi.stubGlobal(
      "ResizeObserver",
      class {
        observe = vi.fn();
        disconnect = vi.fn();
      },
    );
    vi.stubGlobal("requestAnimationFrame", (cb: FrameRequestCallback) => {
      callbacksRaf.push(cb);
      return callbacksRaf.length;
    });
    vi.stubGlobal("cancelAnimationFrame", vi.fn());
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(null, { status: 204 })));
    const perfSpy = vi.spyOn(performance, "now").mockImplementation(() => agoraPerf);

    try {
      const { criarMotor3D: criarMotorMockado } = await import("./criarMotor3D");
      const canvas = document.createElement("canvas");
      const glFake = {
        RENDERER: 0x1f01,
        getExtension: () => null,
        getParameter: () => "Apple GPU",
      } as unknown as WebGL2RenderingContext;
      const getContextFalso = ((id: string) => (id === "webgl2" ? glFake : null)) as HTMLCanvasElement["getContext"];
      vi.spyOn(canvas, "getContext").mockImplementation(getContextFalso);

      const conteiner = document.createElement("div");
      Object.defineProperty(conteiner, "clientWidth", { value: 1280, configurable: true });
      Object.defineProperty(conteiner, "clientHeight", { value: 720, configurable: true });

      const motor = criarMotorMockado({
        canvas,
        conteiner,
        cenario: cenarioDaPraia(),
        momentoInicial: "crepusculo",
        ladoEventoInicial: null,
        movimentoReduzido: () => false,
        aoProjetar: vi.fn(),
        aoEventoPeriodico: vi.fn(),
        aoFicarPronto: vi.fn(),
      });

      expect(renderSpy).not.toHaveBeenCalled();

      callbacksRaf.shift()?.(100);
      expect(renderSpy).toHaveBeenCalledTimes(1);

      agoraPerf += 16;
      callbacksRaf.shift()?.(116);
      expect(renderSpy).toHaveBeenCalledTimes(1);

      agoraPerf += 200;
      callbacksRaf.shift()?.(270);
      expect(renderSpy).toHaveBeenCalledTimes(2);

      motor.atualizarVisao(null, { selecionada: null, sugerindo: null, destaques: [] });
      agoraPerf += 16;
      callbacksRaf.shift()?.(286);
      expect(renderSpy).toHaveBeenCalledTimes(3);

      motor.destruir();
    } finally {
      perfSpy.mockRestore();
      vi.doUnmock("three");
      vi.doUnmock("three/addons/postprocessing/EffectComposer.js");
      vi.doUnmock("three/addons/postprocessing/RenderPass.js");
      vi.doUnmock("three/addons/postprocessing/UnrealBloomPass.js");
      vi.doUnmock("three/addons/postprocessing/OutputPass.js");
      vi.resetModules();
      vi.unstubAllGlobals();
    }
  });

  it("desativa pos-processamento, texturas PBR e props ambiente em E2E/software sem opt-in visual, preservando em opt-in e GPU real", async () => {
    const casos = [
      { renderer: "Google SwiftShader", webdriver: false, qualidadeVisual: false, reduzido: false, esperaLeve: true },
      { renderer: "Apple M3 Pro", webdriver: true, qualidadeVisual: false, reduzido: true, esperaLeve: true },
      { renderer: "Google SwiftShader", webdriver: true, qualidadeVisual: true, reduzido: true, esperaLeve: false },
      { renderer: "Apple M3 Pro", webdriver: false, qualidadeVisual: false, reduzido: false, esperaLeve: false },
    ];
    for (const caso of casos) {
      const renderSpy = vi.fn();
      const setPixelRatioSpy = vi.fn();
      const composerCtorSpy = vi.fn();
      const composerRenderSpy = vi.fn();
      const urlsCarregadas: string[] = [];
      const shadowEnabledObservado: boolean[] = [];
      const callbacksRaf: FrameRequestCallback[] = [];
      const webdriverOriginal = Object.getOwnPropertyDescriptor(Navigator.prototype, "webdriver");
      Object.defineProperty(navigator, "webdriver", { value: caso.webdriver, configurable: true });
      if (caso.qualidadeVisual) {
        document.documentElement.dataset.qualidade3d = "completa";
      } else {
        delete document.documentElement.dataset.qualidade3d;
      }

      vi.resetModules();
      vi.doMock("./recursos", () => ({
        criarCarregadorModelos: () => ({
          carregar: vi.fn((url: string) => {
            urlsCarregadas.push(url);
            return Promise.resolve(new THREE.Group());
          }),
          carregarTextura: vi.fn((url: string) => {
            urlsCarregadas.push(url);
            return Promise.resolve(new THREE.Texture());
          }),
          destruir: vi.fn(),
        }),
        disposeObjeto3D: vi.fn(),
      }));
      vi.doMock("three", async () => {
        const real = await vi.importActual<typeof import("three")>("three");
        class WebGLRendererFake {
          capabilities = { getMaxAnisotropy: () => 4 };
          shadowMap = { enabled: false, type: real.PCFShadowMap, autoUpdate: true, needsUpdate: false };
          toneMapping = real.NoToneMapping;
          toneMappingExposure = 1;
          setPixelRatio = setPixelRatioSpy;
          setSize = vi.fn();
          getPixelRatio = () => 1;
          render = renderSpy;
          dispose = vi.fn();
          constructor() {
            queueMicrotask(() => {
              shadowEnabledObservado.push(this.shadowMap.enabled);
            });
          }
        }
        class PMREMGeneratorFake {
          fromScene = () => ({ texture: new real.Texture(), dispose: vi.fn() });
          dispose = vi.fn();
        }
        return {
          ...real,
          WebGLRenderer: WebGLRendererFake,
          PMREMGenerator: PMREMGeneratorFake,
        };
      });
      vi.doMock("three/addons/postprocessing/EffectComposer.js", () => ({
        EffectComposer: class {
          setPixelRatio = vi.fn();
          setSize = vi.fn();
          addPass = vi.fn();
          render = composerRenderSpy;
          dispose = vi.fn();
          constructor() {
            composerCtorSpy();
          }
        },
      }));
      vi.doMock("three/addons/postprocessing/RenderPass.js", () => ({
        RenderPass: class {
          enabled = true;
        },
      }));
      vi.doMock("three/addons/postprocessing/UnrealBloomPass.js", () => ({
        UnrealBloomPass: class {
          resolution = new THREE.Vector2();
          dispose = vi.fn();
        },
      }));
      vi.doMock("three/addons/postprocessing/OutputPass.js", () => ({
        OutputPass: class {
          dispose = vi.fn();
        },
      }));

      vi.stubGlobal(
        "ResizeObserver",
        class {
          observe = vi.fn();
          disconnect = vi.fn();
        },
      );
      vi.stubGlobal("requestAnimationFrame", (cb: FrameRequestCallback) => {
        callbacksRaf.push(cb);
        return callbacksRaf.length;
      });
      vi.stubGlobal("cancelAnimationFrame", vi.fn());
      vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(null, { status: 204 })));

      try {
        const { criarMotor3D: criarMotorMockado } = await import("./criarMotor3D");
        const canvas = document.createElement("canvas");
        const glFake = {
          RENDERER: 0x1f01,
          getExtension: () => null,
          getParameter: () => caso.renderer,
        } as unknown as WebGL2RenderingContext;
        const getContextFalso = ((id: string) => (id === "webgl2" ? glFake : null)) as HTMLCanvasElement["getContext"];
        vi.spyOn(canvas, "getContext").mockImplementation(getContextFalso);

        const conteiner = document.createElement("div");
        Object.defineProperty(conteiner, "clientWidth", { value: 1280, configurable: true });
        Object.defineProperty(conteiner, "clientHeight", { value: 720, configurable: true });

        const motor = criarMotorMockado({
          canvas,
          conteiner,
          cenario: cenarioDaPraia(),
          momentoInicial: "crepusculo",
          ladoEventoInicial: null,
          movimentoReduzido: () => caso.reduzido,
          aoProjetar: vi.fn(),
          aoEventoPeriodico: vi.fn(),
          aoFicarPronto: vi.fn(),
        });

        await Promise.resolve();
        callbacksRaf.shift()?.(16);

        if (caso.esperaLeve) {
          expect(setPixelRatioSpy).toHaveBeenCalledWith(1);
          expect(composerCtorSpy).not.toHaveBeenCalled();
          expect(composerRenderSpy).not.toHaveBeenCalled();
          expect(renderSpy).toHaveBeenCalled();
          expect(shadowEnabledObservado).toEqual([false]);
          expect(urlsCarregadas.some((u) => u.includes("/texturas/"))).toBe(false);
          expect(urlsCarregadas.some((u) => u.includes("palmeira.glb"))).toBe(false);

          motor.atualizarVisao(
            {
              fase: "MONTANDO",
              versao: 1,
              voce: { assento: "A", nome: "Ana" },
              parceiro: { assento: "B", nome: "Bruno", conectado: true },
              convite: null,
              pecas: [{ peca: "cadeira", assento: "A", lugar: "C1" }],
              prontos: { voce: false, parceiro: false },
              confirmacao: { podeConfirmar: false, faltam: 3 },
              sinal: null,
              resultado: null,
              ajuste: null,
              abertura: null,
              conviteDaSala: "abc",
            },
            { selecionada: null, sugerindo: null, destaques: [] },
          );
          await Promise.resolve();
          expect(urlsCarregadas.some((u) => u.endsWith("/cadeira.glb"))).toBe(true);
        } else {
          expect(composerCtorSpy).toHaveBeenCalledTimes(1);
          expect(composerRenderSpy).toHaveBeenCalled();
          expect(shadowEnabledObservado).toEqual([true]);
          expect(urlsCarregadas.some((u) => u.includes("/texturas/"))).toBe(true);
          expect(urlsCarregadas.some((u) => u.includes("palmeira.glb"))).toBe(true);
        }

        motor.destruir();
      } finally {
        delete document.documentElement.dataset.qualidade3d;
        if (webdriverOriginal) {
          Object.defineProperty(navigator, "webdriver", webdriverOriginal);
        } else {
          Reflect.deleteProperty(navigator, "webdriver");
        }
        vi.doUnmock("./recursos");
        vi.doUnmock("three");
        vi.doUnmock("three/addons/postprocessing/EffectComposer.js");
        vi.doUnmock("three/addons/postprocessing/RenderPass.js");
        vi.doUnmock("three/addons/postprocessing/UnrealBloomPass.js");
        vi.doUnmock("three/addons/postprocessing/OutputPass.js");
        vi.resetModules();
        vi.unstubAllGlobals();
      }
    }
  });
});

describe("detectarRenderizadorSoftware", () => {
  function glComRenderer(renderer: string, unmasked?: string): WebGL2RenderingContext {
    return {
      RENDERER: 0x1f01,
      getExtension: (nome: string) =>
        nome === "WEBGL_debug_renderer_info" && unmasked !== undefined ? { UNMASKED_RENDERER_WEBGL: 0x9246 } : null,
      getParameter: (param: number) => (param === 0x9246 ? unmasked : renderer),
    } as unknown as WebGL2RenderingContext;
  }

  it("identifica SwiftShader e llvmpipe via RENDERER ou WEBGL_debug_renderer_info", () => {
    expect(detectarRenderizadorSoftware(glComRenderer("Google SwiftShader"))).toBe(true);
    expect(detectarRenderizadorSoftware(glComRenderer("WebKit WebGL", "ANGLE (llvmpipe)"))).toBe(true);
    expect(detectarRenderizadorSoftware(glComRenderer("softpipe"))).toBe(true);
    expect(detectarRenderizadorSoftware(glComRenderer("Apple M3 Pro", "Apple M3 Pro"))).toBe(false);
  });
});
