# Manifesto de assets

Masters ficam em `assets/source/`; exports usados pela página, em `src/main/resources/static/assets/`.
Padrão de exportação: imagens em WebP qualidade 88; áudio em MP3 192 kbps a 48 kHz.
Licenças: `CC BY 4.0` para assets gerados pelo autor (ver `LICENSE-ASSETS`), `Própria` para itens procedurais ou desenhados em código, SIL OFL 1.1 para as fontes.
Status: `PROVISÓRIO`, `Candidato a FINAL` (gerado, aguarda o aceite visual do dono) ou `FINAL`. Nenhum export provisório aparece na página.

## Cena

| Export | Origem | Ferramenta | Licença | Status |
|---|---|---|---|---|
| `cenarios/terraco/cena/terraco-{crepusculo,noite}-{900,1800,2700}.webp` | `source/blender/cena.py` (geometria procedural) | Blender 5.3, Cycles, câmera ortográfica; mestre em 2700 px reduzido pelo `cwebp` (2026-11-22) | Própria | Candidato a FINAL |
| `cenarios/terraco/cena/{telescopio-esq,telescopio-dir,banco,manta,radio,lanterna,garrafa}-{crepusculo,noite}-{900,1800,2700}.webp` | `source/modelos/*.glb` (Hi3D) importados pelo `cena.py`, malha reduzida a 8% | Hi3D (imagem Nano-Banana 2 → 3D v3.0, PBR) + Blender 5.3 | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL (aguarda aceite) |
| `cenarios/terraco/ceu/ceu-{crepusculo,noite}-{1280,2560}.webp` (1280×720 e 2560×1440, WebP q88, `source/ceu/exportar.sh`, 2026-11-22) | `source/ceu/ceu-{crepusculo,noite}-4k.png` | Tripo `chat_image_2.5_sunburst`, quality high (noite: texto→imagem; crepúsculo: edição da noite). Lua descida ~480 px no master por edição local (PIL), igual nas duas | CC BY 4.0 (gerado pelo autor no Tripo) | Candidato a FINAL |

### Exports 3D em tempo real — `terraco` (WebGL2 / Three.js, 2026-12-07)

