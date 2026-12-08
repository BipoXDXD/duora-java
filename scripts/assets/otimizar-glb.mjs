#!/usr/bin/env node
// Pipeline offline de otimização glTF/GLB via @gltf-transform (ZERO Blender).
//
// Uso:
//   frontend/node/node scripts/assets/otimizar-glb.mjs \
//     --entrada <dir-ou-glb> --saida <dir> [--max-tris 28000] [--max-kb 2400] [--max-tex 2048]

import { mkdirSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { basename, dirname, extname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';

const exigirFront = createRequire(new URL('../../frontend/package.json', import.meta.url));
const { NodeIO } = await import(pathToFileURL(exigirFront.resolve('@gltf-transform/core')).href);
const { ALL_EXTENSIONS } = await import(
  pathToFileURL(exigirFront.resolve('@gltf-transform/extensions')).href
);
const { center, dedup, getBounds, prune, quantize, simplify, textureCompress, weld } =
  await import(pathToFileURL(exigirFront.resolve('@gltf-transform/functions')).href);
const { MeshoptDecoder, MeshoptSimplifier } = await import(
  pathToFileURL(exigirFront.resolve('meshoptimizer')).href
);
const sharp = (await import(pathToFileURL(exigirFront.resolve('sharp')).href)).default;

const EXTENSOES_PROIBIDAS = new Set([
  'KHR_draco_mesh_compression',
  'EXT_meshopt_compression',
]);

async function criarIO() {
  await MeshoptDecoder.ready;
  return new NodeIO()
    .registerExtensions(ALL_EXTENSIONS)
    .registerDependencies({ 'meshopt.decoder': MeshoptDecoder });
}

export function contarTriangulos(doc) {
  let total = 0;
  for (const mesh of doc.getRoot().listMeshes()) {
    for (const prim of mesh.listPrimitives()) {
      if (prim.getMode() !== 4) continue;
      const idx = prim.getIndices();
      if (idx) {
        total += Math.floor(idx.getCount() / 3);
      } else {
        const pos = prim.getAttribute('POSITION');
        if (pos) total += Math.floor(pos.getCount() / 3);
      }
    }
  }
  return total;
}

export function contarDrawCalls(doc) {
  let total = 0;
  for (const mesh of doc.getRoot().listMeshes()) {
    total += mesh.listPrimitives().length;
  }
  return total;
}

export function calcularBoundingBox(doc) {
  const cenas = doc.getRoot().listScenes();
  if (cenas.length === 0) {
    return { min: [0, 0, 0], max: [0, 0, 0] };
  }
  const min = [Infinity, Infinity, Infinity];
  const max = [-Infinity, -Infinity, -Infinity];
  for (const cena of cenas) {
    const b = getBounds(cena);
    for (let i = 0; i < 3; i++) {
      min[i] = Math.min(min[i], b.min[i]);
      max[i] = Math.max(max[i], b.max[i]);
    }
  }
  if (!Number.isFinite(min[0])) {
    return { min: [0, 0, 0], max: [0, 0, 0] };
  }
  return { min, max };
}

export const MAX_TRIS_PADRAO = 28000;
export const MAX_BYTES_PADRAO = 2400 * 1024;
export const MAX_TEX_PADRAO = 2048;
export const QUALIDADE_WEBP_PADRAO = 92;

export async function otimizarDocumentoGlb(doc, opcoes = {}) {
  const maxTris = opcoes.maxTris ?? MAX_TRIS_PADRAO;
  const maxBytes = opcoes.maxBytes ?? MAX_BYTES_PADRAO;
  const maxTex = opcoes.maxTex ?? MAX_TEX_PADRAO;
  const qualidade = opcoes.qualidade ?? QUALIDADE_WEBP_PADRAO;

  await MeshoptSimplifier.ready;

  // Garantir que nenhuma extensão WASM proibida permaneça marcada no root.
  for (const ext of doc.getRoot().listExtensionsUsed()) {
    if (EXTENSOES_PROIBIDAS.has(ext.extensionName)) {
      ext.dispose();
    }
  }

  await doc.transform(prune(), dedup(), weld());

  let tris = contarTriangulos(doc);
  const erros = [0.001, 0.01, 0.05, 0.2];
  for (let tentativa = 0; tentativa < erros.length && tris > maxTris; tentativa++) {
    const ratio = Math.max(0.01, (maxTris * 0.9) / tris);
    await doc.transform(
      simplify({
        simplifier: MeshoptSimplifier,
        ratio,
        error: erros[tentativa],
      }),
      prune(),
    );
    tris = contarTriangulos(doc);
  }

  if (tris > maxTris) {
    throw new Error(`Orçamento de triângulos excedido: ${tris} tris > máximo ${maxTris}`);
  }

  await doc.transform(center({ pivot: 'below' }));

  if (doc.getRoot().listTextures().length > 0) {
    await doc.transform(
      textureCompress({
        encoder: sharp,
        targetFormat: 'webp',
        resize: [maxTex, maxTex],
        quality: qualidade,
      }),
    );
  }

  await doc.transform(quantize(), prune());

  const io = await criarIO();
  const glb = await io.writeBinary(doc);

  tris = contarTriangulos(doc);
  if (tris > maxTris) {
    throw new Error(`Orçamento de triângulos excedido: ${tris} tris > máximo ${maxTris}`);
  }
  if (glb.byteLength > maxBytes) {
    throw new Error(
      `Orçamento de tamanho excedido: ${glb.byteLength} bytes > máximo ${maxBytes} bytes`,
    );
  }

  const extensoes = doc
    .getRoot()
    .listExtensionsUsed()
    .map((e) => e.extensionName);
  for (const proibida of EXTENSOES_PROIBIDAS) {
    if (extensoes.includes(proibida)) {
      throw new Error(`Extensão proibida presente no GLB otimizado: ${proibida}`);
    }
  }

  return {
    glb,
    relatorio: {
      tris,
      drawCalls: contarDrawCalls(doc),
      tamanhoBytes: glb.byteLength,
      extensoes,
      bbox: calcularBoundingBox(doc),
    },
  };
}

export async function otimizarArquivoGlb(entrada, saida, opcoes = {}) {
  const io = await criarIO();
  const doc = await io.read(entrada);
  const { glb, relatorio } = await otimizarDocumentoGlb(doc, opcoes);
  mkdirSync(dirname(saida), { recursive: true });
  writeFileSync(saida, glb);
  return { arquivo: saida, ...relatorio };
}

function listarGlbs(entrada) {
  const stat = statSync(entrada);
  if (stat.isFile()) return [entrada];
  if (stat.isDirectory()) {
    return readdirSync(entrada)
      .filter((nome) => extname(nome).toLowerCase() === '.glb')
      .sort()
      .map((nome) => join(entrada, nome));
  }
  throw new Error(`Entrada inválida: ${entrada}`);
}

async function executarCli() {
  const { values } = parseArgs({
    options: {
      entrada: { type: 'string' },
      saida: { type: 'string' },
      'max-tris': { type: 'string', default: String(MAX_TRIS_PADRAO) },
      'max-kb': { type: 'string', default: String(MAX_BYTES_PADRAO / 1024) },
      'max-tex': { type: 'string', default: String(MAX_TEX_PADRAO) },
      qualidade: { type: 'string', default: String(QUALIDADE_WEBP_PADRAO) },
    },
  });

  if (!values.entrada || !values.saida) {
    console.error(
      'Uso: node scripts/assets/otimizar-glb.mjs --entrada <dir-ou-glb> --saida <dir> [--max-tris 28000] [--max-kb 2400] [--max-tex 2048] [--qualidade 92]',
    );
    process.exit(2);
  }

  const opcoes = {
    maxTris: Number(values['max-tris']),
    maxBytes: Number(values['max-kb']) * 1024,
    maxTex: Number(values['max-tex']),
    qualidade: Number(values.qualidade),
  };

  const arquivos = listarGlbs(resolve(values.entrada));
  if (arquivos.length === 0) {
    throw new Error(`Nenhum .glb encontrado em ${values.entrada}`);
  }

  const dirSaida = resolve(values.saida);
  const relatorios = [];
  for (const origem of arquivos) {
    const destino = join(dirSaida, basename(origem));
    relatorios.push(await otimizarArquivoGlb(origem, destino, opcoes));
  }
  console.log(JSON.stringify(relatorios, null, 2));
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  executarCli().catch((erro) => {
    console.error(erro instanceof Error ? erro.message : erro);
    process.exit(1);
  });
}
