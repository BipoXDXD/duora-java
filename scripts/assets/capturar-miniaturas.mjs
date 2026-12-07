#!/usr/bin/env node
// Captura reprodutível de miniaturas 128×128 WebP transparentes e posters 1280×720 WebP
// via Playwright headless + Chromium SwiftShader + Three.js (ZERO Blender).
//
// Uso:
//   frontend/node/node scripts/assets/capturar-miniaturas.mjs \
//     --cenario <id> [--peca <id>] [--apenas-miniaturas] [--apenas-posters]

import { existsSync, mkdirSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { createRequire } from 'node:module';
import { homedir } from 'node:os';
import { dirname, extname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';

const RAIZ_REPO = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const DIR_STATIC = join(RAIZ_REPO, 'src/main/resources/static');
const DIR_THREE = join(RAIZ_REPO, 'frontend/node_modules/three');

const exigirFront = createRequire(new URL('../../frontend/package.json', import.meta.url));
const playwrightCore = await import(pathToFileURL(exigirFront.resolve('playwright-core')).href);
const chromium = playwrightCore.chromium ?? playwrightCore.default?.chromium;
const sharp = (await import(pathToFileURL(exigirFront.resolve('sharp')).href)).default;

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.glb': 'model/gltf-binary',
  '.webp': 'image/webp',
  '.png': 'image/png',
};

export function resolverExecutavelChromium() {
  const explicito = process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH;
  if (explicito && existsSync(explicito)) return explicito;

  const bases = [
    join(homedir(), 'Library/Caches/ms-playwright'),
    join(homedir(), '.cache/ms-playwright'),
  ];
  const candidatosRelativos = [
    'chrome-headless-shell-mac-arm64/chrome-headless-shell',
    'chrome-headless-shell-mac-x64/chrome-headless-shell',
    'chrome-headless-shell-linux64/chrome-headless-shell',
    'chrome-mac-arm64/Google Chrome for Testing.app/Contents/MacOS/Google Chrome for Testing',
    'chrome-mac-x64/Google Chrome for Testing.app/Contents/MacOS/Google Chrome for Testing',
    'chrome-linux64/chrome',
    'chrome-linux/chrome',
  ];

  for (const base of bases) {
    if (!existsSync(base)) continue;
    const pastas = readdirSync(base)
      .filter((nome) => /^chromium(?:_headless_shell)?-/.test(nome))
      .sort()
      .reverse();
    for (const pasta of pastas) {
      for (const rel of candidatosRelativos) {
        const caminho = join(base, pasta, rel);
        if (existsSync(caminho)) return caminho;
      }
    }
  }
  return undefined;
}

function htmlMiniatura() {
  return `<!doctype html>
<html lang="pt-BR">
<head>
  <meta charset="utf-8" />
  <style>
    html, body { margin: 0; padding: 0; background: transparent; overflow: hidden; }
    canvas { display: block; width: 256px; height: 256px; background: transparent; }
  </style>
  <script type="importmap">
    {
      "imports": {
        "three": "/__three/build/three.module.js",
        "three/addons/": "/__three/examples/jsm/"
      }
    }
  </script>
</head>
<body>
  <canvas id="palco" width="256" height="256"></canvas>
  <script type="module">
    import * as THREE from 'three';
    import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';

    const params = new URLSearchParams(location.search);
    const glbUrl = params.get('glb');
    const canvas = document.getElementById('palco');

    const renderer = new THREE.WebGLRenderer({
      canvas,
      alpha: true,
      antialias: true,
      preserveDrawingBuffer: true,
    });
    renderer.setPixelRatio(1);
    renderer.setSize(256, 256, false);
    renderer.setClearColor(0x000000, 0);
    renderer.outputColorSpace = THREE.SRGBColorSpace;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.1;

    const scene = new THREE.Scene();
    scene.add(new THREE.HemisphereLight(0xfff1dd, 0x263248, 1.35));

    const chave = new THREE.DirectionalLight(0xffe7c2, 2.2);
    chave.position.set(3.2, 4.4, 3.8);
    scene.add(chave);

    const recorte = new THREE.DirectionalLight(0x9fc2ff, 0.9);
    recorte.position.set(-3.5, 2.2, -2.8);
    scene.add(recorte);

    const loader = new GLTFLoader();
    try {
      const gltf = await loader.loadAsync(glbUrl);
      const raiz = gltf.scene;
      scene.add(raiz);

      const box = new THREE.Box3().setFromObject(raiz);
      const size = box.getSize(new THREE.Vector3());
      const center = box.getCenter(new THREE.Vector3());
      raiz.position.sub(center);

      const maxDim = Math.max(size.x, size.y, size.z, 0.2);
      const camera = new THREE.PerspectiveCamera(34, 1, 0.05, 100);
      const dist = (maxDim * 0.62) / Math.tan(THREE.MathUtils.degToRad(34 / 2));
      camera.position.set(dist * 0.72, dist * 0.44, dist * 0.88);
      camera.lookAt(0, 0, 0);

      renderer.render(scene, camera);
      window.__CAPTURA_PRONTA = true;
    } catch (erro) {
      window.__CAPTURA_ERRO = String(erro);
    }
  </script>
</body>
</html>`;
}

function htmlPoster() {
  return `<!doctype html>
<html lang="pt-BR">
<head>
  <meta charset="utf-8" />
  <style>
    html, body { margin: 0; padding: 0; overflow: hidden; background: #0e1422; }
    canvas { display: block; width: 1280px; height: 720px; }
  </style>
  <script type="importmap">
    {
      "imports": {
        "three": "/__three/build/three.module.js",
        "three/addons/": "/__three/examples/jsm/"
      }
    }
  </script>
</head>
<body>
  <canvas id="palco" width="1280" height="720"></canvas>
  <script type="module">
    import * as THREE from 'three';
    import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';

    const params = new URLSearchParams(location.search);
    const cenario = params.get('cenario') || 'terraco';
    const estado = params.get('estado') === 'noite' ? 'noite' : 'crepusculo';
    const canvas = document.getElementById('palco');

    try {
      const resp = await fetch(\`/assets/cenarios/\${cenario}/cena/cena3d.json\`);
      if (!resp.ok) throw new Error(\`cena3d.json HTTP \${resp.status}\`);
      const cfg = await resp.json();

      const renderer = new THREE.WebGLRenderer({
        canvas,
        antialias: true,
        preserveDrawingBuffer: true,
      });
      renderer.setPixelRatio(1);
      renderer.setSize(1280, 720, false);
      renderer.outputColorSpace = THREE.SRGBColorSpace;
      renderer.toneMapping = THREE.ACESFilmicToneMapping;
      renderer.toneMappingExposure = estado === 'noite' ? 0.95 : 1.15;

      const scene = new THREE.Scene();
      const fundo =
        cenario === 'praia'
          ? estado === 'noite'
            ? 0x101c30
            : 0xd27a56
          : estado === 'noite'
            ? 0x0f172a
            : 0x3a2d4c;
      scene.background = new THREE.Color(fundo);
      scene.fog = new THREE.FogExp2(fundo, 0.025);

      const corChao = cenario === 'praia' ? 0xc2a57a : 0x3b3542;
      const piso = new THREE.Mesh(
        new THREE.CircleGeometry(14, 48),
        new THREE.MeshStandardMaterial({ color: corChao, roughness: 0.92 }),
      );
      piso.rotation.x = -Math.PI / 2;
      scene.add(piso);

      const hemi = new THREE.HemisphereLight(
        estado === 'noite' ? 0x6f8bc8 : 0xffcba4,
        0x1d1b26,
        estado === 'noite' ? 0.9 : 1.35,
      );
      scene.add(hemi);

      const sol = new THREE.DirectionalLight(
        estado === 'noite' ? 0x99b8ff : 0xffb37a,
        estado === 'noite' ? 1.1 : 2.1,
      );
      sol.position.set(4, 6.5, 4);
      scene.add(sol);

      const camCfg = cfg.camera.desktop;
      const camera = new THREE.PerspectiveCamera(camCfg.fov, 1280 / 720, 0.1, 100);
      camera.position.set(...camCfg.pos);
      camera.lookAt(...camCfg.alvo);

      const loader = new GLTFLoader();
      const nomesProps = Object.keys(cfg.props);
      const nomesLugares = Object.keys(cfg.lugares);
      await Promise.all(
        nomesLugares.slice(0, nomesProps.length).map(async (lugar, indice) => {
          const propId = nomesProps[indice];
          const prop = cfg.props[propId];
          const pos = cfg.lugares[lugar].pos;
          const gltf = await loader.loadAsync(\`/assets/cenarios/\${cenario}/modelos/\${prop.modelo}.glb\`);
          const obj = gltf.scene;
          obj.position.set(...pos);
          obj.scale.setScalar(prop.escala);
          obj.rotation.y = prop.rotacaoPorLugar?.[lugar] ?? prop.rotacaoY ?? 0;
          scene.add(obj);
        }),
      );

      renderer.render(scene, camera);
      window.__CAPTURA_PRONTA = true;
    } catch (erro) {
      window.__CAPTURA_ERRO = String(erro);
    }
  </script>
</body>
</html>`;
}

function criarServidorEphemero() {
  const servidor = createServer((req, res) => {
    const url = new URL(req.url ?? '/', 'http://127.0.0.1');
    if (url.pathname === '/__captura/miniatura.html') {
      res.writeHead(200, { 'Content-Type': MIME['.html'] });
      res.end(htmlMiniatura());
      return;
    }
    if (url.pathname === '/__captura/poster.html') {
      res.writeHead(200, { 'Content-Type': MIME['.html'] });
      res.end(htmlPoster());
      return;
    }

    const baseDir = url.pathname.startsWith('/__three/') ? DIR_THREE : DIR_STATIC;
    const rel = url.pathname.startsWith('/__three/')
      ? url.pathname.slice('/__three/'.length)
      : url.pathname.replace(/^\/+/, '');

    const alvo = resolve(baseDir, rel);
    if (!alvo.startsWith(baseDir) || !existsSync(alvo) || !statSync(alvo).isFile()) {
      res.writeHead(404);
      res.end('Nao encontrado');
      return;
    }
    const ext = extname(alvo).toLowerCase();
    res.writeHead(200, { 'Content-Type': MIME[ext] ?? 'application/octet-stream' });
    res.end(readFileSync(alvo));
  });

  return new Promise((resolvePromise, reject) => {
    servidor.on('error', reject);
    servidor.listen(0, '127.0.0.1', () => {
      const addr = servidor.address();
      resolvePromise({ servidor, urlBase: `http://127.0.0.1:${addr.port}` });
    });
  });
}

async function esperarCapturaPronta(page, erroContexto) {
  await page.waitForFunction(
    () => window.__CAPTURA_PRONTA === true || typeof window.__CAPTURA_ERRO === 'string',
    { timeout: 15000 },
  );
  const erro = await page.evaluate(() => window.__CAPTURA_ERRO ?? null);
  if (erro) {
    throw new Error(`Falha ao capturar (${erroContexto}): ${erro}`);
  }
}

export async function capturarCenario({
  cenario,
  peca,
  apenasMiniaturas = false,
  apenasPosters = false,
}) {
  const dirCenario = join(DIR_STATIC, 'assets/cenarios', cenario);
  const cena3d = JSON.parse(readFileSync(join(dirCenario, 'cena/cena3d.json'), 'utf8'));
  const pecas = peca ? [peca] : Object.keys(cena3d.props);

  const executavel = resolverExecutavelChromium();
  const { servidor, urlBase } = await criarServidorEphemero();
  const browser = await chromium.launch({
    headless: true,
    ...(executavel ? { executablePath: executavel } : {}),
    args: [
      '--use-gl=angle',
      '--use-angle=swiftshader',
      '--enable-unsafe-swiftshader',
      '--ignore-gpu-blocklist',
    ],
  });

  const gerados = [];
  try {
    const context = await browser.newContext({
      viewport: { width: 1280, height: 720 },
      deviceScaleFactor: 1,
    });
    const page = await context.newPage();

    if (!apenasPosters) {
      await page.setViewportSize({ width: 256, height: 256 });
      const dirMiniaturas = join(dirCenario, 'miniaturas');
      mkdirSync(dirMiniaturas, { recursive: true });

      for (const nomePeca of pecas) {
        const prop = cena3d.props[nomePeca];
        if (!prop) throw new Error(`Peça desconhecida em ${cenario}: ${nomePeca}`);
        const glbUrl = `/assets/cenarios/${cenario}/modelos/${prop.modelo}.glb`;
        await page.goto(`${urlBase}/__captura/miniatura.html?glb=${encodeURIComponent(glbUrl)}`);
        await esperarCapturaPronta(page, `miniatura ${cenario}/${nomePeca}`);

        const png = await page.locator('#palco').screenshot({ omitBackground: true });
        const destino = join(dirMiniaturas, `${nomePeca}.webp`);
        const webp = await sharp(png).resize(128, 128).webp({ quality: 88, alphaQuality: 95 }).toBuffer();
        writeFileSync(destino, webp);
        gerados.push(destino);
      }
    }

    if (!apenasMiniaturas) {
      await page.setViewportSize({ width: 1280, height: 720 });
      const dirPosters = join(dirCenario, 'posters');
      mkdirSync(dirPosters, { recursive: true });

      for (const estado of ['crepusculo', 'noite']) {
        await page.goto(`${urlBase}/__captura/poster.html?cenario=${cenario}&estado=${estado}`);
        await esperarCapturaPronta(page, `poster ${cenario}/${estado}`);
        const png = await page.locator('#palco').screenshot();
        const destino = join(dirPosters, `poster-${estado}.webp`);
        const webp = await sharp(png).webp({ quality: 88 }).toBuffer();
        writeFileSync(destino, webp);
        gerados.push(destino);
      }
    }
  } finally {
    await browser.close();
    await new Promise((r) => servidor.close(r));
  }
  return gerados;
}

async function executarCli() {
  const { values } = parseArgs({
    options: {
      cenario: { type: 'string' },
      peca: { type: 'string' },
      'apenas-miniaturas': { type: 'boolean', default: false },
      'apenas-posters': { type: 'boolean', default: false },
    },
  });

  if (!values.cenario) {
    console.error(
      'Uso: node scripts/assets/capturar-miniaturas.mjs --cenario <id> [--peca <id>] [--apenas-miniaturas] [--apenas-posters]',
    );
    process.exit(2);
  }

  const gerados = await capturarCenario({
    cenario: values.cenario,
    peca: values.peca,
    apenasMiniaturas: values['apenas-miniaturas'],
    apenasPosters: values['apenas-posters'],
  });
  console.log(JSON.stringify({ cenario: values.cenario, arquivos: gerados }, null, 2));
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  executarCli().catch((erro) => {
    console.error(erro instanceof Error ? erro.message : erro);
    process.exit(1);
  });
}
