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
const PRIMEIRA_ONDA_S = 3.0;
const INTERVALO_ONDA_S = 5.4;
const DURACAO_ONDA_S = 2.6;
const MAX_ONDAS_SEQUENCIA = 8;

function criarAreiaModelada(carregador: CarregadorModelos, solicitarRender: () => void): THREE.Mesh {
  const baseTexturas = "/assets/cenarios/praia/texturas";
  const geometria = new THREE.PlaneGeometry(44, 22, 64, 36);
  geometria.rotateX(-Math.PI / 2);

  const pos = geometria.getAttribute("position") as THREE.BufferAttribute;
  const cores = new Float32Array(pos.count * 3);
  const corSeca = new THREE.Color(0xebd4b2);
  const corDuna = new THREE.Color(0xf5dfbe);
  const corMolhada = new THREE.Color(0x7c624a);
  const corTmp = new THREE.Color();

  for (let i = 0; i < pos.count; i++) {
    const x = pos.getX(i);
    const z = pos.getZ(i);
    // Declive suave em direção ao mar (z < -2.2) descendo abaixo do nível da água (y = -0.20)
    const decliveMar = z < -2.2 ? -Math.min(0.68, ((-2.2 - z) / 5.2) * 0.68) : 0;
    const dunaLateral = z > 1.8 || Math.abs(x) > 4.2 ? Math.sin(x * 0.38 + 0.5) * 0.08 + 0.06 : 0;
    const ondulacao =
      Math.sin(x * 0.35 + 0.4) * Math.cos(z * 0.45) * 0.045 + Math.sin(x * 0.9 - z * 0.7) * 0.018 + dunaLateral;
    // Planalto de jogo plano perto de y = 0 para todos os props assentarem firmes
    const pesoPlanalto = Math.exp(-((x * x) / 22 + (z * z) / 8.0));
    const altura = decliveMar + ondulacao * (1 - pesoPlanalto * 0.88);
    pos.setY(i, altura);

    const fatorMolhado = THREE.MathUtils.clamp((-2.15 - z) / 3.2, 0, 1);
    const fatorDuna = THREE.MathUtils.clamp(ondulacao * 6.5 + 0.5, 0, 1);
    corTmp
      .copy(corSeca)
      .lerp(corDuna, fatorDuna * 0.4)
      .lerp(corMolhada, fatorMolhado);
    cores[i * 3] = corTmp.r;
    cores[i * 3 + 1] = corTmp.g;
    cores[i * 3 + 2] = corTmp.b;
  }

  geometria.setAttribute("color", new THREE.BufferAttribute(cores, 3));
  geometria.computeVertexNormals();

  const material = new THREE.MeshStandardMaterial({
    vertexColors: true,
    roughness: 0.9,
    metalness: 0.03,
    normalScale: new THREE.Vector2(1.05, 1.05),
  });
  // Reduz rugosidade automaticamente na faixa molhada da maré para refletir pôr do sol e fogueira
  material.onBeforeCompile = (shader) => {
    shader.vertexShader = shader.vertexShader
      .replace("#include <common>", "#include <common>\nvarying float vZMundoAreia;")
      .replace(
        "#include <worldpos_vertex>",
        "#include <worldpos_vertex>\nvZMundoAreia = (modelMatrix * vec4(transformed, 1.0)).z;",
      );
    shader.fragmentShader = shader.fragmentShader
      .replace("#include <common>", "#include <common>\nvarying float vZMundoAreia;")
      .replace(
        "#include <roughnessmap_fragment>",
        "#include <roughnessmap_fragment>\nfloat pesoMolhado = clamp((-1.0 - vZMundoAreia) / 2.6, 0.0, 1.0);\nroughnessFactor = mix(roughnessFactor, 0.16, pesoMolhado * 0.85);",
      );
  };

  const areia = new THREE.Mesh(geometria, material);
  areia.name = "praia-areia";
  areia.position.set(0, 0, 1.8);
  areia.receiveShadow = true;

  const carregar = (sufixo: string, srgb: boolean) =>
    carregador.carregarTextura?.(`${baseTexturas}/${sufixo}`, { srgb, wrap: true, repeat: [8.0, 4.6] }) ??
    Promise.resolve(null);
  void Promise.all([
    carregar("areia.webp", true),
    carregar("areia-normal.webp", false),
    carregar("areia-roughness.webp", false),
  ]).then(([albedo, normal, roughness]) => {
    if (!albedo && !normal && !roughness) return;
    if (albedo) material.map = albedo;
    if (normal) material.normalMap = normal;
    if (roughness) material.roughnessMap = roughness;
    material.needsUpdate = true;
    solicitarRender();
  });

  return areia;
}

