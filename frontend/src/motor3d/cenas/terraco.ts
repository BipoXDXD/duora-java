import * as THREE from "three";
import { mergeGeometries } from "three/addons/utils/BufferGeometryUtils.js";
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
  criarSemeador,
  criarTexturaHalo,
  criarTransicaoMomento,
  definirUniform,
} from "./base";

const LADOS_EVENTO = new Set(["esquerdo", "direito"]);

/** Faixas determinísticas de meteoro no lado esquerdo; espelhadas em X para o direito. */
const FAIXAS_METEORO = [
  { xInicio: -2.4, yInicio: 6.2, z: -24, dx: -4.6, dy: -1.9, comprimento: 3.1 },
  { xInicio: -8.6, yInicio: 5.4, z: -26, dx: -4.0, dy: -1.7, comprimento: 2.6 },
  { xInicio: -1.4, yInicio: 4.5, z: -22, dx: -3.8, dy: -1.5, comprimento: 2.4 },
  { xInicio: -6.2, yInicio: 3.6, z: -25, dx: -3.5, dy: -1.4, comprimento: 2.1 },
] as const;

const PROGRESSOS_ESTATICOS = [0.32, 0.56, 0.44, 0.68] as const;
const PRIMEIRO_METEORO_S = 3.0;
const INTERVALO_METEORO_S = 5.4;
const DURACAO_METEORO_S = 1.2;
const MAX_METEOROS_SEQUENCIA = 8;

function criarTexturaPedra(tamanho = 128): THREE.DataTexture {
  const dados = new Uint8Array(tamanho * tamanho * 4);
  const rand = criarSemeador(1337);
  const blocos = 4;
  const passo = tamanho / blocos;

  for (let y = 0; y < tamanho; y++) {
    const linha = Math.floor(y / passo);
    const desloc = (linha % 2) * (passo * 0.5);
    for (let x = 0; x < tamanho; x++) {
      const lx = (x + desloc) % passo;
      const ly = y % passo;
      const junta = lx < 2 || ly < 2;
      const blocoId = linha * blocos + Math.floor(((x + desloc) % tamanho) / passo);
      const variacao = ((blocoId * 37) % 19) - 9;
      const grao = Math.round((rand() - 0.5) * 10);
      const base = junta ? 38 : 64 + variacao + grao;
      const idx = (y * tamanho + x) * 4;
      dados[idx] = Math.max(20, Math.min(140, base - 4));
      dados[idx + 1] = Math.max(24, Math.min(155, base + 4));
      dados[idx + 2] = Math.max(30, Math.min(175, base + 14));
      dados[idx + 3] = 255;
    }
  }

  const tex = new THREE.DataTexture(dados, tamanho, tamanho, THREE.RGBAFormat);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(6, 4);
  tex.needsUpdate = true;
  return tex;
}

function criarTexturaRastro(largura = 64, altura = 16): THREE.DataTexture {
  const dados = new Uint8Array(largura * altura * 4);
  const meioY = (altura - 1) / 2;
  for (let y = 0; y < altura; y++) {
    const dy = Math.abs(y - meioY) / meioY;
    const perfilY = Math.pow(Math.max(0, 1 - dy), 1.8);
    for (let x = 0; x < largura; x++) {
      const u = x / (largura - 1);
      const cauda = Math.pow(u, 2.2);
      const alfa = perfilY * cauda;
      const idx = (y * largura + x) * 4;
      dados[idx] = 255;
      dados[idx + 1] = Math.round(235 + 20 * u);
      dados[idx + 2] = Math.round(205 + 45 * u);
      dados[idx + 3] = Math.round(alfa * 255);
    }
  }
  const tex = new THREE.DataTexture(dados, largura, altura, THREE.RGBAFormat);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.magFilter = THREE.LinearFilter;
  tex.minFilter = THREE.LinearFilter;
  tex.needsUpdate = true;
  return tex;
}

