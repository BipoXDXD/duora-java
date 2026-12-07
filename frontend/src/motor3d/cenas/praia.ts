import * as THREE from "three";
import type { CenarioFront } from "../../cenario/tipos";
import type { Momento } from "../../dominio/dados";
import type { Visao } from "../../dominio/visao";
import { disposeObjeto3D, type CarregadorModelos } from "../recursos";
import {
  type Cena3DInterna,
  criarCampoEstrelas,
  criarGerenciadorProps,
  criarLuzesBase,
  criarParticulasSubindo,
  criarPontoDeChama,
  criarTexturaHalo,
  criarTransicaoMomento,
  definirUniform,
} from "./base";

const LADOS_EVENTO = new Set(["esquerdo", "direito"]);
const PRIMEIRA_ONDA_S = 3.0;
const INTERVALO_ONDA_S = 5.4;
const DURACAO_ONDA_S = 2.6;
const MAX_ONDAS_SEQUENCIA = 8;

function criarAreiaModelada(): THREE.Mesh {
  const geometria = new THREE.PlaneGeometry(36, 18, 48, 28);
  geometria.rotateX(-Math.PI / 2);

  const pos = geometria.getAttribute("position") as THREE.BufferAttribute;
  const cores = new Float32Array(pos.count * 3);
  const corSeca = new THREE.Color(0xd7b07e);
  const corDuna = new THREE.Color(0xe5c393);
  const corMolhada = new THREE.Color(0x8a6d50);
  const corTmp = new THREE.Color();

  for (let i = 0; i < pos.count; i++) {
    const x = pos.getX(i);
    const z = pos.getZ(i);
    // Perfil suave: dunas baixas atrás/frente e declive suave em direção ao mar (z <= -3.4)
    const decliveMar = z < -2.6 ? -Math.min(0.45, ((-2.6 - z) / 5.5) * 0.45) : 0;
    const ondulacao = Math.sin(x * 0.35 + 0.4) * Math.cos(z * 0.45) * 0.045 + Math.sin(x * 0.9 - z * 0.7) * 0.018;
    // Mantém os lugares de jogo (|x| <= 3.5, -1.6 <= z <= 1.6) próximos de y = 0 para props assentarem limpos
    const pesoPlanalto = Math.exp(-((x * x) / 20 + (z * z) / 7.5));
    const altura = decliveMar + ondulacao * (1 - pesoPlanalto * 0.85);
    pos.setY(i, altura);

    const fatorMolhado = THREE.MathUtils.clamp((-2.2 - z) / 3.2, 0, 1);
    const fatorDuna = THREE.MathUtils.clamp(ondulacao * 8 + 0.5, 0, 1);
    corTmp
      .copy(corSeca)
      .lerp(corDuna, fatorDuna * 0.45)
      .lerp(corMolhada, fatorMolhado);
    cores[i * 3] = corTmp.r;
    cores[i * 3 + 1] = corTmp.g;
    cores[i * 3 + 2] = corTmp.b;
  }

  geometria.setAttribute("color", new THREE.BufferAttribute(cores, 3));
  geometria.computeVertexNormals();

  const material = new THREE.MeshStandardMaterial({
    vertexColors: true,
    roughness: 0.92,
    metalness: 0.02,
  });
  const areia = new THREE.Mesh(geometria, material);
  areia.name = "praia-areia";
  areia.position.set(0, 0, 1.8);
  areia.receiveShadow = true;
  return areia;
}

