# Manifesto de assets

Masters ficam em `assets/source/` (fora do Git); exports usados pela página, em `src/main/resources/static/assets/`.
Padrão de exportação (PR #10 AAA): texturas 2K PBR em WebP q92 (`2048×2048`), céus 4K reduzidos para `2560×1440` WebP q92, modelos 3D `Hi3D v3.0 Master` otimizados com `KHR_mesh_quantization` + `EXT_texture_webp` (2K WebP q92, **zero Blender**), miniaturas `256×256` WebP q92, posters `1920×1080` WebP q90, áudio em MP3 `192 kbps` a `48 kHz` (`-20 LUFS`).
Licenças: `CC BY 4.0` para assets gerados pelo autor (ver `LICENSE-ASSETS`), `Própria` para itens procedurais ou desenhados em código, SIL OFL 1.1 para as fontes.
Status: `PROVISÓRIO`, `Candidato a FINAL` (gerado, aguarda o aceite visual do dono) ou `FINAL`. Nenhum export provisório aparece na página.

---

## Céus 4K e Texturas 2K PBR — `terraco` e `praia` (Tripo `chat_image_2.5_sunburst`, 2026-12-08)

Gerados no Tripo Studio (`chat_image_2.5_sunburst`, `quality: "max"`) em `3840×2160` (céus) e `2048×2048` (mapas contínuos), exportados e convertidos em albedo + normal map tangente (Sobel) + roughness map por `scripts/assets/gerar-mapas-pbr.mjs`.

| Export | Origem / Task ID Tripo | Dimensão / Formato | Tamanho medido | Licença | Status |
|---|---|---|---|---|---|
| `cenarios/terraco/texturas/ceu-noite.webp` | `terraco-ceu-noite-4k.png` (`b43adc38-d429-4543-84aa-5b0e1a7d909a`) — usado em montagem e revelação (diurno descartado) | 2560×1440 WebP q92 | 729,8 KB (747.366 B) | CC BY 4.0 | FINAL |
| `cenarios/terraco/texturas/piso{,-normal,-roughness}.webp` | `terraco-piso-2k.png` (`adcc0d5c-2bb5-47ee-9a0f-8b4c1a9ffdee`) | 2048×2048 WebP q92 | 1.727,7 / 2.757,9 / 692,4 KB | CC BY 4.0 | FINAL |
| `cenarios/terraco/texturas/mureta{,-normal,-roughness}.webp` | `terraco-mureta-2k.png` (`a0c69798-bf78-4e33-a23f-cf49bbb5fea6`) | 2048×2048 WebP q92 | 1.498,3 / 2.404,8 / 338,4 KB | CC BY 4.0 | FINAL |
| `cenarios/praia/texturas/ceu-noite.webp` | `praia-ceu-noite-4k.png` (`0bf973a6-69a2-46a1-a7d9-abd07ebe62de`) — pôr do sol vermelho em montagem e revelação (diurno descartado) | 2560×1440 WebP q92 | 803,9 KB (823.190 B) | CC BY 4.0 | FINAL |
| `cenarios/praia/texturas/areia{,-normal,-roughness}.webp` | `praia-areia-2k.png` (`d1de4d1d-1d30-44d9-ad83-d8d0abd71822`) | 2048×2048 WebP q92 | 2.145,7 / 2.955,8 / 612,3 KB | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/texturas/deck{,-normal,-roughness}.webp` | `praia-deck-2k.png` (`71a784ba-e7ea-4584-a21c-7d75743b42ca`) | 2048×2048 WebP q92 | 1.625,6 / 2.570,3 / 524,8 KB | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/texturas/agua-normal.webp` | `praia-agua-height-2k.png` (`ff6d1c6e-2a99-40d9-81a0-4d518723b27a`) | 2048×2048 WebP q92 | 2.084,0 KB (2.134.030 B) | CC BY 4.0 | Candidato a FINAL |

---

## Modelos 3D em tempo real — WebGL2 / Three.js (`Hi3D v3.0 Master` + `GPT Image 2.6 Sunburst`, 2026-12-08)

Todos otimizados localmente via `scripts/assets/otimizar-glb.mjs` (`@gltf-transform/cli`, `KHR_mesh_quantization` + `EXT_texture_webp` 2048×2048 q92, **zero Draco/Meshopt WASM**).

### `terraco`

| Export | Origem / Task ID Hi3D (img → 3D Master) | Orçamento medido | Licença | Status |
|---|---|---|---|---|
| `cenarios/terraco/modelos/telescopio.glb` | `source/modelos/telescopio.glb` (`ebb36d800b0343f9b76f27bab0669d67` → `5f383de263694d8cb4f2eb5e2a3b234`) | 25.196 tris, 1 draw call, 1.009,8 KB (1.034.036 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/terraco/modelos/banco.glb` | `source/modelos/banco.glb` (`cc9a54a0b63e4d28849736cbb5e566a2` → `78c7c23d5e5f4c8da932e882609657c9`) | 25.200 tris, 1 draw call, 981,9 KB (1.005.480 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/terraco/modelos/manta.glb` | `source/modelos/manta.glb` (`47ee75ce9615453785e6ada509929ba8` → `c7ff06a295fc41de9972c732934e1ae9`) | 25.200 tris, 1 draw call, 1.152,7 KB (1.180.324 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/terraco/modelos/radio.glb` | `source/modelos/radio.glb` (`06dd8d7ecea6437b8374b98d9b7ac230` → `46fb35db6ff44ca099e189ad6710c734`) | 25.192 tris, 1 draw call, 964,3 KB (987.464 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/terraco/modelos/lanterna.glb` | `source/modelos/lanterna.glb` (`89e9c8d1e74b414298e0e2f01368266b` → `59aab75697574146958193e9674e7e02`) | 25.196 tris, 1 draw call, 930,6 KB (952.976 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/terraco/modelos/garrafa.glb` | `source/modelos/garrafa.glb` (`37627b37b75b43adbf71573742627d27` → `c78c45b976c1455b9447f4797a692435`) | 25.200 tris, 1 draw call, 776,7 KB (795.352 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/terraco/modelos/vaso-oliveira.glb` *(ambiente)* | `source/modelos/terraco-vaso-oliveira.glb` (`9bbe430b179b46b8bad70a891bd85c06` → `020e32580e244155b9d7422694cf6a05`) | 43.148 tris, 1 draw call, 2.054,0 KB (2.103.304 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/terraco/modelos/vaso-lavanda.glb` *(ambiente)* | `source/modelos/terraco-vaso-lavanda.glb` (`9c0b0eb22b874329afa519647e607f15` → `2bce204a73e3471f986969296b0c30d7`) | 25.020 tris, 1 draw call, 1.252,9 KB (1.282.980 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/terraco/miniaturas/{telescopio,banco,manta,radio,lanterna,garrafa}.webp` | `capturar-miniaturas.mjs` (Playwright headless + `RoomEnvironment` IBL + sharp) | 256×256 WebP q92 (6,9–14,3 KB cada) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/terraco/posters/poster-{crepusculo,noite}.webp` | `capturar-miniaturas.mjs` (Playwright headless + Motor 3D AAA) | 1920×1080 WebP q90 (349,7 KB / 325,6 KB) | CC BY 4.0 | FINAL |

### `praia`

| Export | Origem / Task ID Hi3D (`GPT Image 2.6 Sunburst` → `Hi3D v3.0 Master`) | Orçamento medido | Licença | Status |
|---|---|---|---|---|
| `cenarios/praia/modelos/cadeira.glb` | `source/modelos/praia-cadeira-v2.glb` (`a85065c554d74fec8e98cc64067c8ee2` → `991fbd97b91441b68cf3afda32497ebd`) | 25.200 tris, 1 draw call, 863,3 KB (884.024 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/modelos/fogueira.glb` | `source/modelos/praia-fogueira-v2.glb` (`8a78f68bb2a74c598bc312743ce9aaaa` → `1fb2859ed8764424b362e869fd5c749c`) | 25.174 tris, 1 draw call, 1.469,6 KB (1.504.904 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/modelos/guarda-sol.glb` *(aberto)* | `source/modelos/praia-guarda-sol-v3.glb` (`6a3c17e2beb74ea5989f0290f9649907` → `c32e7a135b614271804973c09e675dc8`) | 25.184 tris, 1 draw call, 949,3 KB (972.044 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/modelos/violao.glb` | `source/modelos/praia-violao-v4.glb` (`05124ccc80ee4491868e016580a059cd` → `0019c1adbe904a2cb3c2896263eb4f8b`) | 25.192 tris, 1 draw call, 1.100,0 KB (1.126.448 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/modelos/cesta.glb` | `source/modelos/praia-cesta-v2.glb` (`7676d36651244192beba753cb7c480df` → `2832dec0351f4d4098dca6b27878b990`) | 43.804 tris, 1 draw call, 2.390,2 KB (2.447.560 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/modelos/tocha.glb` | `source/modelos/praia-tocha-v3.glb` (`be73ca0a5b4a49d98a29244b49017545` → `8cdd571c0f0340e899c5a8bc8a4faab5`) | 25.198 tris, 1 draw call, 1.064,8 KB (1.090.352 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/modelos/palmeira.glb` *(ambiente)* | `source/modelos/praia-palmeira-v2.glb` (`3be2612ea286453ea7f20796df761f6a` → `1920306a2f79420a875f0bfd830c7af9`) | 43.162 tris, 1 draw call, 1.749,6 KB (1.791.568 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/modelos/rocha.glb` *(ambiente)* | `source/modelos/praia-rocha.glb` (`852908e06f86430388dc76ce5275e6d0` → `16f3d8e79dcf40008b65560126ed324e`) | 25.156 tris, 1 draw call, 1.320,9 KB (1.352.616 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/modelos/tronco.glb` *(ambiente)* | `source/modelos/praia-tronco.glb` (`17889e078f144e68a4aa1ca48dfd89dc` → `38248ee6d3ea4a69ad67ce98de2e8380`) | 45.980 tris, 1 draw call, 2.118,5 KB (2.169.344 B) | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/miniaturas/{cadeira,fogueira,guarda-sol,violao,cesta,tocha}.webp` | `capturar-miniaturas.mjs` (Playwright headless + `RoomEnvironment` IBL + sharp) | 256×256 WebP q92 | CC BY 4.0 | Candidato a FINAL |
| `cenarios/praia/posters/poster-{crepusculo,noite}.webp` | `capturar-miniaturas.mjs` (Playwright headless + Motor 3D AAA) | 1920×1080 WebP q90 (642,2 KB / 609,2 KB) | CC BY 4.0 | FINAL |

---

## Áudio

### `terraco` (ElevenLabs flows `1v6oSiEKugInq7KOaP0r` e `jD5gFUABiIDG8MyYP5sC`, 2026-12-08)

Variações auditadas por audição direta, medição (`loudness`, `LRA`) e adequação ao clima noturno d'**O Terraço Estrelado** (descartado antigo `radio-1` por conter ruído de pássaros/estática; substituído por Rhodes lo-fi limpo via `jD5gFUABiIDG8MyYP5sC`). Normalização local em `ffmpeg` (`48 kHz`, `192 kbps`, `-20 LUFS`). Licença: `CC BY 4.0 (gerado pelo autor no ElevenLabs)`. Status: `FINAL`.

| Export | Bruto escolhido | Modelo | Geração | Tratamento / Tamanho medido |
|---|---|---|---|---|
| `cenarios/terraco/audio/ambiente.mp3` | `brutos/trilha-1.mp3` + `brutos/amb-4.mp3` | `eleven_music_v2_5` (75 s, piano contemplativo) + `eleven_text_to_sound_v3` (30 s, brisa noturna) | `fKL1ZLtQgXCJrs8Wozxw` + `NsfI9LaOcHiABvoptabd` | 60 s loop (crossfade 4 s), ambiência −12 dB; 1.407,4 KB (1.441.196 B) |
| `cenarios/terraco/audio/meteoro.mp3` | `brutos/met-2.mp3` | `eleven_text_to_sound_v3` | `aSb0KGD3NtHW5csUciBX` | 1,60 s, −20,2 LUFS, fade 0,35 s; 38,9 KB (39.788 B) |
| `cenarios/terraco/audio/revelacao.mp3` | `brutos/rev-2.mp3` | `eleven_text_to_sound_v3` | `8JgqRj9O0Str52ENxIdK` | 4,00 s, −18,3 LUFS, fade 0,8 s; 95,1 KB (97.388 B) |
| `cenarios/terraco/audio/radio-notas.mp3` | `brutos/radio-v2-d28FVbc5.mp3` | `eleven_text_to_sound_v3` | `d28FVbc5Tz25aGXhYPkL` | 2,85 s (`<= 2,9 s`, WCAG 1.4.2), −20,2 LUFS; 68,1 KB (69.741 B) |

### `praia` (ElevenLabs flow `SD0Jx2aJQ9M4ubOK7yrz`, 2026-12-08)

Trilha violão + mar selecionada por audição direta para o clima carmesim crepuscular d'**O Pôr do Sol Vermelho** (`BzA5oRvN4Nyzhvsg5gkY` — violão nylon intimista e lento + pad quente, combinado a ondas costeiras `ixN7cSly8CxGSUtBF4Li` a −10 dB) e 3 SFX em `eleven_text_to_sound_v3`, mixados e normalizados localmente com `ffmpeg` (`48 kHz`, `192 kbps`). Licença: `CC BY 4.0 (gerado pelo autor no ElevenLabs)`. Status: `FINAL`.

| Export | Origem / Geração ElevenLabs | Modelo | Tratamento / Orçamento medido |
|---|---|---|---|
| `cenarios/praia/audio/ambiente.mp3` | `BzA5oRvN4Nyzhvsg5gkY` (violão intimista) + `ixN7cSly8CxGSUtBF4Li` (ondas −10 dB) | `eleven_music_v2_5` + `eleven_text_to_sound_v3` | 60,0 s (loop crossfade 4 s), −20,8 LUFS; 1.407,4 KB (1.441.197 B) |
| `cenarios/praia/audio/onda.mp3` | `L8ZDYneBffUYwW9rPNQI` | `eleven_text_to_sound_v3` | 3,00 s, −16,9 LUFS; 71,5 KB (73.197 B) |
| `cenarios/praia/audio/revelacao.mp3` | `cD5nXXQxW4shJ8WT5IYn` | `eleven_text_to_sound_v3` | 3,60 s, −17,3 LUFS; 85,5 KB (87.597 B) |
| `cenarios/praia/audio/violao-notas.mp3` | `R20wVJhMMYSkoBxADjxb` | `eleven_text_to_sound_v3` | 2,56 s (`<= 2,9 s`, WCAG 1.4.2), −20,2 LUFS; 61,4 KB (62.829 B) |

---

## Fontes e Ícone

| Export | Origem | Licença |
|---|---|---|
| `fonts/atkinson-next-{400,600}.woff2` | `@fontsource/atkinson-hyperlegible-next@5.3.0` (subconjunto latin) | SIL OFL 1.1 (`fonts/OFL-atkinson-hyperlegible-next.txt`) |
| `fonts/fraunces-600.woff2` | `@fontsource/fraunces@5.3.0` (subconjunto latin) | SIL OFL 1.1 (`fonts/OFL-fraunces.txt`) |
| `icone.svg` | Desenhado à mão (vetor) | Própria (`Candidato a FINAL`) |
