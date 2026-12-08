#!/usr/bin/env node
// Captura reprodutível de miniaturas 256×256 WebP transparentes e posters 1920×1080 WebP
// via Playwright headless + Chromium SwiftShader + Three.js (ZERO Blender).
//
// Uso:
//   frontend/node/node scripts/assets/capturar-miniaturas.mjs \
//     --cenario <id> [--peca <id>] [--apenas-miniaturas] [--apenas-posters]

import { existsSync, mkdirSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { createRequire } from 'node:module';
import { homedir } from 'node:os';
import { dirname, extname, join, resolve, sep } from 'node:path';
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
    canvas { display: block; width: 512px; height: 512px; background: transparent; }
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
  <canvas id="palco" width="512" height="512"></canvas>
  <script type="module">
    import * as THREE from 'three';
    import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js';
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
    renderer.setSize(512, 512, false);
    renderer.setClearColor(0x000000, 0);
    renderer.outputColorSpace = THREE.SRGBColorSpace;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.12;

    const scene = new THREE.Scene();
    const pmrem = new THREE.PMREMGenerator(renderer);
    const env = new RoomEnvironment();
    const envRT = pmrem.fromScene(env, 0.04);
    env.dispose();
    pmrem.dispose();
    scene.environment = envRT.texture;
    scene.environmentIntensity = 0.72;
    scene.add(new THREE.HemisphereLight(0xfff1dd, 0x263248, 1.15));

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
      const dist = (maxDim * 0.74) / Math.tan(THREE.MathUtils.degToRad(34 / 2));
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
    #palco { position: relative; width: 1920px; height: 1080px; }
    #canvas { display: block; width: 1920px; height: 1080px; }
  </style>
</head>
<body>
  <div id="palco"><canvas id="canvas" width="1920" height="1080"></canvas></div>
  <script type="module">
    import { lerCenario } from '/src/cenario/ler.ts';
    import { criarMotor3D } from '/src/motor3d/criarMotor3D.ts';

    const params = new URLSearchParams(location.search);
    const cenarioId = params.get('cenario') || 'terraco';
    const estado = params.get('estado') === 'noite' ? 'noite' : 'crepusculo';
    const palco = document.getElementById('palco');
    const canvas = document.getElementById('canvas');

    try {
      const [respCenario, respCena3d] = await Promise.all([
        fetch(\`/assets/cenarios/\${cenarioId}/cenario.json\`),
        fetch(\`/assets/cenarios/\${cenarioId}/cena/cena3d.json\`),
      ]);
      if (!respCenario.ok) throw new Error(\`cenario.json HTTP \${respCenario.status}\`);
      if (!respCena3d.ok) throw new Error(\`cena3d.json HTTP \${respCena3d.status}\`);

      const [dadosCenario, dadosCena3d] = await Promise.all([respCenario.json(), respCena3d.json()]);
      const cenarioFront = lerCenario(dadosCenario, dadosCena3d, cenarioId);

      let posicoesProjetadas = null;
      window.__motorPoster = criarMotor3D({
        canvas,
        conteiner: palco,
        cenario: cenarioFront,
        momentoInicial: estado,
        ladoEventoInicial: null,
        movimentoReduzido: () => true,
        aoProjetar: (pos) => {
          posicoesProjetadas = pos;
        },
        aoEventoPeriodico: () => {},
        aoFicarPronto: () => {
          requestAnimationFrame(() => {
            window.__PROJECAO_FALLBACK = posicoesProjetadas;
            window.__CAPTURA_PRONTA = true;
          });
        },
      });
    } catch (erro) {
      window.__CAPTURA_ERRO = erro instanceof Error ? erro.message : String(erro);
    }
  </script>
</body>
</html>`;
}

async function criarServidorEphemero(comPosters) {
  let vite = null;
  if (comPosters) {
    const { createServer: criarVite } = await import(pathToFileURL(exigirFront.resolve('vite')).href);
    vite = await criarVite({
      root: join(RAIZ_REPO, 'frontend'),
      logLevel: 'silent',
      server: { middlewareMode: true, hmr: false },
      appType: 'custom',
    });
  }

  const servidor = createServer(async (req, res) => {
    try {
      const url = new URL(req.url ?? '/', 'http://127.0.0.1');
      if (url.pathname === '/api/metricas/cena') {
        res.writeHead(204);
        res.end();
        return;
      }
      if (url.pathname === '/__captura/miniatura.html') {
        res.writeHead(200, { 'Content-Type': MIME['.html'] });
        res.end(htmlMiniatura());
        return;
      }
      if (url.pathname === '/__captura/poster.html') {
        if (!vite) {
          res.writeHead(500);
          res.end('Vite indisponivel');
          return;
        }
        const htmlTransformado = await vite.transformIndexHtml(url.pathname + url.search, htmlPoster());
        res.writeHead(200, { 'Content-Type': MIME['.html'] });
        res.end(htmlTransformado);
        return;
      }

      if (url.pathname.startsWith('/__three/') || url.pathname.startsWith('/assets/')) {
        const baseDir = url.pathname.startsWith('/__three/') ? DIR_THREE : DIR_STATIC;
        const rel = url.pathname.startsWith('/__three/')
          ? url.pathname.slice('/__three/'.length)
          : url.pathname.replace(/^\/+/, '');

        const alvo = resolve(baseDir, rel);
        if ((alvo !== baseDir && !alvo.startsWith(`${baseDir}${sep}`)) || !existsSync(alvo) || !statSync(alvo).isFile()) {
          res.writeHead(404);
          res.end('Nao encontrado');
          return;
        }
        const ext = extname(alvo).toLowerCase();
        res.writeHead(200, { 'Content-Type': MIME[ext] ?? 'application/octet-stream' });
        res.end(readFileSync(alvo));
        return;
      }

      if (vite) {
        vite.middlewares(req, res, () => {
          res.writeHead(404);
          res.end('Nao encontrado');
        });
        return;
      }

      res.writeHead(404);
      res.end('Nao encontrado');
    } catch (erro) {
      res.writeHead(500);
      res.end(String(erro));
    }
  });

  return new Promise((resolvePromise, reject) => {
    servidor.on('error', reject);
    servidor.listen(0, '127.0.0.1', () => {
      const addr = servidor.address();
      resolvePromise({ servidor, vite, urlBase: `http://127.0.0.1:${addr.port}` });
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
  const { servidor, vite, urlBase } = await criarServidorEphemero(!apenasMiniaturas);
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
  let fallbackProjetado = null;
  try {
    const context = await browser.newContext({
      viewport: { width: 1920, height: 1080 },
      deviceScaleFactor: 1,
    });
    const page = await context.newPage();

    if (!apenasPosters) {
      await page.setViewportSize({ width: 512, height: 512 });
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
        const webp = await sharp(png).resize(256, 256).webp({ quality: 92, alphaQuality: 96 }).toBuffer();
        writeFileSync(destino, webp);
        gerados.push(destino);
      }
    }

    if (!apenasMiniaturas) {
      await page.setViewportSize({ width: 1920, height: 1080 });
      const dirPosters = join(dirCenario, 'posters');
      mkdirSync(dirPosters, { recursive: true });

      for (const estado of ['crepusculo', 'noite']) {
        await page.goto(`${urlBase}/__captura/poster.html?cenario=${cenario}&estado=${estado}`);
        await esperarCapturaPronta(page, `poster ${cenario}/${estado}`);
        await page.waitForLoadState('networkidle');
        await page.evaluate(
          () =>
            new Promise((r) =>
              requestAnimationFrame(() => requestAnimationFrame(() => requestAnimationFrame(r))),
            ),
        );
        if (!fallbackProjetado) {
          fallbackProjetado = await page.evaluate(() => window.__PROJECAO_FALLBACK ?? null);
        }
        const png = await page.locator('#palco').screenshot();
        const destino = join(dirPosters, `poster-${estado}.webp`);
        const webp = await sharp(png).webp({ quality: 90 }).toBuffer();
        writeFileSync(destino, webp);
        gerados.push(destino);
      }
    }
  } finally {
    await browser.close();
    if (vite) {
      await vite.close();
    }
    await new Promise((r) => servidor.close(r));
  }
  return { arquivos: gerados, fallbackProjetado };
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

  const resultado = await capturarCenario({
    cenario: values.cenario,
    peca: values.peca,
    apenasMiniaturas: values['apenas-miniaturas'],
    apenasPosters: values['apenas-posters'],
  });
  console.log(JSON.stringify({ cenario: values.cenario, ...resultado }, null, 2));
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  executarCli().catch((erro) => {
    console.error(erro instanceof Error ? erro.message : erro);
    process.exit(1);
  });
}