function criarSkydomeTerraco(): { mesh: THREE.Mesh; material: THREE.ShaderMaterial } {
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
        float h = clamp(vDir.y * 0.5 + 0.5, 0.0, 1.0);
        float horizonte = clamp(vDir.y, 0.0, 1.0);

        vec3 crepTopo = vec3(0.031, 0.082, 0.149);
        vec3 crepMeio = vec3(0.118, 0.251, 0.376);
        vec3 crepHorizonte = vec3(0.357, 0.486, 0.580);
        vec3 crepBrilho = vec3(0.949, 0.741, 0.439);

        vec3 noiTopo = vec3(0.012, 0.031, 0.055);
        vec3 noiMeio = vec3(0.027, 0.075, 0.129);
        vec3 noiHorizonte = vec3(0.063, 0.165, 0.251);

        vec3 corCrep = mix(crepHorizonte, crepMeio, smoothstep(0.0, 0.32, horizonte));
        corCrep = mix(corCrep, crepTopo, smoothstep(0.28, 0.85, horizonte));
        float faixaAmbar = exp(-abs(horizonte - 0.04) * 14.0) * (0.28 + 0.04 * sin(uTempo * 0.4));
        corCrep = mix(corCrep, crepBrilho, faixaAmbar);

        vec3 corNoite = mix(noiHorizonte, noiMeio, smoothstep(0.0, 0.35, horizonte));
        corNoite = mix(corNoite, noiTopo, smoothstep(0.30, 0.85, horizonte));

        vec3 cor = mix(corCrep, corNoite, uMistura);
        float abaixo = smoothstep(0.5, 0.42, h);
        cor = mix(cor, noiTopo, abaixo * 0.85);

        gl_FragColor = vec4(cor, 1.0);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });

  const mesh = new THREE.Mesh(new THREE.SphereGeometry(62, 32, 16), material);
  mesh.name = "terraco-ceu";
  return { mesh, material };
}

function criarLuaCrescente(): { mesh: THREE.Mesh; material: THREE.ShaderMaterial } {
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
        float disco = smoothstep(0.42, 0.38, length(p));
        float sombra = smoothstep(0.38, 0.34, length(p - vec2(0.18, 0.12)));
        float crescente = clamp(disco - sombra, 0.0, 1.0);
        float halo = exp(-length(p) * 3.4) * 0.28;
        float visibilidade = mix(0.45, 0.95, uMistura);
        vec3 cor = mix(vec3(0.95, 0.86, 0.68), vec3(0.97, 0.94, 0.86), uMistura);
        gl_FragColor = vec4(cor, (crescente + halo) * visibilidade);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });

  const mesh = new THREE.Mesh(new THREE.PlaneGeometry(3.8, 3.8), material);
  mesh.name = "terraco-lua";
  mesh.position.set(11.5, 7.6, -38);
  mesh.lookAt(0, 2, 4);
  return { mesh, material };
}

