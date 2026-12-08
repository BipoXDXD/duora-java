import assert from 'node:assert/strict';
import { existsSync, mkdtempSync, rmSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { pathToFileURL } from 'node:url';

import {
  converterImagemWebp,
  gerarMapasPbr,
  gerarNormalDeLuminancia,
  gerarRoughnessDeLuminancia,
} from './gerar-mapas-pbr.mjs';

const exigirFront = createRequire(new URL('../../frontend/package.json', import.meta.url));
const sharp = (await import(pathToFileURL(exigirFront.resolve('sharp')).href)).default;

test('gerarNormalDeLuminancia produz mapa neutro para superfície plana e inclinada para degrau', () => {
  const plano = Buffer.alloc(4 * 4 * 4, 128);
  const normalPlano = gerarNormalDeLuminancia(plano, 4, 4, 2.0);
  // Centro x=1, y=1 deve apontar em +Z (128, 128, 255)
  const idx = (1 * 4 + 1) * 4;
  assert.equal(normalPlano[idx], 128);
  assert.equal(normalPlano[idx + 1], 128);
  assert.equal(normalPlano[idx + 2], 255);

  const degrau = Buffer.alloc(4 * 4 * 4, 40);
  for (let y = 0; y < 4; y++) {
    for (let x = 2; x < 4; x++) {
      const i = (y * 4 + x) * 4;
      degrau[i] = 220;
      degrau[i + 1] = 220;
      degrau[i + 2] = 220;
      degrau[i + 3] = 255;
    }
  }
  const normalDegrau = gerarNormalDeLuminancia(degrau, 4, 4, 2.0);
  const borda = (1 * 4 + 1) * 4;
  assert.ok(normalDegrau[borda] < 120, `esperado componente X negativa na subida, veio ${normalDegrau[borda]}`);
});

test('gerarRoughnessDeLuminancia mapeia escuro para rugMax e claro para rugMin', () => {
  const raw = Buffer.from([
    0, 0, 0, 255,
    255, 255, 255, 255,
  ]);
  const rough = gerarRoughnessDeLuminancia(raw, 2, 1, 0.4, 0.9);
  assert.ok(rough[0] >= 228 && rough[0] <= 231); // ~0.9 * 255 = 229.5
  assert.ok(rough[4] >= 100 && rough[4] <= 104); // ~0.4 * 255 = 102
});

test('gerarMapasPbr e converterImagemWebp gravam arquivos WebP válidos na dimensão pedida', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'duora-pbr-'));
  try {
    const entradaPng = join(dir, 'fonte.png');
    await sharp({
      create: { width: 128, height: 128, channels: 4, background: { r: 160, g: 120, b: 90, alpha: 1 } },
    })
      .png()
      .toFile(entradaPng);

    const pbr = await gerarMapasPbr({
      entrada: entradaPng,
      dirSaida: dir,
      nomeBase: 'areia',
      tamanho: 256,
    });
    assert.equal(pbr.length, 3);
    for (const arq of pbr) {
      assert.ok(existsSync(arq));
      const meta = await sharp(arq).metadata();
      assert.equal(meta.format, 'webp');
      assert.equal(meta.width, 256);
      assert.equal(meta.height, 256);
    }

    const ceuWebp = join(dir, 'ceu.webp');
    await converterImagemWebp(entradaPng, ceuWebp, { largura: 320, altura: 180 });
    const metaCeu = await sharp(ceuWebp).metadata();
    assert.equal(metaCeu.format, 'webp');
    assert.equal(metaCeu.width, 320);
    assert.equal(metaCeu.height, 180);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});