function criarOceanoShader(): { mesh: THREE.Mesh; material: THREE.ShaderMaterial } {
  const geometria = new THREE.PlaneGeometry(66, 36, 64, 32);
  geometria.rotateX(-Math.PI / 2);

  const material = new THREE.ShaderMaterial({
    uniforms: {
      uTempo: { value: 0 },
      uMistura: { value: 0 },
      uOndaProgresso: { value: 0 },
      uLadoOnda: { value: 0 },
    },
    vertexShader: /* glsl */ `
      uniform float uTempo;
      uniform float uOndaProgresso;
      uniform float uLadoOnda;
      varying vec2 vUv;
      varying vec3 vMundo;

      void main() {
        vUv = uv;
        float fatorBeira = 1.0 - uv.y;
        vec3 p = position;
        float onda1 = sin(p.x * 0.42 + uTempo * 1.15) * cos(p.z * 0.55 + uTempo * 0.85) * 0.06;
        float onda2 = sin(p.x * 1.1 - uTempo * 0.9 + p.z * 0.7) * 0.025;
        float ladoMatch = smoothstep(-0.2, 0.8, p.x * uLadoOnda * 0.14);
        float crista = sin(clamp(uOndaProgresso, 0.0, 1.0) * 3.14159265) * ladoMatch * exp(-abs(fatorBeira - 0.86) * 18.0) * 0.12;
        p.y += onda1 + onda2 + crista;
        vec4 mundo = modelMatrix * vec4(p, 1.0);
        vMundo = mundo.xyz;
        gl_Position = projectionMatrix * viewMatrix * mundo;
      }
    `,
    fragmentShader: /* glsl */ `
      uniform float uTempo;
      uniform float uMistura;
      uniform float uOndaProgresso;
      uniform float uLadoOnda;
      varying vec2 vUv;
      varying vec3 vMundo;

      void main() {
        vec3 fundoCrep = vec3(0.065, 0.245, 0.365);
        vec3 rasoCrep = vec3(0.145, 0.405, 0.475);
        vec3 fundoNoite = vec3(0.032, 0.088, 0.195);
        vec3 rasoNoite = vec3(0.075, 0.175, 0.305);

        float fatorBeira = 1.0 - vUv.y;
        float pertoDaBeira = smoothstep(0.15, 0.96, fatorBeira);
        vec3 corCrep = mix(fundoCrep, rasoCrep, pertoDaBeira);
        vec3 corNoite = mix(fundoNoite, rasoNoite, pertoDaBeira);
        vec3 base = mix(corCrep, corNoite, uMistura);

        // Reflexo dourado orgânico multi-frequência no centro-horizonte
        float trilhaSol = exp(-abs(vMundo.x) * 0.24) * (1.0 - pertoDaBeira * 0.62);
        float w1 = sin(vMundo.x * 0.85 + vMundo.z * 1.45 + uTempo * 0.9);
        float w2 = sin(vMundo.x * -1.35 + vMundo.z * 2.15 - uTempo * 0.7);
        float w3 = cos(vMundo.x * 2.1 + vMundo.z * 3.6 + uTempo * 1.2);
        float marola = (w1 * 0.45 + w2 * 0.35 + w3 * 0.20) * 0.5 + 0.5;
        float cintilar = 0.55 + 0.45 * marola;
        vec3 brilhoSol = mix(vec3(1.0, 0.68, 0.36), vec3(0.58, 0.46, 0.78), uMistura);
        base += brilhoSol * trilhaSol * cintilar * mix(0.45, 0.18, uMistura);

        // Espuma suave na linha da maré (+Z)
        float linhaEspuma = sin(vMundo.x * 0.7 + uTempo * 1.1) * 0.015;
        float espuma = smoothstep(0.91 + linhaEspuma, 0.985 + linhaEspuma, fatorBeira);
        vec3 corEspuma = mix(vec3(0.96, 0.89, 0.79), vec3(0.68, 0.78, 0.92), uMistura);
        base = mix(base, corEspuma, espuma * 0.65);

        // Onda luminosa periódica no lado da cadeira (revelação)
        if (abs(uLadoOnda) > 0.5 && uOndaProgresso > 0.001) {
          float mascaraLado = smoothstep(0.0, 4.5, vMundo.x * uLadoOnda);
          float frenteOnda = mix(0.68, 0.96, uOndaProgresso);
          float faixa = exp(-abs(fatorBeira - frenteOnda) * 32.0);
          float pulso = sin(clamp(uOndaProgresso, 0.0, 1.0) * 3.14159265);
          vec3 luzOnda = vec3(0.68, 0.90, 1.0);
          base += luzOnda * faixa * mascaraLado * pulso * 0.72;
        }

        // Névoa suave fundindo o horizonte distante (-Z) ao céu
        vec3 corHorizonteCeu = mix(vec3(0.955, 0.565, 0.345), vec3(0.325, 0.195, 0.355), uMistura);
        float neblinaHorizonte = smoothstep(0.0, 0.24, fatorBeira);
        base = mix(corHorizonteCeu, base, neblinaHorizonte);

        gl_FragColor = vec4(base, 1.0);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });

  const mar = new THREE.Mesh(geometria, material);
  mar.name = "praia-mar";
  mar.position.set(0, -0.18, -21.5);
  return { mesh: mar, material };
}

function criarSkydomePraia(): { mesh: THREE.Mesh; material: THREE.ShaderMaterial } {
  const material = new THREE.ShaderMaterial({
    side: THREE.BackSide,
    depthWrite: false,
    uniforms: {
      uMistura: { value: 0 },
      uTempo: { value: 0 },
    },
    vertexShader: /* glsl */ `
      varying vec3 vDir;
      void main() {
        vDir = normalize(position);
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
      }
    `,
    fragmentShader: /* glsl */ `
      uniform float uMistura;
      uniform float uTempo;
      varying vec3 vDir;

      void main() {
        float h = clamp(vDir.y, 0.0, 1.0);

        vec3 crepTopo = vec3(0.145, 0.155, 0.315);
        vec3 crepMeio = vec3(0.565, 0.315, 0.425);
        vec3 crepHorizonte = vec3(0.955, 0.565, 0.345);

        vec3 noiTopo = vec3(0.042, 0.048, 0.145);
        vec3 noiMeio = vec3(0.115, 0.105, 0.275);
        vec3 noiHorizonte = vec3(0.325, 0.195, 0.355);

        vec3 corCrep = mix(crepHorizonte, crepMeio, smoothstep(0.0, 0.28, h));
        corCrep = mix(corCrep, crepTopo, smoothstep(0.24, 0.82, h));
        float brilhoOeste = exp(-abs(vDir.x) * 3.2) * exp(-h * 5.0) * (0.32 + 0.03 * sin(uTempo * 0.5));
        corCrep += vec3(0.98, 0.72, 0.42) * brilhoOeste;

        vec3 corNoite = mix(noiHorizonte, noiMeio, smoothstep(0.0, 0.30, h));
        corNoite = mix(corNoite, noiTopo, smoothstep(0.26, 0.85, h));

        vec3 cor = mix(corCrep, corNoite, uMistura);
        gl_FragColor = vec4(cor, 1.0);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });

  const mesh = new THREE.Mesh(new THREE.SphereGeometry(62, 32, 16), material);
  mesh.name = "praia-ceu";
  return { mesh, material };
}

function criarDiscoSolar(): { mesh: THREE.Mesh; material: THREE.ShaderMaterial } {
  const material = new THREE.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    uniforms: {
      uMistura: { value: 0 },
    },
    vertexShader: /* glsl */ `
      varying vec2 vUv;
      void main() {
        vUv = uv;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
      }
    `,
    fragmentShader: /* glsl */ `
      uniform float uMistura;
      varying vec2 vUv;

      void main() {
        vec2 p = vUv * 2.0 - 1.0;
        float d = length(p);
        float disco = smoothstep(0.36, 0.31, d);
        float halo = exp(-d * 3.2) * 0.45;
        vec3 cor = mix(vec3(1.0, 0.86, 0.56), vec3(0.98, 0.48, 0.28), uMistura);
        float visibilidade = mix(0.95, 0.0, smoothstep(0.25, 0.85, uMistura));
        gl_FragColor = vec4(cor, (disco + halo) * visibilidade);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });

  const sol = new THREE.Mesh(new THREE.PlaneGeometry(7.2, 7.2), material);
  sol.name = "praia-sol";
  sol.position.set(0, 3.6, -42);
  return { mesh: sol, material };
}

/** Cena 3D completa da Praia (areia modelada, shader de mar, pôr do sol, tochas, fogueira/brasas e ondas). */
export function criarCenaPraia(
  scene: THREE.Scene,
  cenario: CenarioFront,
  carregador: CarregadorModelos,
  solicitarRender: () => void,
  aoEventoPeriodico: () => void,
): Cena3DInterna {
  const corFundoCrep = new THREE.Color(0x3a2e4d);
  const corFundoNoite = new THREE.Color(0x121024);
  const fundoAtual = corFundoCrep.clone();
  scene.background = fundoAtual;

  const { mesh: ceuMesh, material: matCeu } = criarSkydomePraia();
  scene.add(ceuMesh);

  const { mesh: sol, material: matSol } = criarDiscoSolar();
  scene.add(sol);

  const { pontos: estrelas, material: matEstrelas } = criarCampoEstrelas({
    nome: "praia-estrelas",
    semente: 20261208,
    quantidade: 180,
    raio: 52,
    yMin: 2.0,
    yMax: 42,
    opacidadeCrepusculo: 0.04,
    opacidadeNoite: 0.76,
    cor: 0xf7efe4,
  });
  scene.add(estrelas);

  const luzes = criarLuzesBase(scene, {
    luzCeuCrepusculo: new THREE.Color(0xffb478),
    luzCeuNoite: new THREE.Color(0x463a72),
    chaoLuz: 0x4b382a,
    solCrepusculo: new THREE.Color(0xff9e5e),
    solNoite: new THREE.Color(0x9b82c4),
    intensidadeCeuCrepusculo: 1.05,
    intensidadeCeuNoite: 0.58,
    intensidadeSolCrepusculo: 1.85,
    intensidadeSolNoite: 0.78,
    posicaoSol: [-3.5, 6.2, 4.5],
  });

  scene.add(criarAreiaModelada());
  const { mesh: marMesh, material: matMar } = criarOceanoShader();
  scene.add(marMesh);

  const texHaloQuente = criarTexturaHalo(0xff9845);
  const chamaAberturaA = criarPontoDeChama(
    scene,
    "praia-luz-abertura-A",
    "praia-halo-abertura-A",
    texHaloQuente,
    0xffa04a,
    5.5,
    0.55,
  );
  const chamaAberturaB = criarPontoDeChama(
    scene,
    "praia-luz-abertura-B",
    "praia-halo-abertura-B",
    texHaloQuente,
    0xffa04a,
    5.5,
    0.55,
  );
  const chamaFogueira = criarPontoDeChama(
    scene,
    "praia-luz-fogueira",
    "praia-chama-fogueira",
    texHaloQuente,
    0xff8a36,
    7.5,
    0.95,
  );
  const chamaTocha = criarPontoDeChama(
    scene,
    "praia-luz-tocha",
    "praia-chama-tocha",
    texHaloQuente,
    0xffa952,
    5.5,
    0.6,
  );

  const { pontos: brasas, material: matBrasas } = criarParticulasSubindo({
    nome: "praia-brasas",
    semente: 5519,
    quantidade: 24,
    corBase: 0xffb347,
    corTopo: 0xff5a26,
    alturaMax: 1.35,
    raioBase: 0.22,
    velocidade: 0.52,
    tamanho: 10.5,
    aditivo: true,
  });
  scene.add(brasas);

  const gerenciadorProps = criarGerenciadorProps(scene, cenario, carregador, solicitarRender);

  const transicao = criarTransicaoMomento((t) => {
    fundoAtual.copy(corFundoCrep).lerp(corFundoNoite, t);
    definirUniform(matCeu, "uMistura", t);
    definirUniform(matSol, "uMistura", t);
    sol.position.y = 3.6 - t * 2.8;
    definirUniform(matEstrelas, "uMistura", t);
    definirUniform(matMar, "uMistura", t);
    luzes.aplicarMistura(t);
  });

  let ladoEvento: "esquerdo" | "direito" | null = null;
  let tempoInicioNoite: number | null = null;
  let ultimaOndaLancada = -1;
  let inicioOndaAtivaS: number | null = null;

  function sincronizarEfeitos(tempoSegundos: number, movimentoReduzido: boolean): boolean {
    const tEfetivo = movimentoReduzido ? 0 : tempoSegundos;
    const props = gerenciadorProps.estado();
    const mistura = transicao.valor();
    const emNoite = transicao.noiteAlvo() && mistura > 0.35;

    definirUniform(matCeu, "uTempo", tEfetivo);
    definirUniform(matEstrelas, "uTempo", tEfetivo);
    definirUniform(matMar, "uTempo", tEfetivo);

    // Abertura acender-junto: duas tochas em L2 e R2
    const mostrarAberturaA = props.aberturaAcesa || (props.aberturaAtiva && props.aberturaTocadaA);
    const mostrarAberturaB = props.aberturaAcesa || (props.aberturaAtiva && props.aberturaTocadaB);
    const pulsoA = props.aberturaAcesa ? 14 : 6 + (movimentoReduzido ? 0 : Math.sin(tEfetivo * 6.2) * 1.5);
    const pulsoB = props.aberturaAcesa ? 14 : 6 + (movimentoReduzido ? 0 : Math.cos(tEfetivo * 6.2) * 1.5);
    chamaAberturaA.atualizar(props.posAberturaA, mostrarAberturaA, pulsoA, 0.88, 0.56);
    chamaAberturaB.atualizar(props.posAberturaB, mostrarAberturaB, pulsoB, 0.88, 0.56);

    // Fogueira e brasas na revelação
    const posFogueira = props.pecasColocadas.get("fogueira");
    const fogueiraAcesa = emNoite && posFogueira !== undefined;
    const tremular = movimentoReduzido ? 0 : Math.sin(tEfetivo * 8.1) * 3.5 + Math.cos(tEfetivo * 12.7) * 1.8;
    chamaFogueira.atualizar(posFogueira, fogueiraAcesa, 24 + tremular, 0.92 + tremular * 0.015, 0.42);
    brasas.visible = fogueiraAcesa;
    if (emNoite && posFogueira !== undefined) {
      brasas.position.set(posFogueira[0], posFogueira[1] + 0.25, posFogueira[2]);
      definirUniform(matBrasas, "uTempo", tEfetivo);
      definirUniform(matBrasas, "uIntensidade", Math.min(1, mistura) * 0.9);
    }

    // Tocha colocada
    const posTocha = props.pecasColocadas.get("tocha");
    const tochaAcesa = emNoite && posTocha !== undefined;
    chamaTocha.atualizar(posTocha, tochaAcesa, 14 + tremular * 0.6, 0.86, 0.92);

    // Onda luminosa periódica no lado de ladoCadeira
    if (!emNoite || ladoEvento === null) {
      definirUniform(matMar, "uLadoOnda", 0);
      definirUniform(matMar, "uOndaProgresso", 0);
      tempoInicioNoite = null;
      ultimaOndaLancada = -1;
      inicioOndaAtivaS = null;
    } else {
      definirUniform(matMar, "uLadoOnda", ladoEvento === "direito" ? 1 : -1);
      if (movimentoReduzido) {
        definirUniform(matMar, "uOndaProgresso", 0.48);
      } else {
        tempoInicioNoite ??= tempoSegundos === 0 ? 0 : Math.max(0, tempoSegundos - 3.5);
        const decorridoNoite = tempoSegundos - tempoInicioNoite;
        const indiceEsperado =
          decorridoNoite >= PRIMEIRA_ONDA_S
            ? Math.min(MAX_ONDAS_SEQUENCIA - 1, Math.floor((decorridoNoite - PRIMEIRA_ONDA_S) / INTERVALO_ONDA_S))
            : -1;
        if (indiceEsperado > ultimaOndaLancada) {
          ultimaOndaLancada = indiceEsperado;
          inicioOndaAtivaS = tempoSegundos;
          aoEventoPeriodico();
        }
        if (inicioOndaAtivaS !== null) {
          const p = (tempoSegundos - inicioOndaAtivaS) / DURACAO_ONDA_S;
          definirUniform(matMar, "uOndaProgresso", p <= 1 ? p : 0);
          if (p > 1) {
            inicioOndaAtivaS = null;
          }
        } else {
          definirUniform(matMar, "uOndaProgresso", 0);
        }
      }
    }

    return !movimentoReduzido;
  }

  return {
    definirMomento(momento: Momento, imediato: boolean) {
      transicao.definir(momento, imediato);
      if (momento === "crepusculo") {
        tempoInicioNoite = null;
        ultimaOndaLancada = -1;
        inicioOndaAtivaS = null;
      }
    },
    atualizarVisao(visao: Visao | null) {
      gerenciadorProps.atualizarVisao(visao);
    },
    atualizarLadoEvento(lado: string | null) {
      ladoEvento = lado !== null && LADOS_EVENTO.has(lado) ? (lado as "esquerdo" | "direito") : null;
    },
    atualizar(tempoSegundos: number, deltaSegundos: number, movimentoReduzido = false): boolean {
      const movendoMomento = transicao.atualizar(deltaSegundos);
      const animandoEfeitos = sincronizarEfeitos(tempoSegundos, movimentoReduzido);
      return movendoMomento || animandoEfeitos;
    },
    destruir() {
      gerenciadorProps.destruir();
      disposeObjeto3D(scene);
    },
  };
}