function criarArquiteturaTerraco(scene: THREE.Scene): void {
  // Piso de pedra procedural com junta sutil
  const texPedra = criarTexturaPedra();
  const piso = new THREE.Mesh(
    new THREE.BoxGeometry(10.2, 0.24, 6.4),
    new THREE.MeshStandardMaterial({
      map: texPedra,
      roughness: 0.86,
      metalness: 0.06,
    }),
  );
  piso.name = "terraco-piso";
  piso.position.set(0, -0.12, -0.2);
  piso.receiveShadow = true;
  scene.add(piso);

  // Mureta perimetral e corpo do edifício abaixo da laje (mesclados em 1 draw call)
  const partesMureta: THREE.BufferGeometry[] = [];
  const specsMureta: Array<[number, number, number, number, number, number]> = [
    [10.2, 0.62, 0.32, 0, 0.31, -3.24],
    [0.32, 0.62, 6.4, -4.94, 0.31, -0.2],
    [0.32, 0.62, 6.4, 4.94, 0.31, -0.2],
    [10.16, 8.0, 6.36, 0, -4.24, -0.2],
  ];
  for (const [w, h, d, x, y, z] of specsMureta) {
    const g = new THREE.BoxGeometry(w, h, d);
    g.translate(x, y, z);
    partesMureta.push(g);
  }
  const geoMureta = mergeGeometries(partesMureta, false);
  for (const g of partesMureta) g.dispose();
  const mureta = new THREE.Mesh(
    geoMureta,
    new THREE.MeshStandardMaterial({ color: 0x3b4d5e, roughness: 0.88, metalness: 0.08 }),
  );
  mureta.name = "terraco-mureta";
  mureta.castShadow = true;
  mureta.receiveShadow = true;
  scene.add(mureta);

  // Guarda-corpo metálico sutil sobre a mureta (1 draw call)
  const partesGrade: THREE.BufferGeometry[] = [];
  const adicionarCaixa = (w: number, h: number, d: number, x: number, y: number, z: number) => {
    const g = new THREE.BoxGeometry(w, h, d);
    g.translate(x, y, z);
    partesGrade.push(g);
  };
  // Corrimão superior e travessa intermediária do fundo e laterais
  adicionarCaixa(10.0, 0.045, 0.045, 0, 1.04, -3.24);
  adicionarCaixa(10.0, 0.03, 0.03, 0, 0.83, -3.24);
  adicionarCaixa(0.045, 0.045, 6.2, -4.94, 1.04, -0.2);
  adicionarCaixa(0.045, 0.045, 6.2, 4.94, 1.04, -0.2);
  for (let x = -4.8; x <= 4.85; x += 1.6) {
    adicionarCaixa(0.04, 0.44, 0.04, x, 0.84, -3.24);
  }
  for (let z = -2.2; z <= 2.7; z += 1.6) {
    adicionarCaixa(0.04, 0.44, 0.04, -4.94, 0.84, z);
    adicionarCaixa(0.04, 0.44, 0.04, 4.94, 0.84, z);
  }
  const geoGrade = mergeGeometries(partesGrade, false);
  for (const g of partesGrade) g.dispose();
  const guardaCorpo = new THREE.Mesh(
    geoGrade,
    new THREE.MeshStandardMaterial({ color: 0x202d3a, roughness: 0.38, metalness: 0.78 }),
  );
  guardaCorpo.name = "terraco-guarda-corpo";
  guardaCorpo.castShadow = true;
  scene.add(guardaCorpo);
}

