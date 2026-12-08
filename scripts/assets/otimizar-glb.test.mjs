// Testes do pipeline glTF-Transform offline (zero Blender): node --test 'scripts/assets/*.test.mjs'
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { pathToFileURL } from 'node:url';

import {
  MAX_BYTES_PADRAO,
  MAX_TEX_PADRAO,
  MAX_TRIS_PADRAO,
  QUALIDADE_WEBP_PADRAO,
  calcularBoundingBox,
  contarTriangulos,
  otimizarArquivoGlb,
  otimizarDocumentoGlb,
} from './otimizar-glb.mjs';

const exigirFront = createRequire(new URL('../../frontend/package.json', import.meta.url));
const { Document, NodeIO } = await import(
  pathToFileURL(exigirFront.resolve('@gltf-transform/core')).href
);
const { ALL_EXTENSIONS } = await import(
  pathToFileURL(exigirFront.resolve('@gltf-transform/extensions')).href
);
const sharp = (await import(pathToFileURL(exigirFront.resolve('sharp')).href)).default;

function criarGradeSintetica(divisoes, deslocamento = [2.5, -1.2, 4.0]) {
  const doc = new Document();
  const buffer = doc.createBuffer();
  const posicoes = [];
  const uvs = [];
  const indices = [];

  for (let iy = 0; iy <= divisoes; iy++) {
    for (let ix = 0; ix <= divisoes; ix++) {
      const u = ix / divisoes;
      const v = iy / divisoes;
      const x = deslocamento[0] + u * 2.0;
      const y = deslocamento[1] + Math.sin(u * Math.PI) * 0.6 + v * 0.4;
      const z = deslocamento[2] + v * 2.0;
      posicoes.push(x, y, z);
      uvs.push(u, v);
    }
  }
  const stride = divisoes + 1;
  for (let iy = 0; iy < divisoes; iy++) {
    for (let ix = 0; ix < divisoes; ix++) {
      const a = iy * stride + ix;
      const b = a + 1;
      const c = (iy + 1) * stride + ix;
      const d = c + 1;
      indices.push(a, c, b, b, c, d);
    }
  }

  const posAcc = doc
    .createAccessor()
    .setType('VEC3')
    .setArray(new Float32Array(posicoes))
    .setBuffer(buffer);
  const uvAcc = doc
    .createAccessor()
    .setType('VEC2')
    .setArray(new Float32Array(uvs))
    .setBuffer(buffer);
  const idxAcc = doc
    .createAccessor()
    .setType('SCALAR')
    .setArray(new Uint16Array(indices))
    .setBuffer(buffer);

  const prim = doc
    .createPrimitive()
    .setAttribute('POSITION', posAcc)
    .setAttribute('TEXCOORD_0', uvAcc)
    .setIndices(idxAcc);

  const mat = doc.createMaterial('principal').setBaseColorFactor([0.8, 0.7, 0.6, 1]);
  prim.setMaterial(mat);
  // Material e nó órfãos para provar que prune remove sobras.
  doc.createMaterial('orfao');

  const malha = doc.createMesh('grade').addPrimitive(prim);
  const no = doc.createNode('raiz').setMesh(malha).setTranslation([1.0, 3.0, -2.0]);
  doc.createScene('cena').addChild(no);
  return doc;
}

test('aplicaQuantizacaoSemDracoOuMeshoptENormalizaBaseEOrigemXZ', async () => {
  const doc = criarGradeSintetica(6);
  const io = new NodeIO().registerExtensions(ALL_EXTENSIONS);

  const { glb, relatorio } = await otimizarDocumentoGlb(doc, {
    maxTris: 12000,
    maxBytes: 600 * 1024,
    maxTex: 1024,
  });

  const recarregado = await io.readBinary(glb);
  const extensoes = recarregado
    .getRoot()
    .listExtensionsUsed()
    .map((e) => e.extensionName);

  assert.ok(extensoes.includes('KHR_mesh_quantization'), `extensoes: ${extensoes.join(',')}`);
  assert.ok(!extensoes.includes('KHR_draco_mesh_compression'));
  assert.ok(!extensoes.includes('EXT_meshopt_compression'));

  const bbox = calcularBoundingBox(recarregado);
  const centroX = (bbox.min[0] + bbox.max[0]) / 2;
  const centroZ = (bbox.min[2] + bbox.max[2]) / 2;

  assert.ok(Math.abs(bbox.min[1]) <= 1e-3, `minY esperado ~0, recebido ${bbox.min[1]}`);
  assert.ok(Math.abs(centroX) <= 1e-3, `centroX esperado ~0, recebido ${centroX}`);
  assert.ok(Math.abs(centroZ) <= 1e-3, `centroZ esperado ~0, recebido ${centroZ}`);
  assert.ok(relatorio.tris > 0 && relatorio.tris <= 12000);
  assert.equal(relatorio.tamanhoBytes, glb.byteLength);
  assert.equal(recarregado.getRoot().listMaterials().length, 1);
});