| Export | Origem / Task ID | Ferramenta | Orçamento medido | Licença | Status |
|---|---|---|---|---|---|
| `cenarios/terraco/modelos/telescopio.glb` | `source/modelos/telescopio.glb` (`5f383de263694d8cb4f2eb5e2a3b234`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.790 tris, 1 draw call, 287,3 KB (294.216 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/terraco/modelos/banco.glb` | `source/modelos/banco.glb` (`78c7c23d5e5f4c8da932e882609657c9`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.800 tris, 1 draw call, 297,4 KB (304.504 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/terraco/modelos/manta.glb` | `source/modelos/manta.glb` (`c7ff06a295fc41de9972c732934e1ae9`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.800 tris, 1 draw call, 311,0 KB (318.508 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/terraco/modelos/radio.glb` | `source/modelos/radio.glb` (`46fb35db6ff44ca099e189ad6710c734`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.784 tris, 1 draw call, 299,9 KB (307.136 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/terraco/modelos/lanterna.glb` | `source/modelos/lanterna.glb` (`59aab75697574146958193e9674e7e02`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.800 tris, 1 draw call, 277,1 KB (283.784 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/terraco/modelos/garrafa.glb` | `source/modelos/garrafa.glb` (`c78c45b976c1455b9447f4797a692435`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.800 tris, 1 draw call, 233,6 KB (239.212 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/terraco/miniaturas/{telescopio,banco,manta,radio,lanterna,garrafa}.webp` | Modelos `.glb` do `terraco` | `capturar-miniaturas.mjs` (Playwright headless + Three.js + sharp) | 128×128 WebP q88 (1,9–4,9 KB cada) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/terraco/posters/poster-{crepusculo,noite}.webp` | `terraco/cena/cena3d.json` + `.glb`s | `capturar-miniaturas.mjs` (Playwright headless + Three.js + sharp) | 1280×720 WebP q88 (13,7 KB / 7,7 KB) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |

### Exports 3D em tempo real — `praia` (WebGL2 / Three.js, 2026-12-07)

| Export | Origem / Task ID | Ferramenta | Orçamento medido | Licença | Status |
|---|---|---|---|---|---|
| `cenarios/praia/modelos/cadeira.glb` | `source/modelos/praia-cadeira.glb` (img `141fccf838de489a9fceb4b9db953768`, 3D `47ddeaa8316c429bbb863890bbfa0d05`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.798 tris, 1 draw call, 256,2 KB (262.328 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/praia/modelos/fogueira.glb` | `source/modelos/praia-fogueira.glb` (img `ea16514b35924e23b098f4b1b0a02072`, 3D `78ab9f3f75ae4792ad0de81b26f88b1d`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.798 tris, 1 draw call, 261,5 KB (267.752 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/praia/modelos/guarda-sol.glb` | `source/modelos/praia-guarda-sol.glb` (v2, img `55a445825b81429998b307817e458843`, 3D `9ee876629c0d47b595d9e43856d410ec`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.800 tris, 1 draw call, 205,2 KB (210.084 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/praia/modelos/violao.glb` | `source/modelos/praia-violao.glb` (v3, img `d039c6be08404bc2bdc818669511ff30`, 3D `932a216f9c114866aa63e1891d4b8a4c`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.796 tris, 1 draw call, 329,7 KB (337.640 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/praia/modelos/cesta.glb` | `source/modelos/praia-cesta.glb` (img `85b453c0641143749544b886b384b39d`, 3D `fd6e4558b30e462e8cb302c252af638f`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 11.764 tris, 1 draw call, 565,6 KB (579.152 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/praia/modelos/tocha.glb` | `source/modelos/praia-tocha.glb` (v2, img `133e306bb92e4c8386a21733bbbbb60c`, 3D `da1b9d04b3b14ec290f001f941e14880`) | `Hi3D v3.0 + gltf-transform` (`otimizar-glb.mjs`, `KHR_mesh_quantization`, WebP 1024×1024) | 10.798 tris, 1 draw call, 290,8 KB (297.744 B) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/praia/miniaturas/{cadeira,fogueira,guarda-sol,violao,cesta,tocha}.webp` | Modelos `.glb` da `praia` | `capturar-miniaturas.mjs` (Playwright headless + Three.js + sharp) | 128×128 WebP q88 (1,7–6,0 KB cada) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |
| `cenarios/praia/posters/poster-{crepusculo,noite}.webp` | `praia/cena/cena3d.json` + `.glb`s | `capturar-miniaturas.mjs` (Playwright headless + Three.js + sharp) | 1280×720 WebP q88 (13,0 KB / 8,7 KB) | CC BY 4.0 (gerado pelo autor no Hi3D) | Candidato a FINAL |

### Gerações Hi3D (pela assinatura/OAuth)

| Asset | Tarefa de imagem (4 pts) | Tarefa 3D (45 pts) | Master local |
|---|---|---|---|
| Telescópio | `ebb36d800b0343f9b76f27bab0669d67` | `5f383de263694d8cb84f2eb5e2a3b234` | `source/referencias/telescopio-hi3d-ebb36d80.png`, `source/modelos/telescopio.glb` |
| Banco | `cc9a54a0b63e4d28849736cbb5e566a2` | `78c7c23d5e5f4c8da932e882609657c9` | `source/referencias/banco-hi3d-cc9a54a0.png`, `source/modelos/banco.glb` |
| Manta | `47ee75ce9615453785e6ada509929ba8` | `c7ff06a295fc41de9972c732934e1ae9` | `source/referencias/manta-hi3d-47ee75ce.png`, `source/modelos/manta.glb` |
| Rádio | `06dd8d7ecea6437b8374b98d9b7ac230` | `46fb35db6ff44ca099e189ad6710c734` | `source/referencias/radio-hi3d-06dd8d7e.png`, `source/modelos/radio.glb` |
| Lanterna | `89e9c8d1e74b414298e0e2f01368266b` | `59aab75697574146958193e9674e7e02` | `source/referencias/lanterna-hi3d-89e9c8d1.png`, `source/modelos/lanterna.glb` |
| Garrafa | `37627b37b75b43adbf71573742627d27` | `c78c45b976c1455b9447f4797a692435` | `source/referencias/garrafa-hi3d-37627b37.png`, `source/modelos/garrafa.glb` |

Total Hi3D: 6 × (4 + 45) = 294 pts. Total Tripo (céu): 2 × 40 = 80 créditos (tarefas `f6e4ca3f-10ac-4e86-8690-773002c81569` e `2be7bd5e-f7db-455d-b988-9805c4458647`; `source/ceu/tripo-*-task.json`).

Os GLBs têm ~48 MB (≈2 milhões de faces, texturas 8K) e ficam fora do Git (`.gitignore`). Para baixar de novo, use `get_task_outputs` no MCP do Hi3D com o ID da tarefa 3D e salve em `assets/source/modelos/<nome>.glb`. Sem o GLB, o `cena.py` volta ao prop procedural. Giros padrão: telescópio 90°, banco 180° (encosto para a câmera), demais 0°. A vela da lanterna vem apagada no modelo; o brilho noturno é um halo + poço de luz em CSS.
| `cenarios/terraco/cena/cena.json` | Gerado pelo mesmo script; medidas em px de referência (1800 de largura) e `variantes` | Blender | Própria | Gerado |
| `icone.svg` | Desenhado à mão (vetor) | — | Própria | Candidato a FINAL |

Larguras (2026-11-22): o `cena.py` renderiza uma vez na largura mestre (`DUORA_LARGURA`, padrão 2700) e exporta cada imagem em 900, 1800 e 2700 px (a largura do terraço da família; um prop da família 900 tem metade do tamanho da 1800). O recorte dos props cai na grade de 3 px do mestre, então as três famílias têm medidas exatas. A página escolhe a família pela largura do palco × densidade da tela (`escolherVariante` em `frontend/src/dominio/dados.ts`); o céu usa `image-set()` com 1280 (1x) e 2560 (2x).

Regenerar (sem créditos):

```sh
/Applications/Blender.app/Contents/MacOS/Blender -b -P assets/source/blender/cena.py -- "$PWD"
# DUORA_SO=terraco|banco|... renderiza só uma parte; DUORA_AMOSTRAS=32 acelera testes.
```

## Áudio

Gerado no ElevenLabs (flow `1v6oSiEKugInq7KOaP0r`, "Duora — Antes da primeira estrela (áudio)"), 4 variações por som; escolhidas por medição (loudness, LRA) e espectrograma. Montagem e normalização locais: `source/audio/montar.sh` (ffmpeg); todos os exports em MP3 192 kbps a 48 kHz. Licença: CC BY 4.0 (gerado pelo autor no ElevenLabs). Status: candidato a FINAL.

| Export | Bruto escolhido | Modelo | Geração | Tratamento |
|---|---|---|---|---|
| `cenarios/terraco/audio/ambiente.mp3` (60 s, loop, 192 kbps) | `brutos/trilha-1.mp3` + `brutos/amb-4.mp3` | `eleven_music_v2_5` (75 s, instrumental) + `eleven_text_to_sound_v3` (30 s, loop) | `fKL1ZLtQgXCJrs8Wozxw` + `NsfI9LaOcHiABvoptabd` | trilha recortada com crossfade de 4 s no laço; ambiência ~12 dB abaixo |
| `cenarios/terraco/audio/meteoro.mp3` (1,6 s, 192 kbps) | `brutos/met-2.mp3` | `eleven_text_to_sound_v3` | `aSb0KGD3NtHW5csUciBX` | −20 LUFS, fade de 0,35 s |
| `cenarios/terraco/audio/revelacao.mp3` (4 s, 192 kbps) | `brutos/rev-2.mp3` | `eleven_text_to_sound_v3` | `8JgqRj9O0Str52ENxIdK` | −20 LUFS, fade de 0,8 s |
| `cenarios/terraco/audio/radio-notas.mp3` (2,9 s, 192 kbps; 2026-11-22, cortado de 4 s para ficar abaixo de 3 s, WCAG 1.4.2, com aval do dono; fora do `assetsDoShell`: offline, falha em silêncio) | `brutos/radio-1.mp3` | `eleven_text_to_sound_v3` (4 s, prompt_influence 0,3; nó `qcXAVnGLeonKZqecO2wq`) | `BVbJgKOPqtoVSAGxa6ep` | −20 LUFS, corte em 2,9 s com fade de 0,6 s (`montar.sh`); licença CC BY 4.0 (gerado pelo autor no ElevenLabs); Candidato a FINAL |

Custo: 20 gerações = ~5.025 créditos ElevenLabs (trilhas 4 × 1.125; ambiência 4 × 100; meteoro 4 × 5; revelação 4 × 13; notas do rádio 4 × 13,3 = 53, em 2026-11-22). Os brutos não escolhidos ficam fora do Git.

### Áudio — `praia` (2026-12-07)

Gerado no ElevenLabs (`eleven_text_to_sound_v3`, flow `buJOIuVI6TIfCZWKrXkK`), brutos baixados em `assets/source/audio/brutos/praia-*.mp3` (fora do Git) e normalizados localmente com `ffmpeg` (`-ar 48000 -b:a 192k`, `-20 LUFS`). Licença: `CC BY 4.0 (gerado pelo autor no ElevenLabs)`. Status: `Candidato a FINAL`.

| Export | Bruto | Modelo | Geração | Orçamento medido / Tratamento |
|---|---|---|---|---|
| `cenarios/praia/audio/ambiente.mp3` | `brutos/praia-ambiente.mp3` | `eleven_text_to_sound_v3` | `Gd9RUrhQGzitIiPsIpHe` | 16,00 s (loop), 48 kHz, 192 kbps, 376,4 KB (385.389 B), −20,0 LUFS |
| `cenarios/praia/audio/onda.mp3` | `brutos/praia-onda.mp3` | `eleven_text_to_sound_v3` | `gCpPWI3FLInvx1614E7A` | 3,00 s, 48 kHz, 192 kbps, 71,5 KB (73.197 B), −20,0 LUFS, fade-in 0,05 s / fade-out 0,45 s |
| `cenarios/praia/audio/revelacao.mp3` | `brutos/praia-revelacao.mp3` | `eleven_text_to_sound_v3` | `JHVQFbp62CNdq88I1cSP` | 3,48 s, 48 kHz, 192 kbps, 82,7 KB (84.717 B), −20,0 LUFS, fade-out 0,70 s |
| `cenarios/praia/audio/violao-notas.mp3` | `brutos/praia-violao-notas.mp3` | `eleven_text_to_sound_v3` | `erpJQp6ZkXOwq7WwEMDE` | 2,48 s (`<= 2,9 s`, WCAG 1.4.2), 48 kHz, 192 kbps, 59,7 KB (61.101 B), −20,2 LUFS, fade-out 0,45 s |

## Fontes

| Export | Origem | Licença |
|---|---|---|
| `fonts/atkinson-next-{400,600}.woff2` | `@fontsource/atkinson-hyperlegible-next@5.3.0` (subconjunto latin) | SIL OFL 1.1 (`fonts/OFL-atkinson-hyperlegible-next.txt`) |
| `fonts/fraunces-600.woff2` | `@fontsource/fraunces@5.3.0` (subconjunto latin) | SIL OFL 1.1 (`fonts/OFL-fraunces.txt`) |

## Brief usado para os props (histórico)

Substituem os props low-poly mantendo câmera, luz e escala do `cena.py`. A ferramenta principal é o Hi3D (assinatura/OAuth), com imagem→3D a partir de um quadro de estilo. Fallback: Rodin Business, informando o custo antes. O GLB é importado no `cena.py` no lugar do construtor procedural.

- **Estilo:** miniatura de diorama, materiais táteis (madeira, latão, tecido, esmalte), formas simples e legíveis em 60 px de altura, sem texto nem logotipos, sem rostos.
- **Escala (m):** telescópio com tripé ~1,9 de altura; banco 1,6 × 0,5 × 0,95; manta 1,35 × 1,0 dobrada no chão, com almofada; rádio de válvula sobre caixote, conjunto ~0,85 de altura; lanterna de ferro e vidro ~0,95, com vela; garrafa térmica com duas xícaras sobre mesinha redonda, ~1,0.
- **Cores-guia:** tubo azul esmalte `#2E4A66` com latão `#C9A15A`; madeira `#A0703F`; manta vinho `#7E3B45` com faixas âmbar `#D9A441`; rádio creme `#E8DCC2`; garrafa verde-água `#6FA79A`.
- **Rejeitar:** perspectiva ou iluminação embutida, halos, deformações, aparência de clipart, objetos que não se distinguem no celular.