function criarDeckCosteiro(carregador: CarregadorModelos, solicitarRender: () => void): THREE.Mesh {
  const baseTexturas = "/assets/cenarios/praia/texturas";
  const partes: THREE.BufferGeometry[] = [];
  const anexar = (w: number, h: number, d: number, x: number, y: number, z: number) => {
    const g = new THREE.BoxGeometry(w, h, d);
    g.translate(x, y, z);
    partes.push(g);
  };

  // Passarela baixa rústica de tábuas na borda traseira (atrás da área dos props, sem cobrir L2/R2)
  for (let i = 0; i < 12; i++) {
    const x = -4.12 + i * 0.75;
    anexar(0.69, 0.055, 1.18, x, 0.015, 3.05);
  }
  // Vigas laterais de sustentação e longarina frontal chanfrada
  anexar(9.1, 0.065, 0.14, 0, -0.015, 2.52);
  anexar(9.1, 0.065, 0.14, 0, -0.015, 3.55);
  // Mourões baixos quadrados chanfrados com capitel + corda catenária decorativa nas bordas externas
  for (const mx of [-4.2, -2.55, 2.55, 4.2]) {
    anexar(0.11, 0.44, 0.11, mx, 0.21, 2.52);
    anexar(0.145, 0.04, 0.145, mx, 0.44, 2.52);
  }
  const cordaEsq = new THREE.CatmullRomCurve3([
    new THREE.Vector3(-4.2, 0.36, 2.52),
    new THREE.Vector3(-3.38, 0.25, 2.52),
    new THREE.Vector3(-2.55, 0.36, 2.52),
  ]);
  const cordaDir = new THREE.CatmullRomCurve3([
    new THREE.Vector3(2.55, 0.36, 2.52),
    new THREE.Vector3(3.38, 0.25, 2.52),
    new THREE.Vector3(4.2, 0.36, 2.52),
  ]);
  partes.push(new THREE.TubeGeometry(cordaEsq, 14, 0.016, 5, false));
  partes.push(new THREE.TubeGeometry(cordaDir, 14, 0.016, 5, false));

  const geo = mergeGeometries(partes, false);
  for (const g of partes) g.dispose();

  const mat = new THREE.MeshStandardMaterial({
    color: 0x8e7158,
    roughness: 0.88,
    metalness: 0.03,
    normalScale: new THREE.Vector2(0.95, 0.95),
  });
  const deck = new THREE.Mesh(geo, mat);
  deck.name = "praia-deck";
  deck.castShadow = true;
  deck.receiveShadow = true;

  const carregar = (sufixo: string, srgb: boolean) =>
    carregador.carregarTextura?.(`${baseTexturas}/${sufixo}`, { srgb, wrap: true, repeat: [3.2, 1.4] }) ??
    Promise.resolve(null);
  void Promise.all([
    carregar("deck.webp", true),
    carregar("deck-normal.webp", false),
    carregar("deck-roughness.webp", false),
  ]).then(([albedo, normal, roughness]) => {
    if (!albedo && !normal && !roughness) return;
    if (albedo) {
      mat.map = albedo;
      mat.color.setHex(0xb89b80);
    }
    if (normal) mat.normalMap = normal;
    if (roughness) mat.roughnessMap = roughness;
    mat.needsUpdate = true;
    solicitarRender();
  });

  return deck;
}