test('simplificaMalhaAcimaDeMaxTrisSemUltrapassarOrcamento', async () => {
  const doc = criarGradeSintetica(32); // 32 * 32 * 2 = 2048 tris
  assert.equal(contarTriangulos(doc), 2048);

  const { glb, relatorio } = await otimizarDocumentoGlb(doc, {
    maxTris: 600,
    maxBytes: 600 * 1024,
    maxTex: 1024,
  });

  const recarregado = await new NodeIO().registerExtensions(ALL_EXTENSIONS).readBinary(glb);
  assert.ok(relatorio.tris <= 600, `tris esperado <= 600, recebido ${relatorio.tris}`);
  assert.ok(contarTriangulos(recarregado) <= 600);
});

test('comprimeTexturaParaWebpComDimensaoMaxima', async () => {
  const doc = criarGradeSintetica(4);
  const largura = 1536;
  const altura = 1536;
  const raw = Buffer.alloc(largura * altura * 4);
  for (let y = 0; y < altura; y++) {
    for (let x = 0; x < largura; x++) {
      const i = (y * largura + x) * 4;
      raw[i] = (x * 255) / largura;
      raw[i + 1] = (y * 255) / altura;
      raw[i + 2] = 140;
      raw[i + 3] = 255;
    }
  }
  const pngGrande = await sharp(raw, {
    raw: { width: largura, height: altura, channels: 4 },
  })
    .png()
    .toBuffer();

  const tex = doc.createTexture('albedo').setImage(pngGrande).setMimeType('image/png');
  doc.getRoot().listMaterials()[0].setBaseColorTexture(tex);

  const { glb } = await otimizarDocumentoGlb(doc, {
    maxTris: 12000,
    maxBytes: 600 * 1024,
    maxTex: 512,
  });

  const recarregado = await new NodeIO().registerExtensions(ALL_EXTENSIONS).readBinary(glb);
  const texturas = recarregado.getRoot().listTextures();
  assert.equal(texturas.length, 1);
  assert.equal(texturas[0].getMimeType(), 'image/webp');
  const meta = await sharp(texturas[0].getImage()).metadata();
  assert.ok((meta.width ?? 9999) <= 512 && (meta.height ?? 9999) <= 512);
});

test('falhaExplicitamenteQuandoExcedeMaxBytesOuMaxTrisIrredutivel', async () => {
  const docPequeno = criarGradeSintetica(4);
  await assert.rejects(
    () =>
      otimizarDocumentoGlb(docPequeno, {
        maxTris: 12000,
        maxBytes: 120,
        maxTex: 1024,
      }),
    /orçamento|bytes|tamanho/i,
  );

  const docIrredutivel = criarGradeSintetica(4);
  await assert.rejects(
    () =>
      otimizarDocumentoGlb(docIrredutivel, {
        maxTris: 1,
        maxBytes: 600 * 1024,
        maxTex: 1024,
      }),
    /triângulos|tris/i,
  );
});

test('otimizarArquivoGlbGravaSaidaERetornaRelatorioJson', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'duora-otimizar-'));
  try {
    const entrada = join(dir, 'bruto.glb');
    const saida = join(dir, 'final.glb');
    await new NodeIO().write(entrada, criarGradeSintetica(4));

    const relatorio = await otimizarArquivoGlb(entrada, saida, {
      maxTris: 12000,
      maxBytes: 600 * 1024,
      maxTex: 1024,
    });

    assert.equal(relatorio.arquivo, saida);
    assert.ok(relatorio.drawCalls >= 1);
    assert.ok(relatorio.extensoes.includes('KHR_mesh_quantization'));
    assert.equal(MAX_TRIS_PADRAO, 28000);
    assert.equal(MAX_BYTES_PADRAO, 2400 * 1024);
    assert.equal(MAX_TEX_PADRAO, 2048);
    assert.equal(QUALIDADE_WEBP_PADRAO, 92);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});