function criarHorizonteUrbano(scene: THREE.Scene): {
  matPredios: THREE.MeshStandardMaterial;
  matJanelas: THREE.ShaderMaterial;
} {
  const rand = criarSemeador(90421);
  const blocos: THREE.BufferGeometry[] = [];
  const janelasPos: number[] = [];
  const janelasFase: number[] = [];

  const baseY = -16.0;
  const predioCount = 26;
  for (let i = 0; i < predioCount; i++) {
    const t = i / (predioCount - 1);
    const x = -22 + t * 44 + (rand() - 0.5) * 0.9;
    const z = -20 - rand() * 8;
    const largura = 1.1 + rand() * 1.6;
    const profundidade = 1.2 + rand() * 1.6;
    const topoY = -0.2 + rand() * 2.4;
    const altura = topoY - baseY;
    const g = new THREE.BoxGeometry(largura, altura, profundidade);
    g.translate(x, (topoY + baseY) / 2, z);
    blocos.push(g);

    const numJanelas = 2 + Math.floor(rand() * 5);
    for (let j = 0; j < numJanelas; j++) {
      janelasPos.push(x + (rand() - 0.5) * largura * 0.65, -2.5 + rand() * (topoY + 2.2), z + profundidade / 2 + 0.05);
      janelasFase.push(rand() * Math.PI * 2);
    }
  }

  const geoHorizonte = mergeGeometries(blocos, false);
  for (const g of blocos) g.dispose();
  const matPredios = new THREE.MeshStandardMaterial({
    color: 0x16293b,
    roughness: 0.95,
    metalness: 0.05,
  });
  const horizonte = new THREE.Mesh(geoHorizonte, matPredios);
  horizonte.name = "terraco-horizonte";
  scene.add(horizonte);

  const geoJanelas = new THREE.BufferGeometry();
  geoJanelas.setAttribute("position", new THREE.Float32BufferAttribute(janelasPos, 3));
  geoJanelas.setAttribute("aFase", new THREE.Float32BufferAttribute(janelasFase, 1));
  const matJanelas = new THREE.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    uniforms: {
      uMistura: { value: 0 },
      uTempo: { value: 0 },
      uCor: { value: new THREE.Color(0xf2bd70) },
    },
    vertexShader: /* glsl */ `
      attribute float aFase;
      varying float vFase;
      void main() {
        vFase = aFase;
        vec4 mv = modelViewMatrix * vec4(position, 1.0);
        gl_PointSize = 3.2 * (22.0 / max(1.0, -mv.z));
        gl_Position = projectionMatrix * mv;
      }
    `,
    fragmentShader: /* glsl */ `
      uniform float uMistura;
      uniform float uTempo;
      uniform vec3 uCor;
      varying float vFase;
      void main() {
        float pulsar = 0.78 + 0.22 * sin(uTempo * 0.9 + vFase);
        float alfa = mix(0.18, 0.72, uMistura) * pulsar;
        gl_FragColor = vec4(uCor, alfa);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });
  const janelas = new THREE.Points(geoJanelas, matJanelas);
  janelas.name = "terraco-janelas";
  janelas.frustumCulled = false;
  scene.add(janelas);

  return { matPredios, matJanelas };
}

/** Cena 3D completa do Terraço das Estrelas Cadentes (arquitetura, skydome, lanterna, vapor e meteoros). */
export function criarCenaTerraco(
  scene: THREE.Scene,
  cenario: CenarioFront,
  carregador: CarregadorModelos,
  solicitarRender: () => void,
  aoEventoPeriodico: () => void,
): Cena3DInterna {
  const corFundoCrep = new THREE.Color(0x0d1f30);
  const corFundoNoite = new THREE.Color(0x050c14);
  const fundoAtual = corFundoCrep.clone();
  scene.background = fundoAtual;

  const { mesh: ceuMesh, material: matCeu } = criarSkydomeTerraco();
  scene.add(ceuMesh);

  const { pontos: estrelas, material: matEstrelas } = criarCampoEstrelas({
    nome: "terraco-estrelas",
    semente: 20261207,
    quantidade: 240,
    raio: 52,
    yMin: 2.0,
    yMax: 42,
    opacidadeCrepusculo: 0.24,
    opacidadeNoite: 0.95,
  });
  scene.add(estrelas);

  const { mesh: lua, material: matLua } = criarLuaCrescente();
  scene.add(lua);

  const luzes = criarLuzesBase(scene, {
    luzCeuCrepusculo: new THREE.Color(0x7aa0c4),
    luzCeuNoite: new THREE.Color(0x213b5c),
    chaoLuz: 0x161d26,
    solCrepusculo: new THREE.Color(0xf2bd70),
    solNoite: new THREE.Color(0x88b2e6),
    intensidadeCeuCrepusculo: 0.95,
    intensidadeCeuNoite: 0.78,
    intensidadeSolCrepusculo: 1.75,
    intensidadeSolNoite: 1.05,
    posicaoSol: [4.2, 7.2, 4.8],
  });

  criarArquiteturaTerraco(scene);
  const { matPredios, matJanelas } = criarHorizonteUrbano(scene);

  // Luzes de abertura e lanterna pré-alocadas (zero recompilação de shader em runtime)
  const texHaloQuente = criarTexturaHalo(0xffc97a);
  const chamaAberturaA = criarPontoDeChama(
    scene,
    "terraco-luz-abertura-A",
    "terraco-halo-abertura-A",
    texHaloQuente,
    0xffbd6b,
    5.5,
    0.55,
  );
  const chamaAberturaB = criarPontoDeChama(
    scene,
    "terraco-luz-abertura-B",
    "terraco-halo-abertura-B",
    texHaloQuente,
    0xffbd6b,
    5.5,
    0.55,
  );
  const chamaLanterna = criarPontoDeChama(
    scene,
    "terraco-luz-lanterna",
    "terraco-chama-lanterna",
    texHaloQuente,
    0xffb55e,
    6.0,
    0.65,
  );

  const { pontos: vapor, material: matVapor } = criarParticulasSubindo({
    nome: "terraco-vapor",
    semente: 7741,
    quantidade: 18,
    corBase: 0xebe6dc,
    corTopo: 0xc2d4e6,
    alturaMax: 0.72,
    raioBase: 0.07,
    velocidade: 0.42,
    tamanho: 12.0,
  });
  scene.add(vapor);

  // 4 meteoros determinísticos em 1 InstancedMesh (1 draw call)
  const texRastro = criarTexturaRastro();
  const matMeteoros = new THREE.MeshBasicMaterial({
    map: texRastro,
    transparent: true,
    opacity: 0.92,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide,
  });
  const meteoros = new THREE.InstancedMesh(new THREE.PlaneGeometry(1, 0.11), matMeteoros, 4);
  meteoros.name = "terraco-meteoros";
  meteoros.visible = false;
  meteoros.frustumCulled = false;
  scene.add(meteoros);

  const gerenciadorProps = criarGerenciadorProps(scene, cenario, carregador, solicitarRender);

  const corPredioCrep = new THREE.Color(0x1b344d);
  const corPredioNoite = new THREE.Color(0x091522);

  const transicao = criarTransicaoMomento((t) => {
    fundoAtual.copy(corFundoCrep).lerp(corFundoNoite, t);
    definirUniform(matCeu, "uMistura", t);
    definirUniform(matEstrelas, "uMistura", t);
    definirUniform(matLua, "uMistura", t);
    definirUniform(matJanelas, "uMistura", t);
    matPredios.color.copy(corPredioCrep).lerp(corPredioNoite, t);
    luzes.aplicarMistura(t);
  });

  let ladoEvento: "esquerdo" | "direito" | null = null;
  let tempoInicioNoite: number | null = null;
  let proximoIndiceMeteoro = 0;
  let ultimoMeteoroLancado = -1;
  let meteorosAtivos: Array<{ faixa: number; inicioS: number }> = [];

  const dummyObj = new THREE.Object3D();

  function posicionarInstanciaMeteoro(
    indice: number,
    faixaIdx: number,
    progresso: number,
    lado: "esquerdo" | "direito",
    escalaVisivel: number,
  ): void {
    const faixa = FAIXAS_METEORO[faixaIdx];
    if (!faixa || escalaVisivel <= 0) {
      dummyObj.position.set(0, -100, 0);
      dummyObj.scale.set(0.0001, 0.0001, 0.0001);
      dummyObj.updateMatrix();
      meteoros.setMatrixAt(indice, dummyObj.matrix);
      return;
    }
    const sinal = lado === "direito" ? -1 : 1;
    const x0 = faixa.xInicio * sinal;
    const dx = faixa.dx * sinal;
    const x = x0 + dx * progresso;
    const y = faixa.yInicio + faixa.dy * progresso;
    const angulo = Math.atan2(faixa.dy, dx);
    dummyObj.position.set(x, y, faixa.z);
    dummyObj.rotation.set(0, 0, angulo);
    dummyObj.scale.set(faixa.comprimento * escalaVisivel, escalaVisivel, 1);
    dummyObj.updateMatrix();
    meteoros.setMatrixAt(indice, dummyObj.matrix);
  }

  function sincronizarEfeitos(tempoSegundos: number, movimentoReduzido: boolean): boolean {
    const tEfetivo = movimentoReduzido ? 0 : tempoSegundos;
    const props = gerenciadorProps.estado();
    const mistura = transicao.valor();
    const emNoite = transicao.noiteAlvo() && mistura > 0.35;

    definirUniform(matCeu, "uTempo", tEfetivo);
    definirUniform(matEstrelas, "uTempo", tEfetivo);
    definirUniform(matJanelas, "uTempo", tEfetivo);

    // Abertura acender-junto: lanternas em L2 e R2
    const mostrarAberturaA = props.aberturaAcesa || (props.aberturaAtiva && props.aberturaTocadaA);
    const mostrarAberturaB = props.aberturaAcesa || (props.aberturaAtiva && props.aberturaTocadaB);
    const pulsoA = props.aberturaAcesa ? 14 : 6 + (movimentoReduzido ? 0 : Math.sin(tEfetivo * 6.0) * 1.5);
    const pulsoB = props.aberturaAcesa ? 14 : 6 + (movimentoReduzido ? 0 : Math.cos(tEfetivo * 6.0) * 1.5);
    chamaAberturaA.atualizar(props.posAberturaA, mostrarAberturaA, pulsoA, 0.85, 0.32);
    chamaAberturaB.atualizar(props.posAberturaB, mostrarAberturaB, pulsoB, 0.85, 0.32);

    // Revelação: chama da lanterna e vapor da garrafa
    const posLanterna = props.pecasColocadas.get("lanterna");
    const lanternaAcesa = emNoite && posLanterna !== undefined;
    const tremor = movimentoReduzido ? 0 : Math.sin(tEfetivo * 7.4) * 2.2 + Math.cos(tEfetivo * 11.1) * 1.1;
    chamaLanterna.atualizar(posLanterna, lanternaAcesa, 16 + tremor, 0.85 + tremor * 0.03, 0.42);

    const posGarrafa = props.pecasColocadas.get("garrafa");
    const vaporAtivo = emNoite && posGarrafa !== undefined;
    vapor.visible = vaporAtivo;
    if (emNoite && posGarrafa !== undefined) {
      vapor.position.set(posGarrafa[0], posGarrafa[1] + 0.44, posGarrafa[2]);
      definirUniform(matVapor, "uTempo", tEfetivo);
      definirUniform(matVapor, "uIntensidade", Math.min(1, mistura) * 0.65);
    }

    // Meteoros no lado de ladoTelescopio
    if (!emNoite || ladoEvento === null) {
      meteoros.visible = false;
      tempoInicioNoite = null;
      proximoIndiceMeteoro = 0;
      ultimoMeteoroLancado = -1;
      meteorosAtivos = [];
    } else if (movimentoReduzido) {
      meteoros.visible = true;
      for (let i = 0; i < 4; i++) {
        posicionarInstanciaMeteoro(i, i, PROGRESSOS_ESTATICOS[i] ?? 0.4, ladoEvento, 1);
      }
      meteoros.instanceMatrix.needsUpdate = true;
    } else {
      tempoInicioNoite ??= tempoSegundos === 0 ? 0 : Math.max(0, tempoSegundos - 3.5);
      const decorridoNoite = tempoSegundos - tempoInicioNoite;
      const indiceEsperado =
        decorridoNoite >= PRIMEIRO_METEORO_S
          ? Math.min(
              MAX_METEOROS_SEQUENCIA - 1,
              Math.floor((decorridoNoite - PRIMEIRO_METEORO_S) / INTERVALO_METEORO_S),
            )
          : -1;
      if (indiceEsperado > ultimoMeteoroLancado && proximoIndiceMeteoro < MAX_METEOROS_SEQUENCIA) {
        ultimoMeteoroLancado = indiceEsperado;
        meteorosAtivos.push({ faixa: proximoIndiceMeteoro % 4, inicioS: tempoSegundos });
        proximoIndiceMeteoro += 1;
        aoEventoPeriodico();
      }
      meteorosAtivos = meteorosAtivos.filter((m) => tempoSegundos - m.inicioS <= DURACAO_METEORO_S);
      meteoros.visible = true;
      for (let i = 0; i < 4; i++) {
        const ativo = meteorosAtivos.find((m) => m.faixa === i);
        if (ativo) {
          const p = (tempoSegundos - ativo.inicioS) / DURACAO_METEORO_S;
          const fade = Math.sin(p * Math.PI);
          posicionarInstanciaMeteoro(i, i, p, ladoEvento, Math.max(0.15, fade));
        } else {
          posicionarInstanciaMeteoro(i, i, 0, ladoEvento, 0);
        }
      }
      meteoros.instanceMatrix.needsUpdate = true;
    }

    return (
      !movimentoReduzido &&
      (emNoite ||
        props.aberturaAtiva ||
        props.aberturaAcesa ||
        Math.abs(transicao.valor() - (transicao.noiteAlvo() ? 1 : 0)) > 0.001)
    );
  }

  return {
    definirMomento(momento: Momento, imediato: boolean) {
      transicao.definir(momento, imediato);
      if (momento === "crepusculo") {
        tempoInicioNoite = null;
        proximoIndiceMeteoro = 0;
        ultimoMeteoroLancado = -1;
        meteorosAtivos = [];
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