function criarVegetacaoDuna(scene: THREE.Scene): { mat: THREE.MeshStandardMaterial } {
  const rand = criarSemeador(77123);
  const geo = new THREE.PlaneGeometry(0.055, 0.46, 1, 4);
  geo.translate(0, 0.23, 0);
  const pos = geo.getAttribute("position") as THREE.BufferAttribute;
  for (let i = 0; i < pos.count; i++) {
    const y = pos.getY(i);
    const t = y / 0.46;
    pos.setX(i, pos.getX(i) * (1 - t * 0.85));
    pos.setZ(i, t * t * 0.14);
  }
  geo.computeVertexNormals();

  const mat = new THREE.MeshStandardMaterial({
    color: 0x5c6e42,
    roughness: 0.78,
    metalness: 0.02,
    side: THREE.DoubleSide,
  });

  // Tufos naturais apenas nas margens externas de areia seca (fora da água e fora dos 6 lugares)
  const centrosTufo: Array<[number, number, number]> = [
    [-4.85, 0.01, -0.35],
    [-4.55, 0.01, 0.45],
    [-4.35, 0.02, 1.45],
    [-3.95, 0.02, 2.05],
    [4.15, 0.01, 0.45],
    [4.45, 0.02, 1.25],
    [4.75, 0.01, -0.25],
    [3.85, 0.02, 2.15],
  ];

  const laminasPorTufo = 9;
  const total = centrosTufo.length * laminasPorTufo;
  const vegetacao = new THREE.InstancedMesh(geo, mat, total);
  vegetacao.name = "praia-vegetacao";
  vegetacao.castShadow = true;

  const dummy = new THREE.Object3D();
  let idx = 0;
  for (const [cx, cy, cz] of centrosTufo) {
    for (let k = 0; k < laminasPorTufo; k++) {
      const ang = rand() * Math.PI * 2;
      const r = rand() * 0.24;
      dummy.position.set(cx + Math.cos(ang) * r, cy, cz + Math.sin(ang) * r);
      dummy.rotation.set((rand() - 0.5) * 0.28, rand() * Math.PI * 2, (rand() - 0.5) * 0.26);
      const esc = 0.75 + rand() * 0.65;
      dummy.scale.set(esc, esc, esc);
      dummy.updateMatrix();
      vegetacao.setMatrixAt(idx, dummy.matrix);
      idx += 1;
    }
  }
  vegetacao.instanceMatrix.needsUpdate = true;
  scene.add(vegetacao);

  return { mat };
}

function criarIlhotasHorizonte(scene: THREE.Scene): { mat: THREE.MeshStandardMaterial } {
  const rand = criarSemeador(50501);
  const cones: THREE.BufferGeometry[] = [];
  const specs: Array<[number, number, number, number]> = [
    [-19.5, -2.1, -33.0, 3.8],
    [-15.8, -2.3, -31.5, 2.4],
    [18.2, -2.2, -32.5, 3.3],
    [22.0, -2.0, -34.0, 4.1],
  ];
  for (const [x, y, z, raio] of specs) {
    const g = new THREE.ConeGeometry(raio, raio * (0.48 + rand() * 0.18), 9);
    g.scale(1.65, 1, 0.85);
    g.translate(x, y + raio * 0.2, z);
    cones.push(g);
  }
  const geo = mergeGeometries(cones, false);
  for (const c of cones) c.dispose();
  const mat = new THREE.MeshStandardMaterial({
    color: 0x3a2f4a,
    roughness: 0.96,
    metalness: 0.02,
  });
  const ilhotas = new THREE.Mesh(geo, mat);
  ilhotas.name = "praia-ilhotas";
  scene.add(ilhotas);
  return { mat };
}

