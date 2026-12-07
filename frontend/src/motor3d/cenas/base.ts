import * as THREE from "three";
import type { CenarioFront } from "../../cenario/tipos";
import type { Momento, Posicao3D } from "../../dominio/dados";
import type { Visao } from "../../dominio/visao";
import { disposeObjeto3D, type CarregadorModelos } from "../recursos";

export interface Cena3DInterna {
  definirMomento(momento: Momento, imediato: boolean): void;
  atualizarVisao(visao: Visao | null): void;
  atualizarLadoEvento(lado: string | null): void;
  atualizar(tempoSegundos: number, deltaSegundos: number, movimentoReduzido?: boolean): boolean;
  destruir(): void;
}

/** Atualiza um uniform numérico de ShaderMaterial com segurança para noUncheckedIndexedAccess. */
export function definirUniform(material: THREE.ShaderMaterial, chave: string, valor: number): void {
  const u = material.uniforms[chave];
  if (u !== undefined) {
    u.value = valor;
  }
}

/** PRNG determinístico Mulberry32 para estrelas, janelas e partículas idênticas entre máquinas. */
export function criarSemeador(semente: number): () => number {
  let estado = semente >>> 0;
  return () => {
    estado = (estado + 0x6d2b79f5) >>> 0;
    let t = Math.imul(estado ^ (estado >>> 15), 1 | estado);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** Textura radial suave em RGBA (DataTexture pura, compatível com jsdom e WebGL2). */
export function criarTexturaHalo(corHex: number, tamanho = 64): THREE.DataTexture {
  const dados = new Uint8Array(tamanho * tamanho * 4);
  const cor = new THREE.Color(corHex);
  const rBase = Math.round(cor.r * 255);
  const gBase = Math.round(cor.g * 255);
  const bBase = Math.round(cor.b * 255);
  const centro = (tamanho - 1) / 2;

  for (let y = 0; y < tamanho; y++) {
    for (let x = 0; x < tamanho; x++) {
      const dx = (x - centro) / centro;
      const dy = (y - centro) / centro;
      const dist = Math.min(1, Math.hypot(dx, dy));
      const alfa = Math.pow(1 - dist, 2.2);
      const idx = (y * tamanho + x) * 4;
      dados[idx] = rBase;
      dados[idx + 1] = gBase;
      dados[idx + 2] = bBase;
      dados[idx + 3] = Math.round(alfa * 255);
    }
  }

  const tex = new THREE.DataTexture(dados, tamanho, tamanho, THREE.RGBAFormat);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.magFilter = THREE.LinearFilter;
  tex.minFilter = THREE.LinearFilter;
  tex.needsUpdate = true;
  return tex;
}

export interface PaletaLuzes {
  luzCeuCrepusculo: THREE.Color;
  luzCeuNoite: THREE.Color;
  chaoLuz: number;
  solCrepusculo: THREE.Color;
  solNoite: THREE.Color;
  intensidadeCeuCrepusculo: number;
  intensidadeCeuNoite: number;
  intensidadeSolCrepusculo: number;
  intensidadeSolNoite: number;
  posicaoSol: Posicao3D;
}

export interface LuzesBase {
  hemisferio: THREE.HemisphereLight;
  direcional: THREE.DirectionalLight;
  aplicarMistura(t: number): void;
}

/** Cria o par padrão de HemisphereLight + DirectionalLight única com sombras. */
export function criarLuzesBase(scene: THREE.Scene, paleta: PaletaLuzes): LuzesBase {
  const hemisferio = new THREE.HemisphereLight(
    paleta.luzCeuCrepusculo.clone(),
    paleta.chaoLuz,
    paleta.intensidadeCeuCrepusculo,
  );
  scene.add(hemisferio);

  const direcional = new THREE.DirectionalLight(paleta.solCrepusculo.clone(), paleta.intensidadeSolCrepusculo);
  direcional.position.set(paleta.posicaoSol[0], paleta.posicaoSol[1], paleta.posicaoSol[2]);
  direcional.castShadow = true;
  direcional.shadow.mapSize.set(1024, 1024);
  direcional.shadow.camera.near = 0.5;
  direcional.shadow.camera.far = 28;
  direcional.shadow.camera.left = -5.5;
  direcional.shadow.camera.right = 5.5;
  direcional.shadow.camera.top = 5.5;
  direcional.shadow.camera.bottom = -5.5;
  direcional.shadow.normalBias = 0.02;
  direcional.shadow.bias = -0.0002;
  scene.add(direcional);

  return {
    hemisferio,
    direcional,
    aplicarMistura(t: number) {
      hemisferio.color.copy(paleta.luzCeuCrepusculo).lerp(paleta.luzCeuNoite, t);
      hemisferio.intensity =
        paleta.intensidadeCeuCrepusculo + (paleta.intensidadeCeuNoite - paleta.intensidadeCeuCrepusculo) * t;
      direcional.color.copy(paleta.solCrepusculo).lerp(paleta.solNoite, t);
      direcional.intensity =
        paleta.intensidadeSolCrepusculo + (paleta.intensidadeSolNoite - paleta.intensidadeSolCrepusculo) * t;
    },
  };
}

export interface EstadoPropsCena {
  pecasColocadas: ReadonlyMap<string, Posicao3D>;
  aberturaAtiva: boolean;
  aberturaAcesa: boolean;
  aberturaTocadaA: boolean;
  aberturaTocadaB: boolean;
  posAberturaA: Posicao3D | null;
  posAberturaB: Posicao3D | null;
}

export interface GerenciadorProps {
  atualizarVisao(visao: Visao | null): void;
  estado(): EstadoPropsCena;
  destruir(): void;
}

/** Carrega e posiciona props `.glb` (com fallback em box) protegendo contra corridas de unmount/visão. */
export function criarGerenciadorProps(
  scene: THREE.Scene,
  cenario: CenarioFront,
  carregador: CarregadorModelos,
  solicitarRender: () => void,
): GerenciadorProps {
  const grupoProps = new THREE.Group();
  grupoProps.name = "grupo-props";
  scene.add(grupoProps);

  let destruido = false;
  let geracaoVisao = 0;
  const instancias = new Map<string, { assinatura: string; objeto: THREE.Object3D }>();
  const pecasColocadas = new Map<string, Posicao3D>();
  let aberturaAtiva = false;
  let aberturaAcesa = false;
  let aberturaTocadaA = false;
  let aberturaTocadaB = false;

  const aberturaCfg = cenario.abertura();
  const posAberturaA = aberturaCfg ? (cenario.geometria.lugares[aberturaCfg.lugares.A]?.pos ?? null) : null;
  const posAberturaB = aberturaCfg ? (cenario.geometria.lugares[aberturaCfg.lugares.B]?.pos ?? null) : null;

  /**
   * Clones vindos de `carregador` compartilham geometry/material/texture com o cache e são
   * liberados uma única vez em `carregador.destruir()`. Só boxes de fallback locais pertencem
   * a este gerenciador e podem ser descartados aqui.
   */
  function removerInstancia(chave: string, obj: THREE.Object3D): void {
    grupoProps.remove(obj);
    if (obj.userData.fallbackLocal === true) {
      disposeObjeto3D(obj);
    }
    instancias.delete(chave);
  }

  function limparProps(): void {
    for (const [chave, { objeto }] of [...instancias.entries()]) {
      removerInstancia(chave, objeto);
    }
  }

  async function montarProp(
    chave: string,
    modeloNome: string,
    lugarId: string,
    escala: number,
    rotacaoY: number,
    assinatura: string,
    geracao: number,
  ): Promise<void> {
    const lugar = cenario.geometria.lugares[lugarId];
    if (!lugar) {
      return;
    }
    const carregado = await carregador.carregar(cenario.urlModelo(modeloNome));
    if (destruido || geracao !== geracaoVisao) {
      return;
    }
    const existente = instancias.get(chave);
    if (existente) {
      if (existente.assinatura === assinatura) {
        return;
      }
      removerInstancia(chave, existente.objeto);
    }
    let objeto: THREE.Object3D;
    if (carregado) {
      objeto = carregado;
    } else {
      objeto = new THREE.Mesh(
        new THREE.BoxGeometry(0.55, 0.7, 0.55),
        new THREE.MeshStandardMaterial({ color: 0xe6c88a, roughness: 0.6 }),
      );
      objeto.userData.fallbackLocal = true;
    }
    objeto.name = `prop-${chave}`;
    objeto.traverse((filho) => {
      if (filho instanceof THREE.Mesh) {
        filho.castShadow = true;
        filho.receiveShadow = true;
      }
    });
    objeto.position.set(lugar.pos[0], lugar.pos[1], lugar.pos[2]);
    objeto.scale.setScalar(escala);
    objeto.rotation.y = rotacaoY;
    instancias.set(chave, { assinatura, objeto });
    grupoProps.add(objeto);
    solicitarRender();
  }

  return {
    atualizarVisao(visao) {
      geracaoVisao += 1;
      const geracao = geracaoVisao;
      pecasColocadas.clear();
      aberturaAtiva = false;
      aberturaAcesa = false;
      aberturaTocadaA = false;
      aberturaTocadaB = false;

      if (visao === null || visao.fase === "AGUARDANDO_PAR") {
        limparProps();
        return;
      }

      interface PropDesejado {
        chave: string;
        modeloNome: string;
        lugarId: string;
        escala: number;
        rotacaoY: number;
        assinatura: string;
      }
      const desejadas = new Map<string, PropDesejado>();
      const registrar = (chave: string, modeloNome: string, lugarId: string, escala: number, rotacaoY: number) => {
        desejadas.set(chave, {
          chave,
          modeloNome,
          lugarId,
          escala,
          rotacaoY,
          assinatura: `${modeloNome}|${lugarId}|${String(escala)}|${String(rotacaoY)}`,
        });
      };

      const estadoAbertura = visao.abertura;
      if (
        aberturaCfg &&
        estadoAbertura &&
        visao.fase === "MONTANDO" &&
        (estadoAbertura.ativa || estadoAbertura.acesa)
      ) {
        aberturaAtiva = estadoAbertura.ativa;
        aberturaAcesa = estadoAbertura.acesa;
        const voceA = visao.voce.assento === "A";
        aberturaTocadaA = voceA ? estadoAbertura.voceTocou : estadoAbertura.outroTocou;
        aberturaTocadaB = voceA ? estadoAbertura.outroTocou : estadoAbertura.voceTocou;
        const propAbertura = cenario.geometria.props[aberturaCfg.modelo];
        const rot = propAbertura?.rotacaoY ?? 0;
        registrar("abertura-A", aberturaCfg.modelo, aberturaCfg.lugares.A, aberturaCfg.escala, rot);
        registrar("abertura-B", aberturaCfg.modelo, aberturaCfg.lugares.B, aberturaCfg.escala, rot);
      }

      for (const p of visao.pecas) {
        if (p.lugar === null) {
          continue;
        }
        const lugar = cenario.geometria.lugares[p.lugar];
        const prop = cenario.geometria.props[p.peca];
        if (!lugar || !prop) {
          continue;
        }
        pecasColocadas.set(p.peca, lugar.pos);
        const rot = prop.rotacaoPorLugar?.[p.lugar] ?? prop.rotacaoY;
        registrar(`peca-${p.peca}`, prop.modelo, p.lugar, prop.escala, rot);
      }

      for (const [chave, atual] of [...instancias.entries()]) {
        const alvo = desejadas.get(chave);
        if (!alvo || alvo.assinatura !== atual.assinatura) {
          removerInstancia(chave, atual.objeto);
        }
      }

      for (const alvo of desejadas.values()) {
        const atual = instancias.get(alvo.chave);
        if (atual && atual.assinatura === alvo.assinatura) {
          continue;
        }
        void montarProp(
          alvo.chave,
          alvo.modeloNome,
          alvo.lugarId,
          alvo.escala,
          alvo.rotacaoY,
          alvo.assinatura,
          geracao,
        );
      }
    },
    estado() {
      return {
        pecasColocadas,
        aberturaAtiva,
        aberturaAcesa,
        aberturaTocadaA,
        aberturaTocadaB,
        posAberturaA,
        posAberturaB,
      };
    },
    destruir() {
      destruido = true;
      limparProps();
    },
  };
}

export interface OpcoesEstrelas {
  nome: string;
  semente: number;
  quantidade: number;
  raio: number;
  yMin: number;
  yMax: number;
  opacidadeCrepusculo: number;
  opacidadeNoite: number;
  cor?: number;
}

/** Cria um campo determinístico de estrelas em `THREE.Points` com brilho cintilante congelável. */
export function criarCampoEstrelas({
  nome,
  semente,
  quantidade,
  raio,
  yMin,
  yMax,
  opacidadeCrepusculo,
  opacidadeNoite,
  cor = 0xf8f3e6,
}: OpcoesEstrelas): { pontos: THREE.Points; material: THREE.ShaderMaterial } {
  const rand = criarSemeador(semente);
  const posicoes = new Float32Array(quantidade * 3);
  const fases = new Float32Array(quantidade);
  const tamanhos = new Float32Array(quantidade);

  for (let i = 0; i < quantidade; i++) {
    const theta = rand() * Math.PI * 2;
    const y = yMin + rand() * (yMax - yMin);
    const rHorizontal = Math.sqrt(Math.max(0.01, raio * raio - y * y));
    posicoes[i * 3] = Math.cos(theta) * rHorizontal;
    posicoes[i * 3 + 1] = y;
    posicoes[i * 3 + 2] = -Math.abs(Math.sin(theta) * rHorizontal) - 4;
    fases[i] = rand() * Math.PI * 2;
    tamanhos[i] = 1.6 + rand() * 2.6;
  }

  const geometria = new THREE.BufferGeometry();
  geometria.setAttribute("position", new THREE.BufferAttribute(posicoes, 3));
  geometria.setAttribute("aFase", new THREE.BufferAttribute(fases, 1));
  geometria.setAttribute("aTamanho", new THREE.BufferAttribute(tamanhos, 1));

  const material = new THREE.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    uniforms: {
      uTempo: { value: 0 },
      uMistura: { value: 0 },
      uOpacidadeMin: { value: opacidadeCrepusculo },
      uOpacidadeMax: { value: opacidadeNoite },
      uCor: { value: new THREE.Color(cor) },
    },
    vertexShader: /* glsl */ `
      attribute float aFase;
      attribute float aTamanho;
      uniform float uTempo;
      varying float vCintilar;

      void main() {
        vCintilar = 0.72 + 0.28 * sin(uTempo * 1.8 + aFase);
        vec4 mv = modelViewMatrix * vec4(position, 1.0);
        gl_PointSize = aTamanho * (28.0 / max(1.0, -mv.z));
        gl_Position = projectionMatrix * mv;
      }
    `,
    fragmentShader: /* glsl */ `
      uniform float uMistura;
      uniform float uOpacidadeMin;
      uniform float uOpacidadeMax;
      uniform vec3 uCor;
      varying float vCintilar;

      void main() {
        vec2 centro = gl_PointCoord - vec2(0.5);
        float d = length(centro);
        if (d > 0.5) discard;
        float borda = smoothstep(0.5, 0.08, d);
        float opacidade = mix(uOpacidadeMin, uOpacidadeMax, uMistura) * vCintilar * borda;
        gl_FragColor = vec4(uCor, opacidade);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });

  const pontos = new THREE.Points(geometria, material);
  pontos.name = nome;
  pontos.frustumCulled = false;
  return { pontos, material };
}

export interface OpcoesParticulas {
  nome: string;
  semente: number;
  quantidade: number;
  corBase: number;
  corTopo: number;
  alturaMax: number;
  raioBase: number;
  velocidade: number;
  tamanho: number;
  aditivo?: boolean;
}

/** Partículas ascendentes reutilizáveis (vapor sobre a garrafa, brasas sobre a fogueira). */
export function criarParticulasSubindo({
  nome,
  semente,
  quantidade,
  corBase,
  corTopo,
  alturaMax,
  raioBase,
  velocidade,
  tamanho,
  aditivo = false,
}: OpcoesParticulas): { pontos: THREE.Points; material: THREE.ShaderMaterial } {
  const rand = criarSemeador(semente);
  const posicoes = new Float32Array(quantidade * 3);
  const sementes = new Float32Array(quantidade * 3);

  for (let i = 0; i < quantidade; i++) {
    const ang = rand() * Math.PI * 2;
    const rad = rand() * raioBase;
    posicoes[i * 3] = Math.cos(ang) * rad;
    posicoes[i * 3 + 1] = 0;
    posicoes[i * 3 + 2] = Math.sin(ang) * rad;
    sementes[i * 3] = rand(); // fase inicial [0..1]
    sementes[i * 3 + 1] = (rand() - 0.5) * 0.28; // deriva lateral
    sementes[i * 3 + 2] = 0.7 + rand() * 0.6; // fator de velocidade
  }

  const geometria = new THREE.BufferGeometry();
  geometria.setAttribute("position", new THREE.BufferAttribute(posicoes, 3));
  geometria.setAttribute("aSemente", new THREE.BufferAttribute(sementes, 3));

  const material = new THREE.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    blending: aditivo ? THREE.AdditiveBlending : THREE.NormalBlending,
    uniforms: {
      uTempo: { value: 0 },
      uIntensidade: { value: 0 },
      uCorBase: { value: new THREE.Color(corBase) },
      uCorTopo: { value: new THREE.Color(corTopo) },
      uAlturaMax: { value: alturaMax },
      uVelocidade: { value: velocidade },
      uTamanho: { value: tamanho },
    },
    vertexShader: /* glsl */ `
      attribute vec3 aSemente;
      uniform float uTempo;
      uniform float uAlturaMax;
      uniform float uVelocidade;
      uniform float uTamanho;
      varying float vProgresso;

      void main() {
        float ciclo = fract(aSemente.x + uTempo * uVelocidade * aSemente.z);
        vProgresso = ciclo;
        vec3 p = position;
        p.y += ciclo * uAlturaMax;
        p.x += sin(ciclo * 6.2831 + aSemente.x * 12.0) * aSemente.y * (0.4 + ciclo);
        p.z += cos(ciclo * 5.0 + aSemente.x * 8.0) * aSemente.y * 0.5;
        vec4 mv = modelViewMatrix * vec4(p, 1.0);
        gl_PointSize = uTamanho * (1.0 - 0.35 * ciclo) * (12.0 / max(1.0, -mv.z));
        gl_Position = projectionMatrix * mv;
      }
    `,
    fragmentShader: /* glsl */ `
      uniform float uIntensidade;
      uniform vec3 uCorBase;
      uniform vec3 uCorTopo;
      varying float vProgresso;

      void main() {
        vec2 c = gl_PointCoord - vec2(0.5);
        float d = length(c);
        if (d > 0.5) discard;
        float suave = smoothstep(0.5, 0.05, d);
        float curvaAlfa = sin(vProgresso * 3.14159265);
        vec3 cor = mix(uCorBase, uCorTopo, vProgresso);
        gl_FragColor = vec4(cor, suave * curvaAlfa * uIntensidade);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });

  const pontos = new THREE.Points(geometria, material);
  pontos.name = nome;
  pontos.visible = false;
  pontos.frustumCulled = false;
  return { pontos, material };
}

/** Cria par pré-alocado de PointLight + sprite halo aditivo (evita recompilar shaders). */
export function criarPontoDeChama(
  scene: THREE.Scene,
  nomeLuz: string,
  nomeHalo: string,
  texHalo: THREE.Texture,
  corLuz: number,
  distancia: number,
  escalaHalo: number,
) {
  const luz = new THREE.PointLight(corLuz, 0, distancia, 2);
  luz.name = nomeLuz;
  const mat = new THREE.MeshBasicMaterial({
    map: texHalo,
    transparent: true,
    opacity: 0,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide,
  });
  const halo = new THREE.Mesh(new THREE.PlaneGeometry(escalaHalo, escalaHalo), mat);
  halo.name = nomeHalo;
  halo.visible = false;
  scene.add(luz, halo);

  return {
    luz,
    halo,
    atualizar(
      pos: Posicao3D | null | undefined,
      ativo: boolean,
      intensidadeLuz: number,
      opacidadeHalo: number,
      altura: number,
    ) {
      if (!ativo || !pos) {
        luz.intensity = 0;
        halo.visible = false;
        return;
      }
      luz.position.set(pos[0], pos[1] + altura, pos[2] + 0.12);
      luz.intensity = intensidadeLuz;
      halo.position.set(pos[0], pos[1] + altura, pos[2] + 0.08);
      halo.visible = true;
      mat.opacity = opacidadeHalo;
    },
  };
}

/** Controla transição suave crepúsculo (0) ↔ noite (1). */
export function criarTransicaoMomento(aoAplicar: (t: number) => void) {
  let alvo = 0;
  let atual = 0;
  aoAplicar(0);

  return {
    definir(momento: Momento, imediato: boolean) {
      alvo = momento === "noite" ? 1 : 0;
      if (imediato) {
        atual = alvo;
        aoAplicar(atual);
      }
    },
    valor(): number {
      return atual;
    },
    noiteAlvo(): boolean {
      return alvo === 1;
    },
    atualizar(deltaSegundos: number): boolean {
      const diff = alvo - atual;
      if (Math.abs(diff) > 0.001) {
        const passo = Math.min(1, deltaSegundos * 1.25);
        atual += diff * passo;
        aoAplicar(atual);
        return true;
      }
      if (atual !== alvo) {
        atual = alvo;
        aoAplicar(atual);
      }
      return false;
    },
  };
}
