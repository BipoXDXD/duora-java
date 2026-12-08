#!/usr/bin/env node
// Gera céus panorâmicos em WebP q92 e mapas PBR 2K seamless (albedo, normal tangent-space Sobel e roughness) via sharp.
import { mkdirSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';

const exigirFront = createRequire(new URL('../../frontend/package.json', import.meta.url));
const sharp = (await import(pathToFileURL(exigirFront.resolve('sharp')).href)).default;

function luminancia(pixelsRgba, idx) {
  return (
    (0.2126 * pixelsRgba[idx] + 0.7152 * pixelsRgba[idx + 1] + 0.0722 * pixelsRgba[idx + 2]) /
    255
  );
}

/** Calcula normal map tangent-space RGB tileable por filtro Sobel 3×3 sobre a luminância. */
export function gerarNormalDeLuminancia(pixelsRgba, largura, altura, forcaNormal = 2.4) {
  const saida = Buffer.alloc(largura * altura * 4);
  const lum = new Float32Array(largura * altura);
  for (let i = 0; i < largura * altura; i++) {
    lum[i] = luminancia(pixelsRgba, i * 4);
  }
  const amostra = (x, y) => {
    const wx = ((x % largura) + largura) % largura;
    const wy = ((y % altura) + altura) % altura;
    return lum[wy * largura + wx];
  };

  for (let y = 0; y < altura; y++) {
    for (let x = 0; x < largura; x++) {
      const tl = amostra(x - 1, y - 1);
      const t = amostra(x, y - 1);
      const tr = amostra(x + 1, y - 1);
      const l = amostra(x - 1, y);
      const r = amostra(x + 1, y);
      const bl = amostra(x - 1, y + 1);
      const b = amostra(x, y + 1);
      const br = amostra(x + 1, y + 1);

      const dx = tr + 2 * r + br - (tl + 2 * l + bl);
      const dy = bl + 2 * b + br - (tl + 2 * t + tr);

      let nx = -dx * forcaNormal;
      let ny = dy * forcaNormal;
      let nz = 1.0;
      const len = Math.hypot(nx, ny, nz) || 1;
      nx /= len;
      ny /= len;
      nz /= len;

      const idx = (y * largura + x) * 4;
      saida[idx] = Math.round((nx * 0.5 + 0.5) * 255);
      saida[idx + 1] = Math.round((ny * 0.5 + 0.5) * 255);
      saida[idx + 2] = Math.round((nz * 0.5 + 0.5) * 255);
      saida[idx + 3] = 255;
    }
  }
  return saida;
}

/** Mapeia luminância para roughness [rugMin..rugMax] (áreas escuras/fissuras mais ásperas por padrão). */
export function gerarRoughnessDeLuminancia(pixelsRgba, largura, altura, rugMin = 0.45, rugMax = 0.92) {
  const saida = Buffer.alloc(largura * altura * 4);
  for (let i = 0; i < largura * altura; i++) {
    const idx = i * 4;
    const l = luminancia(pixelsRgba, idx);
    const rug = rugMax - l * (rugMax - rugMin);
    const byte = Math.max(0, Math.min(255, Math.round(rug * 255)));
    saida[idx] = byte;
    saida[idx + 1] = byte;
    saida[idx + 2] = byte;
    saida[idx + 3] = 255;
  }
  return saida;
}

/** Converte/redimensiona uma imagem panorâmica de céu para WebP de alta qualidade. */
export async function converterImagemWebp(entrada, saida, { largura = 2560, altura = 1440, qualidade = 92 } = {}) {
  mkdirSync(dirname(saida), { recursive: true });
  await sharp(entrada)
    .resize(largura, altura, { fit: 'cover', position: 'centre' })
    .webp({ quality: qualidade, effort: 5 })
    .toFile(saida);
  return saida;
}

/** Exporta albedo (opcional), normal map e roughness map (opcional) em WebP. */
export async function gerarMapasPbr({
  entrada,
  dirSaida,
  nomeBase,
  tamanho = 2048,
  apenasNormal = false,
  forcaNormal = 2.4,
  rugMin = 0.45,
  rugMax = 0.92,
  qualidade = 92,
}) {
  mkdirSync(dirSaida, { recursive: true });
  const { data, info } = await sharp(entrada)
    .resize(tamanho, tamanho, { fit: 'cover', position: 'centre' })
    .ensureAlpha()
    .raw()
    .toBuffer({ resolveWithObject: true });

  const gerados = [];
  if (!apenasNormal) {
    const albedoPath = join(dirSaida, `${nomeBase}.webp`);
    await sharp(data, { raw: { width: info.width, height: info.height, channels: 4 } })
      .webp({ quality: qualidade, effort: 5 })
      .toFile(albedoPath);
    gerados.push(albedoPath);

    const roughBuf = gerarRoughnessDeLuminancia(data, info.width, info.height, rugMin, rugMax);
    const roughPath = join(dirSaida, `${nomeBase}-roughness.webp`);
    await sharp(roughBuf, { raw: { width: info.width, height: info.height, channels: 4 } })
      .webp({ quality: 90, effort: 5 })
      .toFile(roughPath);
    gerados.push(roughPath);
  }

  const normalBuf = gerarNormalDeLuminancia(data, info.width, info.height, forcaNormal);
  const normalPath = join(dirSaida, `${nomeBase}-normal.webp`);
  await sharp(normalBuf, { raw: { width: info.width, height: info.height, channels: 4 } })
    .webp({ quality: 90, effort: 5 })
    .toFile(normalPath);
  gerados.push(normalPath);

  return gerados;
}

async function executarCli() {
  const { values } = parseArgs({
    options: {
      modo: { type: 'string', default: 'pbr' },
      entrada: { type: 'string' },
      saida: { type: 'string' },
      nome: { type: 'string' },
      largura: { type: 'string', default: '2560' },
      altura: { type: 'string', default: '1440' },
      tamanho: { type: 'string', default: '2048' },
      'apenas-normal': { type: 'boolean', default: false },
      'forca-normal': { type: 'string', default: '2.4' },
      'rug-min': { type: 'string', default: '0.45' },
      'rug-max': { type: 'string', default: '0.92' },
      qualidade: { type: 'string', default: '92' },
    },
  });

  if (!values.entrada || !values.saida) {
    console.error(
      'Uso: node scripts/assets/gerar-mapas-pbr.mjs --modo ceu|pbr --entrada <png> --saida <arquivo-ou-dir> [--nome base]',
    );
    process.exit(2);
  }

  if (values.modo === 'ceu') {
    const out = await converterImagemWebp(resolve(values.entrada), resolve(values.saida), {
      largura: Number(values.largura),
      altura: Number(values.altura),
      qualidade: Number(values.qualidade),
    });
    console.log(JSON.stringify({ modo: 'ceu', arquivo: out }));
    return;
  }

  if (!values.nome) {
    throw new Error('--nome é obrigatório no modo pbr');
  }
  const arquivos = await gerarMapasPbr({
    entrada: resolve(values.entrada),
    dirSaida: resolve(values.saida),
    nomeBase: values.nome,
    tamanho: Number(values.tamanho),
    apenasNormal: Boolean(values['apenas-normal']),
    forcaNormal: Number(values['forca-normal']),
    rugMin: Number(values['rug-min']),
    rugMax: Number(values['rug-max']),
    qualidade: Number(values.qualidade),
  });
  console.log(JSON.stringify({ modo: 'pbr', arquivos }));
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  executarCli().catch((erro) => {
    console.error(erro instanceof Error ? erro.message : erro);
    process.exit(1);
  });
}