function criarOceanoShader(
  carregador: CarregadorModelos,
  solicitarRender: () => void,
): { mesh: THREE.Mesh; material: THREE.ShaderMaterial } {
  const texVazia = new THREE.DataTexture(new Uint8Array([128, 128, 255, 255]), 1, 1);
  texVazia.needsUpdate = true;

  const geometria = new THREE.PlaneGeometry(82, 42, 96, 48);
  geometria.rotateX(-Math.PI / 2);

  const material = new THREE.ShaderMaterial({
    uniforms: {
      uTempo: { value: 0 },
      uMistura: { value: 0 },
      uOndaProgresso: { value: 0 },
      uLadoOnda: { value: 0 },
      uAguaNormal: { value: texVazia },
      uTemNormal: { value: 0 },
    },
    vertexShader: /* glsl */ `
      uniform float uTempo;
      uniform float uOndaProgresso;
      uniform float uLadoOnda;
      varying vec2 vUv;
      varying vec3 vMundo;
      varying float vAlturaOnda;

      void main() {
        vUv = uv;
        vec3 p = position;
        // 3 swells direcionais cruzados para diferenciar cristas iluminadas e cavados escuros
        float onda1 = sin(p.x * 0.36 + p.z * 0.22 + uTempo * 1.15) * 0.055;
        float onda2 = sin(p.x * -0.58 + p.z * 0.74 - uTempo * 0.92) * 0.032;
        float onda3 = cos(p.x * 1.18 + p.z * 1.45 + uTempo * 1.40) * 0.014;
        float ladoMatch = smoothstep(-0.2, 0.8, p.x * uLadoOnda * 0.14);
        float zCostaLocal = mix(12.5, 18.9, clamp(uOndaProgresso, 0.0, 1.0));
        float crista = sin(clamp(uOndaProgresso, 0.0, 1.0) * 3.14159265) * ladoMatch * exp(-abs(p.z - zCostaLocal) * 0.55) * 0.15;
        float somaOndas = onda1 + onda2 + onda3 + crista;
        p.y += somaOndas;
        vAlturaOnda = somaOndas;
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
      uniform sampler2D uAguaNormal;
      uniform float uTemNormal;
      varying vec2 vUv;
      varying vec3 vMundo;
      varying float vAlturaOnda;

      float hash21(vec2 p) {
        p = fract(p * vec2(123.34, 456.21));
        p += dot(p, p + 45.32);
        return fract(p.x * p.y);
      }

      float ruido2D(vec2 p) {
        vec2 i = floor(p);
        vec2 f = fract(p);
        vec2 u = f * f * (3.0 - 2.0 * f);
        float a = hash21(i);
        float b = hash21(i + vec2(1.0, 0.0));
        float c = hash21(i + vec2(0.0, 1.0));
        float d = hash21(i + vec2(1.0, 1.0));
        return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
      }

      float fbm(vec2 p) {
        float soma = 0.0;
        float amp = 0.52;
        for (int i = 0; i < 3; i++) {
          soma += amp * ruido2D(p);
          p = p * 2.04 + vec2(11.3, 7.1);
          amp *= 0.48;
        }
        return soma;
      }

      void main() {
        // Paleta oceânica profunda e escura em espaço linear HDR
        vec3 fundoCrep = vec3(0.004, 0.013, 0.034);
        vec3 rasoCrep = vec3(0.011, 0.028, 0.056);
        vec3 fundoNoite = vec3(0.0025, 0.008, 0.024);
        vec3 rasoNoite = vec3(0.008, 0.020, 0.045);

        float distCosta = clamp((-2.0 - vMundo.z) / 30.0, 0.0, 1.0);
        float pertoDaBeira = 1.0 - smoothstep(0.0, 0.68, distCosta);
        float fatorDist = clamp((-vMundo.z - 2.0) / 36.0, 0.0, 1.0);
        vec3 corAgua = mix(mix(fundoCrep, rasoCrep, pertoDaBeira), mix(fundoNoite, rasoNoite, pertoDaBeira), uMistura);

        float dwx = cos(vMundo.x * 0.9 + vMundo.z * 1.3 + uTempo * 0.9) * 0.10 + cos(vMundo.x * 2.3 - uTempo * 1.1) * 0.06;
        float dwz = sin(vMundo.x * -1.35 + vMundo.z * 2.1 - uTempo * 0.7) * 0.09;
        vec3 nAnalitica = normalize(vec3(dwx, 1.0, dwz) + vec3(0.0, 1e-4, 0.0));
        vec3 N = nAnalitica;
        if (uTemNormal > 0.5) {
          // Normal perturbada em 3 escalas (swell longo, marola média, detalhe fino) com anti-aliasing distante
          vec2 uv1 = vMundo.xz * vec2(0.068, 0.082) + vec2(uTempo * 0.015, -uTempo * 0.022);
          vec2 uv2 = vMundo.xz * vec2(0.185, 0.215) + vec2(-uTempo * 0.024, uTempo * 0.019);
          vec2 uv3 = vMundo.xz * vec2(0.46, 0.42) + vec2(uTempo * 0.032, uTempo * 0.028);
          vec3 m1 = texture2D(uAguaNormal, uv1).xyz * 2.0 - 1.0;
          vec3 m2 = texture2D(uAguaNormal, uv2).xyz * 2.0 - 1.0;
          vec3 m3 = texture2D(uAguaNormal, uv3).xyz * 2.0 - 1.0;
          float pesoMicro = mix(0.42, 0.08, fatorDist);
          vec3 nComb = m1 * 0.55 + m2 * 0.45 + m3 * pesoMicro;
          float forcaN = mix(0.95, 0.55, fatorDist);
          vec3 nTex = normalize(vec3(nComb.x * forcaN, 1.0, nComb.y * forcaN) + vec3(0.0, 1e-4, 0.0));
          N = normalize(mix(nAnalitica, nTex, uTemNormal) + vec3(0.0, 1e-4, 0.0));
        }

        // Escurecimento realista nos cavados entre ondas + sutil translucidez nas cristas rasas
        float vale = smoothstep(-0.08, 0.09, vAlturaOnda + N.z * 0.16);
        corAgua *= mix(0.48, 1.0, vale);
        float sssCrista = pertoDaBeira * max(0.0, vAlturaOnda * 9.5) * (1.0 - uMistura * 0.65);
        corAgua += vec3(0.025, 0.075, 0.068) * sssCrista;

        // Fresnel físico (Schlick NaN-safe, F0 = 0.02) refletindo o céu vermelho/dourado nas facetas das ondas
        vec3 V = normalize(cameraPosition - vMundo + vec3(1e-5));
        float ndv = clamp(dot(N, V), 0.0, 1.0);
        float fresnel = 0.02 + 0.98 * pow(max(0.0001, 1.0 - ndv), 5.0);
        vec3 R = reflect(-V, N);
        float altReflexo = clamp(R.y, 0.0, 1.0);

        vec3 reflCrep = mix(vec3(0.56, 0.14, 0.14), vec3(0.025, 0.032, 0.095), smoothstep(0.0, 0.55, altReflexo));
        vec3 reflNoite = mix(vec3(0.44, 0.10, 0.12), vec3(0.018, 0.025, 0.08), smoothstep(0.0, 0.55, altReflexo));
        vec3 base = mix(corAgua, mix(reflCrep, reflNoite, uMistura), clamp(fresnel * 0.78, 0.0, 0.85));

        // Brilho solar / pós-pôr-do-sol quebrado em facetas pelas ondas (sem coluna branca artificial)
        vec3 Lsol = normalize(vec3(-0.27, 0.11, -1.0));
        vec3 Hsol = normalize(Lsol + V + vec3(1e-5));
        float ndh = max(0.0, dot(N, Hsol));
        float centelha = pow(max(0.0001, ndh), 300.0);
        float reflexoOnda = pow(max(0.0001, ndh), 38.0);
        vec3 dirVisaoXZ = normalize(vec3(vMundo.x - cameraPosition.x, 0.0, vMundo.z - cameraPosition.z) + vec3(1e-5));
        float dirPoente = smoothstep(0.35, 0.98, dot(dirVisaoXZ, normalize(vec3(-0.27, 0.0, -1.0))));
        vec3 corGlint = mix(vec3(1.25, 0.36, 0.22), vec3(0.88, 0.26, 0.20), uMistura);
        base += corGlint * dirPoente * (centelha * 1.15 + reflexoOnda * mix(0.20, 0.15, uMistura));

        // Espuma orgânica multi-oitava (FBM 2D) na arrebentação junto à areia
        bool pertoEspuma = vMundo.z > -5.5;
        bool ondaAtiva = abs(uLadoOnda) > 0.5 && uOndaProgresso > 0.001 && vMundo.z > -11.5;
        float n2 = 0.0;
        if (pertoEspuma || ondaAtiva) {
          n2 = fbm(vMundo.xz * vec2(2.6, 3.2) - vec2(uTempo * 0.22, uTempo * 0.15));
        }
        if (pertoEspuma) {
          float n1 = fbm(vMundo.xz * vec2(0.85, 1.35) + vec2(uTempo * 0.12, -uTempo * 0.18));
          float vaiVem = sin(uTempo * 1.15) * 0.11;
          float linhaMare = -2.02 + vaiVem + (n1 - 0.5) * 0.42;
          float distMare = abs(vMundo.z - linhaMare);
          float espumaFrente = exp(-pow(distMare * 7.5, 2.0)) * smoothstep(0.28, 0.72, n2);
          float distRecuo = abs(vMundo.z - (linhaMare - 1.35));
          float espumaRecuo = exp(-pow(distRecuo * 5.8, 2.0)) * smoothstep(0.42, 0.80, n2) * 0.34;
          vec3 corEspuma = mix(vec3(0.38, 0.32, 0.42), vec3(0.25, 0.26, 0.38), uMistura);
          base = mix(base, corEspuma, clamp(espumaFrente * 0.82 + espumaRecuo, 0.0, 0.84));
        }

        // Onda periódica orgânica no lado da cadeira (revelação)
        if (ondaAtiva) {
          float mascaraLado = smoothstep(0.0, 4.5, vMundo.x * uLadoOnda);
          float frenteZ = mix(-8.5, -2.05, uOndaProgresso);
          float faixa = exp(-pow(abs(vMundo.z - frenteZ) * 2.1, 2.0));
          float pulso = sin(clamp(uOndaProgresso, 0.0, 1.0) * 3.14159265);
          float rendaOnda = smoothstep(0.28, 0.76, n2);
          vec3 luzOnda = mix(vec3(0.55, 0.78, 0.98), vec3(0.75, 0.88, 1.0), rendaOnda);
          base += luzOnda * faixa * mascaraLado * pulso * (0.35 + 0.55 * rendaOnda);
        }

        // Fusão limpa apenas nos últimos 6% junto ao horizonte mantendo o mar escuro
        vec3 corHorizonteCeu = mix(vec3(0.22, 0.065, 0.105), vec3(0.14, 0.045, 0.095), uMistura);
        float neblinaHorizonte = smoothstep(0.0, 0.065, 1.0 - vUv.y);
        base = mix(corHorizonteCeu, base, neblinaHorizonte);

        gl_FragColor = vec4(base, 1.0);
      }
    `,
  });

  const mar = new THREE.Mesh(geometria, material);
  mar.name = "praia-mar";
  mar.position.set(0, -0.2, -21.0);

  void carregador
    .carregarTextura?.("/assets/cenarios/praia/texturas/agua-normal.webp", {
      srgb: false,
      wrap: true,
      repeat: [1, 1],
    })
    .then((tex) => {
      if (!tex) return;
      if (material.uniforms.uAguaNormal) material.uniforms.uAguaNormal.value = tex;
      if (material.uniforms.uTemNormal) material.uniforms.uTemNormal.value = 1;
      solicitarRender();
    });

  return { mesh: mar, material };
}

