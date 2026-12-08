import * as THREE from "three";
import { mergeGeometries } from "three/addons/utils/BufferGeometryUtils.js";
import type { CenarioFront } from "../../cenario/tipos";
import type { Momento } from "../../dominio/dados";
import type { Visao } from "../../dominio/visao";
import { disposeObjeto3D, type CarregadorModelos } from "../recursos";
import {
  type Cena3DInterna,
  carregarPropsAmbiente,
  criarCampoEstrelas,
  criarGerenciadorProps,
  criarLuzesBase,
  criarParticulasSubindo,
  criarPontoDeChama,
  criarSemeador,
  criarSkydomeTexturizado,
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
        float r = length(p);
        float disco = smoothstep(0.40, 0.36, r);
        float sombra = smoothstep(0.37, 0.33, length(p - vec2(0.18, 0.12)));
        float crescente = clamp(disco - sombra, 0.0, 1.0);
        float halo = exp(-r * 3.6) * 0.24;
        float visibilidade = mix(0.62, 0.82, uMistura);
        vec3 cor = mix(vec3(1.02, 0.96, 0.82), vec3(1.12, 1.06, 0.92), uMistura);
        gl_FragColor = vec4(cor * (crescente * 1.18 + halo), (crescente + halo) * visibilidade);
      }
    `,
  });

  const mesh = new THREE.Mesh(new THREE.PlaneGeometry(3.4, 3.4), material);
  mesh.name = "terraco-lua";
  mesh.position.set(11.8, 7.8, -38);
  mesh.lookAt(0, 2, 4);
  return { mesh, material };
}

function anexarCaixa(
  lista: THREE.BufferGeometry[],
  w: number,
  h: number,
  d: number,
  x: number,
  y: number,
  z: number,
): void {
  const g = new THREE.BoxGeometry(w, h, d);
  g.translate(x, y, z);
  lista.push(g);
}

function criarArquiteturaTerraco(
  scene: THREE.Scene,
  carregador: CarregadorModelos,
  solicitarRender: () => void,
): { matLampadas: THREE.MeshStandardMaterial } {
  const baseTexturas = "/assets/cenarios/terraco/texturas";

  // 1. Piso de ardósia mediterrânea 2K PBR
  const matPiso = new THREE.MeshStandardMaterial({
    color: 0xd8d1c7,
    roughness: 0.88,
    metalness: 0.06,
    normalScale: new THREE.Vector2(0.9, 0.9),
  });
  const piso = new THREE.Mesh(new THREE.BoxGeometry(10.4, 0.26, 6.6), matPiso);
  piso.name = "terraco-piso";
  piso.position.set(0, -0.13, -0.2);
  piso.receiveShadow = true;
  scene.add(piso);

  const carregarPiso = (sufixo: string, srgb: boolean) =>
    carregador.carregarTextura?.(`${baseTexturas}/${sufixo}`, { srgb, wrap: true, repeat: [4.6, 3.0] }) ??
    Promise.resolve(null);
  void Promise.all([
    carregarPiso("piso.webp", true),
    carregarPiso("piso-normal.webp", false),
    carregarPiso("piso-roughness.webp", false),
  ]).then(([albedo, normal, roughness]) => {
    if (!albedo && !normal && !roughness) return;
    if (albedo) {
      matPiso.map = albedo;
      matPiso.color.setHex(0xffffff);
    }
    if (normal) matPiso.normalMap = normal;
    if (roughness) matPiso.roughnessMap = roughness;
    matPiso.needsUpdate = true;
    solicitarRender();
  });

  // 2. Mureta em alvenaria rebocada 2K PBR + soleira de pedra + 4 pilastras + corpo do edifício (1 draw call)
  const partesMureta: THREE.BufferGeometry[] = [];
  // Paredes baixas + rodapé/plinto junto ao piso
  anexarCaixa(partesMureta, 10.4, 0.56, 0.34, 0, 0.28, -3.26);
  anexarCaixa(partesMureta, 0.34, 0.56, 6.6, -5.03, 0.28, -0.2);
  anexarCaixa(partesMureta, 0.34, 0.56, 6.6, 5.03, 0.28, -0.2);
  anexarCaixa(partesMureta, 10.12, 0.09, 0.42, 0, 0.045, -3.22);
  anexarCaixa(partesMureta, 0.42, 0.09, 6.3, -4.99, 0.045, -0.2);
  anexarCaixa(partesMureta, 0.42, 0.09, 6.3, 4.99, 0.045, -0.2);
  // Soleira / pingadeira chanfrada no topo da mureta
  anexarCaixa(partesMureta, 10.52, 0.08, 0.44, 0, 0.58, -3.26);
  anexarCaixa(partesMureta, 0.44, 0.08, 6.72, -5.03, 0.58, -0.2);
  anexarCaixa(partesMureta, 0.44, 0.08, 6.72, 5.03, 0.58, -0.2);
  // 4 pilastras estruturais no parapeito traseiro + 2 pilastras avançadas nas laterais
  for (const px of [-4.98, -1.72, 1.72, 4.98]) {
    anexarCaixa(partesMureta, 0.48, 0.88, 0.48, px, 0.44, -3.26);
    anexarCaixa(partesMureta, 0.56, 0.07, 0.56, px, 0.9, -3.26);
    anexarCaixa(partesMureta, 0.52, 0.05, 0.52, px, 0.95, -3.26);
  }
  for (const px of [-5.03, 5.03]) {
    anexarCaixa(partesMureta, 0.46, 0.88, 0.46, px, 0.44, 1.85);
    anexarCaixa(partesMureta, 0.54, 0.07, 0.54, px, 0.9, 1.85);
    anexarCaixa(partesMureta, 0.5, 0.05, 0.5, px, 0.95, 1.85);
  }
  // Base arquitetônica do prédio abaixo do terraço
  anexarCaixa(partesMureta, 10.36, 8.2, 6.56, 0, -4.36, -0.2);

  const geoMureta = mergeGeometries(partesMureta, false);
  for (const g of partesMureta) g.dispose();
  const matMureta = new THREE.MeshStandardMaterial({
    color: 0xa89f92,
    roughness: 0.92,
    metalness: 0.04,
    normalScale: new THREE.Vector2(1.05, 1.05),
  });
  const mureta = new THREE.Mesh(geoMureta, matMureta);
  mureta.name = "terraco-mureta";
  mureta.castShadow = true;
  mureta.receiveShadow = true;
  scene.add(mureta);

  const carregarMureta = (sufixo: string, srgb: boolean) =>
    carregador.carregarTextura?.(`${baseTexturas}/${sufixo}`, { srgb, wrap: true, repeat: [3.2, 1.0] }) ??
    Promise.resolve(null);
  void Promise.all([
    carregarMureta("mureta.webp", true),
    carregarMureta("mureta-normal.webp", false),
    carregarMureta("mureta-roughness.webp", false),
  ]).then(([albedo, normal, roughness]) => {
    if (!albedo && !normal && !roughness) return;
    if (albedo) {
      matMureta.map = albedo;
      matMureta.color.setHex(0xbcb2a4);
    }
    if (normal) matMureta.normalMap = normal;
    if (roughness) matMureta.roughnessMap = roughness;
    matMureta.needsUpdate = true;
    solicitarRender();
  });

  // 3. Guarda-corpo de ferro forjado com balaústres densos e postes altos de varal (1 draw call)
  const partesGrade: THREE.BufferGeometry[] = [];
  // Corrimão superior e barra inferior no fundo
  anexarCaixa(partesGrade, 10.0, 0.05, 0.05, 0, 1.06, -3.26);
  anexarCaixa(partesGrade, 10.0, 0.03, 0.03, 0, 0.68, -3.26);
  // Corrimãos laterais
  anexarCaixa(partesGrade, 0.05, 0.05, 6.2, -5.03, 1.06, -0.2);
  anexarCaixa(partesGrade, 0.03, 0.03, 6.2, -5.03, 0.68, -0.2);
  anexarCaixa(partesGrade, 0.05, 0.05, 6.2, 5.03, 1.06, -0.2);
  anexarCaixa(partesGrade, 0.03, 0.03, 6.2, 5.03, 0.68, -0.2);
  // Balaústres verticais no fundo (a cada 0.42m, pulando pilastras)
  for (let x = -4.62; x <= 4.63; x += 0.42) {
    if (Math.abs(Math.abs(x) - 1.72) < 0.24) continue;
    anexarCaixa(partesGrade, 0.026, 0.42, 0.026, x, 0.85, -3.26);
  }
  // Balaústres laterais
  for (let z = -2.85; z <= 2.65; z += 0.46) {
    if (Math.abs(z - 1.85) < 0.24) continue;
    anexarCaixa(partesGrade, 0.026, 0.42, 0.026, -5.03, 0.85, z);
    anexarCaixa(partesGrade, 0.026, 0.42, 0.026, 5.03, 0.85, z);
  }
  // Postes altos delgados de ferro sustentando o varal de luzes
  const ancorasPostes: Array<[number, number]> = [
    [-4.98, -3.26],
    [0.0, -3.26],
    [4.98, -3.26],
    [-5.03, 1.85],
    [5.03, 1.85],
  ];
  for (const [px, pz] of ancorasPostes) {
    anexarCaixa(partesGrade, 0.048, 1.65, 0.048, px, 1.72, pz);
  }

  const geoGrade = mergeGeometries(partesGrade, false);
  for (const g of partesGrade) g.dispose();
  const guardaCorpo = new THREE.Mesh(
    geoGrade,
    new THREE.MeshStandardMaterial({ color: 0x1b222c, roughness: 0.36, metalness: 0.84 }),
  );
  guardaCorpo.name = "terraco-guarda-corpo";
  guardaCorpo.castShadow = true;
  scene.add(guardaCorpo);

  // 4. Varal de luzinhas Edison quentes (catenárias no fundo e laterais)
  const curvas: THREE.CatmullRomCurve3[] = [
    new THREE.CatmullRomCurve3([
      new THREE.Vector3(-4.98, 2.52, -3.26),
      new THREE.Vector3(-2.49, 2.22, -3.26),
      new THREE.Vector3(0.0, 2.52, -3.26),
    ]),
    new THREE.CatmullRomCurve3([
      new THREE.Vector3(0.0, 2.52, -3.26),
      new THREE.Vector3(2.49, 2.22, -3.26),
      new THREE.Vector3(4.98, 2.52, -3.26),
    ]),
    new THREE.CatmullRomCurve3([
      new THREE.Vector3(-4.98, 2.52, -3.26),
      new THREE.Vector3(-5.01, 2.18, -0.7),
      new THREE.Vector3(-5.03, 2.52, 1.85),
    ]),
    new THREE.CatmullRomCurve3([
      new THREE.Vector3(4.98, 2.52, -3.26),
      new THREE.Vector3(5.01, 2.18, -0.7),
      new THREE.Vector3(5.03, 2.52, 1.85),
    ]),
  ];

  const tubos = curvas.map((c) => new THREE.TubeGeometry(c, 18, 0.011, 5, false));
  const geoFios = mergeGeometries(tubos, false);
  for (const t of tubos) t.dispose();
  const varalFios = new THREE.Mesh(
    geoFios,
    new THREE.MeshStandardMaterial({ color: 0x161a20, roughness: 0.65, metalness: 0.25 }),
  );
  varalFios.name = "terraco-varal-fios";
  scene.add(varalFios);

  const posicoesLampadas: THREE.Vector3[] = [];
  for (let c = 0; c < curvas.length; c++) {
    const curva = curvas[c];
    if (!curva) continue;
    const qtd = c < 2 ? 6 : 5;
    for (let i = 1; i <= qtd; i++) {
      const t = i / (qtd + 1);
      const p = curva.getPoint(t);
      p.y -= 0.045;
      posicoesLampadas.push(p);
    }
  }
  const matLampadas = new THREE.MeshStandardMaterial({
    color: 0xffd599,
    emissive: 0xffa84c,
    emissiveIntensity: 2.0,
    roughness: 0.2,
    metalness: 0.0,
  });
  const lampadas = new THREE.InstancedMesh(
    new THREE.SphereGeometry(0.042, 10, 8),
    matLampadas,
    posicoesLampadas.length,
  );
  lampadas.name = "terraco-varal-lampadas";
  const dummyLampada = new THREE.Object3D();
  for (let i = 0; i < posicoesLampadas.length; i++) {
    const p = posicoesLampadas[i];
    if (!p) continue;
    dummyLampada.position.copy(p);
    dummyLampada.scale.set(1, 1.28, 1);
    dummyLampada.updateMatrix();
    lampadas.setMatrixAt(i, dummyLampada.matrix);
  }
  lampadas.instanceMatrix.needsUpdate = true;
  scene.add(lampadas);

  return { matLampadas };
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
  // 3 planos de profundidade arquitetônica (frente, médio e fundo) mesclados em 1 draw call
  const camadas = [
    { quantidade: 14, zBase: -17.5, zSpan: 4.5, larguraMin: 1.3, larguraMax: 2.2, topoMin: -0.9, topoMax: 1.1 },
    { quantidade: 18, zBase: -23.0, zSpan: 5.0, larguraMin: 1.2, larguraMax: 2.4, topoMin: -0.2, topoMax: 2.5 },
    { quantidade: 16, zBase: -29.5, zSpan: 6.5, larguraMin: 1.6, larguraMax: 3.1, topoMin: 0.4, topoMax: 3.4 },
  ] as const;

  for (const camada of camadas) {
    for (let i = 0; i < camada.quantidade; i++) {
      const t = i / (camada.quantidade - 1);
      const x = -25 + t * 50 + (rand() - 0.5) * 1.1;
      const z = camada.zBase - rand() * camada.zSpan;
      const largura = camada.larguraMin + rand() * (camada.larguraMax - camada.larguraMin);
      const profundidade = 1.4 + rand() * 1.8;
      const topoY = camada.topoMin + rand() * (camada.topoMax - camada.topoMin);
      const altura = topoY - baseY;

      const corpo = new THREE.BoxGeometry(largura, altura, profundidade);
      corpo.translate(x, (topoY + baseY) / 2, z);
      blocos.push(corpo);

      // Coroamento / cobertura escalonada ou antena sutil para silhueta realista
      if (rand() > 0.38) {
        const coroaW = largura * (0.52 + rand() * 0.25);
        const coroaH = 0.22 + rand() * 0.45;
        const coroaD = profundidade * 0.65;
        const coroa = new THREE.BoxGeometry(coroaW, coroaH, coroaD);
        coroa.translate(x + (rand() - 0.5) * 0.15, topoY + coroaH / 2, z);
        blocos.push(coroa);
        if (rand() > 0.55) {
          const haste = new THREE.BoxGeometry(0.05, 0.55 + rand() * 0.65, 0.05);
          haste.translate(x, topoY + coroaH + 0.3, z);
          blocos.push(haste);
        }
      }

      // Grade organizada de janelas iluminadas por andar
      const colunas = Math.max(2, Math.floor(largura / 0.45));
      const andares = 2 + Math.floor(rand() * 4);
      for (let a = 0; a < andares; a++) {
        const jy = topoY - 0.42 - a * 0.58;
        if (jy < -3.2) continue;
        for (let c = 0; c < colunas; c++) {
          if (rand() > 0.56) continue;
          const jx = x - largura * 0.34 + (colunas > 1 ? (c / (colunas - 1)) * largura * 0.68 : 0);
          janelasPos.push(jx, jy, z + profundidade / 2 + 0.06);
          janelasFase.push(rand() * Math.PI * 2);
        }
      }
    }
  }

  const geoHorizonte = mergeGeometries(blocos, false);
  for (const g of blocos) g.dispose();
  const matPredios = new THREE.MeshStandardMaterial({
    color: 0x16293b,
    roughness: 0.94,
    metalness: 0.06,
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
      uCor: { value: new THREE.Color(0xf6be6c) },
    },
    vertexShader: /* glsl */ `
      attribute float aFase;
      varying float vFase;
      void main() {
        vFase = aFase;
        vec4 mv = modelViewMatrix * vec4(position, 1.0);
        gl_PointSize = 3.8 * (22.0 / max(1.0, -mv.z));
        gl_Position = projectionMatrix * mv;
      }
    `,
    fragmentShader: /* glsl */ `
      uniform float uMistura;
      uniform float uTempo;
      uniform vec3 uCor;
      varying float vFase;
      void main() {
        vec2 p = gl_PointCoord - vec2(0.5);
        if (abs(p.x) > 0.34 || abs(p.y) > 0.44) discard;
        float pulsar = 0.80 + 0.20 * sin(uTempo * 0.85 + vFase);
        float alfa = mix(0.68, 0.90, uMistura) * pulsar;
        vec3 tom = mix(uCor, vec3(0.95, 0.88, 0.72), fract(vFase * 3.7) * 0.35);
        gl_FragColor = vec4(tom * mix(1.55, 1.90, uMistura), alfa);
      }
    `,
  });
  const janelas = new THREE.Points(geoJanelas, matJanelas);
  janelas.name = "terraco-janelas";
  janelas.frustumCulled = false;
  scene.add(janelas);

  return { matPredios, matJanelas };
}

/** Cena 3D completa d'O Terraço Estrelado (IBL, texturas 4K/2K PBR, varal de luzes, lanterna e meteoros). */
export function criarCenaTerraco(
  scene: THREE.Scene,
  cenario: CenarioFront,
  carregador: CarregadorModelos,
  solicitarRender: () => void,
  aoEventoPeriodico: () => void,
  modoLeve = false,
): Cena3DInterna {
  const corFundoCrep = new THREE.Color(0x07101c);
  const corFundoNoite = new THREE.Color(0x050c15);
  const fundoAtual = corFundoCrep.clone();
  scene.background = fundoAtual;

  const neblina = new THREE.FogExp2(0x0b1726, 0.013);
  scene.fog = neblina;

  const baseTexturas = "/assets/cenarios/terraco/texturas";
  const { mesh: ceuMesh, material: matCeu } = criarSkydomeTexturizado({
    nome: "terraco-ceu",
    urlCrepusculo: `${baseTexturas}/ceu-noite.webp`,
    urlNoite: `${baseTexturas}/ceu-noite.webp`,
    crepTopo: 0x060f1d,
    crepHorizonte: 0x162f4a,
    noiteTopo: 0x040b14,
    noiteHorizonte: 0x102940,
    elevacaoMin: -0.05,
    elevacaoAmplitude: 0.86,
    azimuteAmplitude: 1.95,
    brilhoCrepusculo: 1.02,
    brilhoNoite: 1.06,
    carregador,
    solicitarRender,
  });
  scene.add(ceuMesh);

  const { pontos: estrelas, material: matEstrelas } = criarCampoEstrelas({
    nome: "terraco-estrelas",
    semente: 20261207,
    quantidade: 260,
    raio: 52,
    yMin: 2.2,
    yMax: 42,
    opacidadeCrepusculo: 0.72,
    opacidadeNoite: 0.92,
  });
  scene.add(estrelas);

  const { mesh: lua, material: matLua } = criarLuaCrescente();
  scene.add(lua);

  const luzes = criarLuzesBase(scene, {
    luzCeuCrepusculo: new THREE.Color(0x3b5f8c),
    luzCeuNoite: new THREE.Color(0x28476e),
    chaoLuz: 0x1b2029,
    solCrepusculo: new THREE.Color(0xa6c8ee),
    solNoite: new THREE.Color(0x94beee),
    intensidadeCeuCrepusculo: 0.78,
    intensidadeCeuNoite: 0.65,
    intensidadeSolCrepusculo: 1.35,
    intensidadeSolNoite: 1.15,
    posicaoSol: [4.6, 7.6, 4.8],
    envIntensidadeCrepusculo: 0.36,
    envIntensidadeNoite: 0.28,
  });

  const { matLampadas } = criarArquiteturaTerraco(scene, carregador, solicitarRender);
  const { matPredios, matJanelas } = criarHorizonteUrbano(scene);

  // Luz ambiente aconchegante das luzinhas Edison do varal (sem sombra extra)
  const luzVaral = new THREE.PointLight(0xffb96b, 1.35, 11.5, 1.6);
  luzVaral.name = "terraco-luz-varal";
  luzVaral.position.set(0, 2.35, -2.55);
  scene.add(luzVaral);

  // Props decorativos ambientais (vaso de oliveira + vaso de lavanda nos cantos traseiros)
  const ambiente = modoLeve
    ? null
    : carregarPropsAmbiente(
        scene,
        carregador,
        [
          {
            id: "vaso-oliveira",
            url: "/assets/cenarios/terraco/modelos/vaso-oliveira.glb",
            pos: [-4.15, 0, -2.42],
            escala: 1.75,
            rotacaoY: 0.45,
            raioSombra: 0.68,
          },
          {
            id: "vaso-lavanda",
            url: "/assets/cenarios/terraco/modelos/vaso-lavanda.glb",
            pos: [4.12, 0, -2.42],
            escala: 1.18,
            rotacaoY: -0.55,
            raioSombra: 0.52,
          },
        ],
        solicitarRender,
      );

  // Luzes de abertura e lanterna pré-alocadas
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
    6.4,
    0.48,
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

  // 4 meteoros determinísticos HDR em 1 InstancedMesh (1 draw call)
  const texRastro = criarTexturaRastro();
  const matMeteoros = new THREE.MeshBasicMaterial({
    map: texRastro,
    color: new THREE.Color(1.9, 1.78, 1.5),
    transparent: true,
    opacity: 0.94,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide,
    toneMapped: false,
  });
  const meteoros = new THREE.InstancedMesh(new THREE.PlaneGeometry(1, 0.11), matMeteoros, 4);
  meteoros.name = "terraco-meteoros";
  meteoros.visible = false;
  meteoros.frustumCulled = false;
  scene.add(meteoros);

  const gerenciadorProps = criarGerenciadorProps(scene, cenario, carregador, solicitarRender);

  const corPredioCrep = new THREE.Color(0x0f1d2e);
  const corPredioNoite = new THREE.Color(0x0b1623);
  const corFogCrep = new THREE.Color(0x0b1726);
  const corFogNoite = new THREE.Color(0x060e19);

  const transicao = criarTransicaoMomento((t) => {
    fundoAtual.copy(corFundoCrep).lerp(corFundoNoite, t);
    neblina.color.copy(corFogCrep).lerp(corFogNoite, t);
    neblina.density = 0.013 + 0.004 * t;
    definirUniform(matCeu, "uMistura", t);
    definirUniform(matEstrelas, "uMistura", t);
    definirUniform(matLua, "uMistura", t);
    definirUniform(matJanelas, "uMistura", t);
    matPredios.color.copy(corPredioCrep).lerp(corPredioNoite, t);
    matLampadas.emissiveIntensity = 2.25 + 0.95 * t;
    luzVaral.intensity = 1.95 + 1.0 * t;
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
    const tremor = movimentoReduzido ? 0 : Math.sin(tEfetivo * 7.4) * 1.8 + Math.cos(tEfetivo * 11.1) * 0.9;
    chamaLanterna.atualizar(posLanterna, lanternaAcesa, 10 + tremor, 0.52 + tremor * 0.02, 0.36);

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
      ambiente?.destruir();
      gerenciadorProps.destruir();
      disposeObjeto3D(scene);
    },
  };
}