function criarHaloSolar(): { mesh: THREE.Mesh; material: THREE.ShaderMaterial } {
  const material = new THREE.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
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
        float brilho = exp(-d * 2.8) * 0.65 + smoothstep(0.32, 0.0, d) * 0.55;
        vec3 cor = mix(vec3(1.15, 0.28, 0.18), vec3(0.95, 0.22, 0.16), uMistura);
        float visibilidade = mix(0.24, 0.05, smoothstep(0.10, 0.85, uMistura));
        gl_FragColor = vec4(cor * brilho * visibilidade, brilho * visibilidade);
      }
    `,
  });

  const sol = new THREE.Mesh(new THREE.PlaneGeometry(13.0, 9.0), material);
  sol.name = "praia-sol";
  sol.position.set(-10.5, 4.1, -43);
  return { mesh: sol, material };
}

function criarChamaVolumetrica(): { mesh: THREE.Mesh; material: THREE.ShaderMaterial } {
  const material = new THREE.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide,
    uniforms: {
      uTempo: { value: 0 },
      uIntensidade: { value: 0 },
    },
    vertexShader: /* glsl */ `
      uniform float uTempo;
      varying vec2 vUv;
      void main() {
        vUv = uv;
        vec3 p = position;
        float altura = clamp(uv.y, 0.0, 1.0);
        p.x += sin(uTempo * 7.2 + altura * 5.0) * 0.045 * altura;
        p.z += cos(uTempo * 6.1 + altura * 4.5) * 0.035 * altura;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(p, 1.0);
      }
    `,
    fragmentShader: /* glsl */ `
      uniform float uTempo;
      uniform float uIntensidade;
      varying vec2 vUv;

      void main() {
        float h = clamp(vUv.y, 0.0, 1.0);
        float ruido = sin(vUv.x * 18.0 + uTempo * 8.0) * cos(h * 11.0 - uTempo * 10.5) * 0.5 + 0.5;
        float forma = (1.0 - smoothstep(0.25, 1.0, h)) * smoothstep(0.0, 0.18, h);
        float lingua = clamp(forma * (0.65 + 0.55 * ruido), 0.0, 1.0);
        vec3 cor = mix(vec3(1.75, 0.88, 0.24), vec3(1.35, 0.28, 0.04), h);
        gl_FragColor = vec4(cor, lingua * uIntensidade);
      }
    `,
  });
  const mesh = new THREE.Mesh(new THREE.ConeGeometry(0.19, 0.52, 12, 8, true), material);
  mesh.name = "praia-chama-volumetrica";
  mesh.visible = false;
  return { mesh, material };
}

/** Cena 3D completa da Praia (céu 4K, areia 2K PBR molhada, deck, oceano Fresnel+normal 2K, palmeira, fogueira HDR e ondas). */
export function criarCenaPraia(
  scene: THREE.Scene,
  cenario: CenarioFront,
  carregador: CarregadorModelos,
  solicitarRender: () => void,
  aoEventoPeriodico: () => void,
  modoLeve = false,
): Cena3DInterna {
  const corFundoCrep = new THREE.Color(0x1a122b);
  const corFundoNoite = new THREE.Color(0x110e24);
  const fundoAtual = corFundoCrep.clone();
  scene.background = fundoAtual;

  const neblina = new THREE.FogExp2(0x261a38, 0.0085);
  scene.fog = neblina;

  const baseTexturas = "/assets/cenarios/praia/texturas";
  const { mesh: ceuMesh, material: matCeu } = criarSkydomeTexturizado({
    nome: "praia-ceu",
    urlCrepusculo: `${baseTexturas}/ceu-noite.webp`,
    urlNoite: `${baseTexturas}/ceu-noite.webp`,
    crepTopo: 0x110f2c,
    crepHorizonte: 0x692c4c,
    noiteTopo: 0x0b0b22,
    noiteHorizonte: 0x4b2a54,
    elevacaoMin: -0.04,
    elevacaoAmplitude: 0.84,
    azimuteAmplitude: 1.95,
    brilhoCrepusculo: 1.07,
    brilhoNoite: 1.05,
    carregador,
    solicitarRender,
  });
  scene.add(ceuMesh);

  const { mesh: sol, material: matSol } = criarHaloSolar();
  scene.add(sol);

  const { pontos: estrelas, material: matEstrelas } = criarCampoEstrelas({
    nome: "praia-estrelas",
    semente: 20261208,
    quantidade: 210,
    raio: 52,
    yMin: 3.8,
    yMax: 42,
    opacidadeCrepusculo: 0.54,
    opacidadeNoite: 0.85,
    cor: 0xf7efe4,
  });
  scene.add(estrelas);

  const luzes = criarLuzesBase(scene, {
    luzCeuCrepusculo: new THREE.Color(0x6b4b7e),
    luzCeuNoite: new THREE.Color(0x4b3f7a),
    chaoLuz: 0x5c4332,
    solCrepusculo: new THREE.Color(0xd9847c),
    solNoite: new THREE.Color(0xa288ce),
    intensidadeCeuCrepusculo: 0.72,
    intensidadeCeuNoite: 0.56,
    intensidadeSolCrepusculo: 1.18,
    intensidadeSolNoite: 0.88,
    posicaoSol: [-4.2, 5.6, 4.2],
    envIntensidadeCrepusculo: 0.34,
    envIntensidadeNoite: 0.26,
  });

  scene.add(criarAreiaModelada(carregador, solicitarRender));
  scene.add(criarDeckCosteiro(carregador, solicitarRender));
  const { mat: matVegetacao } = criarVegetacaoDuna(scene);
  const { mat: matIlhotas } = criarIlhotasHorizonte(scene);

  const { mesh: marMesh, material: matMar } = criarOceanoShader(carregador, solicitarRender);
  scene.add(marMesh);

  // Props ambientais 3D hero fora dos 6 lugares de jogo
  let palmeiraObj: THREE.Object3D | null = null;
  const ambiente = modoLeve
    ? null
    : carregarPropsAmbiente(
        scene,
        carregador,
        [
          {
            id: "palmeira",
            url: "/assets/cenarios/praia/modelos/palmeira.glb",
            pos: [-4.65, -0.18, -0.68],
            escala: 3.35,
            rotacaoY: 0.52,
          },
          {
            id: "rocha",
            url: "/assets/cenarios/praia/modelos/rocha.glb",
            pos: [4.55, -0.34, -2.55],
            escala: 1.95,
            rotacaoY: -0.78,
          },
          {
            id: "tronco",
            url: "/assets/cenarios/praia/modelos/tronco.glb",
            pos: [3.95, -0.04, 0.92],
            escala: 1.45,
            rotacaoY: -0.62,
          },
        ],
        solicitarRender,
        (id, objeto) => {
          if (id === "palmeira") {
            palmeiraObj = objeto;
          }
        },
      );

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
    8.2,
    0.72,
  );
  const chamaTocha = criarPontoDeChama(
    scene,
    "praia-luz-tocha",
    "praia-chama-tocha",
    texHaloQuente,
    0xffa952,
    6.0,
    0.48,
  );
  const { mesh: chamaVolumetrica, material: matChamaVol } = criarChamaVolumetrica();
  scene.add(chamaVolumetrica);

  const { pontos: brasas, material: matBrasas } = criarParticulasSubindo({
    nome: "praia-brasas",
    semente: 5519,
    quantidade: 28,
    corBase: 0xffc04d,
    corTopo: 0xff5a26,
    alturaMax: 1.45,
    raioBase: 0.22,
    velocidade: 0.52,
    tamanho: 11.0,
    aditivo: true,
  });
  scene.add(brasas);

  const gerenciadorProps = criarGerenciadorProps(scene, cenario, carregador, solicitarRender);

  const corFogCrep = new THREE.Color(0x261a38);
  const corFogNoite = new THREE.Color(0x16142e);
  const corIlhotaCrep = new THREE.Color(0x1a1330);
  const corIlhotaNoite = new THREE.Color(0x121028);
  const corVegCrep = new THREE.Color(0x334030);
  const corVegNoite = new THREE.Color(0x28362a);

  const transicao = criarTransicaoMomento((t) => {
    fundoAtual.copy(corFundoCrep).lerp(corFundoNoite, t);
    neblina.color.copy(corFogCrep).lerp(corFogNoite, t);
    neblina.density = 0.0085 + 0.004 * t;
    matIlhotas.color.copy(corIlhotaCrep).lerp(corIlhotaNoite, t);
    matVegetacao.color.copy(corVegCrep).lerp(corVegNoite, t);
    definirUniform(matCeu, "uMistura", t);
    definirUniform(matSol, "uMistura", t);
    sol.position.y = 4.1 - t * 2.8;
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

    if (palmeiraObj) {
      palmeiraObj.rotation.z = movimentoReduzido ? 0 : Math.sin(tEfetivo * 0.85) * 0.022;
    }

    // Abertura acender-junto: duas tochas em L2 e R2
    const mostrarAberturaA = props.aberturaAcesa || (props.aberturaAtiva && props.aberturaTocadaA);
    const mostrarAberturaB = props.aberturaAcesa || (props.aberturaAtiva && props.aberturaTocadaB);
    const pulsoA = props.aberturaAcesa ? 14 : 6 + (movimentoReduzido ? 0 : Math.sin(tEfetivo * 6.2) * 1.5);
    const pulsoB = props.aberturaAcesa ? 14 : 6 + (movimentoReduzido ? 0 : Math.cos(tEfetivo * 6.2) * 1.5);
    chamaAberturaA.atualizar(props.posAberturaA, mostrarAberturaA, pulsoA, 0.88, 0.56);
    chamaAberturaB.atualizar(props.posAberturaB, mostrarAberturaB, pulsoB, 0.88, 0.56);

    // Fogueira, chama volumétrica HDR e brasas na revelação
    const posFogueira = props.pecasColocadas.get("fogueira");
    const fogueiraAcesa = emNoite && posFogueira !== undefined;
    const tremular = movimentoReduzido ? 0 : Math.sin(tEfetivo * 8.1) * 2.2 + Math.cos(tEfetivo * 12.7) * 1.2;
    chamaFogueira.atualizar(posFogueira, fogueiraAcesa, 13 + tremular, 0.44 + tremular * 0.015, 0.38);
    chamaVolumetrica.visible = fogueiraAcesa;
    brasas.visible = fogueiraAcesa;
    if (emNoite && posFogueira !== undefined) {
      chamaVolumetrica.position.set(posFogueira[0], posFogueira[1] + 0.34, posFogueira[2]);
      definirUniform(matChamaVol, "uTempo", tEfetivo);
      definirUniform(matChamaVol, "uIntensidade", Math.min(1, mistura) * 0.82);

      brasas.position.set(posFogueira[0], posFogueira[1] + 0.25, posFogueira[2]);
      definirUniform(matBrasas, "uTempo", tEfetivo);
      definirUniform(matBrasas, "uIntensidade", Math.min(1, mistura) * 0.9);
    }

    // Tocha colocada
    const posTocha = props.pecasColocadas.get("tocha");
    const tochaAcesa = emNoite && posTocha !== undefined;
    chamaTocha.atualizar(posTocha, tochaAcesa, 8.5 + tremular * 0.5, 0.48, 0.92);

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
      ambiente?.destruir();
      gerenciadorProps.destruir();
      disposeObjeto3D(scene);
    },
  };
}
