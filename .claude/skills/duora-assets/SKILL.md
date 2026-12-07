---
name: duora-assets
description: Use ao gerar, otimizar, trocar, retocar ou reexportar qualquer asset 3D, 2D ou sonoro do Duora (modelos .glb, miniaturas de inventário, posters de fallback, céus/skyboxes, trilhas, ambiências e efeitos sonoros).
---

# Assets do Duora (Pipeline WebGL2 / Three.js — ZERO Blender)

## Visão geral e regra absoluta

**ZERO Blender:** é proibido usar `Blender.app`, scripts Python de cena (`cena.py`) ou qualquer ferramenta `hi3d-studio:blender_*`. Todo o pipeline de assets do Duora usa **Three.js + WebGL2** em tempo real no cliente, com modelos `.glb` gerados em nuvem pelo **Hi3D (`hi3d-studio`)**, otimizados localmente via **`gltf-transform`**, imagens 2D pelo **Tripo (`tripo-studio`)** e áudios pelo **ElevenLabs (`elevenlabs`)**.

Todo asset servido pela página sai de um master versionado (ou baixável por `task_id` documentado) por um pipeline local reprodutível, em formato único por tipo, e fica registrado em `assets/manifest.md`.

## Formatos obrigatórios (sem exceção)

| Tipo | Formato do export | Orçamento / Padrão | Onde |
|---|---|---|---|
| Modelo 3D (prop) | **GLB** (`EXT_mesh_quantization`, zero WASM/Draco/Meshopt) | `<= 12k tris`, `<= 600 KB`, texturas WebP max `1024×1024`, pivô na base (`y = 0`), escala em metros | `src/main/resources/static/assets/cenarios/<id>/modelos/<prop>.glb` |
| Miniatura de inventário | **WebP qualidade 88** | `128×128`, gerada via `scripts/assets/capturar-miniaturas.mjs` (Playwright headless) | `src/main/resources/static/assets/cenarios/<id>/miniaturas/<prop>.webp` |
| Poster de fallback / Céu 2D | **WebP qualidade 88** | Nunca PNG ou JPEG; posters gerados do preview WebGL headless (`crepusculo` e `noite`) | `src/main/resources/static/assets/cenarios/<id>/{posters,ceu}/` |
| Áudio | **MP3 192 kbps, 48 kHz** | Normalizado em `-20 LUFS` via `ffmpeg -ar 48000 -b:a 192k`; notas curtas `<= 2,9 s` (WCAG 1.4.2) | `src/main/resources/static/assets/cenarios/<id>/audio/` |
| Vetor | **SVG** desenhado à mão | Sem dependências externas | `src/main/resources/static/assets/` |

## Fontes de geração na nuvem

| Tipo | Ferramenta | Observação |
|---|---|---|
| Modelo 3D | MCP `hi3d-studio` (nuvem: `text_to_3d`, `image_to_3d`, `retexture_model`, `retopology`, `convert_mesh`, `download_asset`) | Masters salvos em `assets/source/modelos/<nome>.glb` (fora do Git). **Proibido** chamar `hi3d-studio:blender_*`. |
| Imagem 2D (skybox, textura, referência) | MCP `tripo-studio` (`tripo_generate_image`, `tripo_studio_upscale_image`, `tripo_download`) | Consultar `tripo_plan` e confirmar créditos com o dono antes de gerar. |
| Áudio (ambiência, SFX, notas) | MCP `elevenlabs` | Brutos escolhidos em `assets/source/audio/brutos/`; sempre passar pelo `ffmpeg`. |

## Decisão: ajuste local ou geração na nuvem?

Gere na nuvem **apenas** quando o objeto, textura ou som não existir em nenhum master. Ajustes de iluminação, temperatura de cor, atmosfera, ângulo, posição, escala, rotação, shader de água/estrelas/fogo, fade ou volume são feitos **localmente** sem gastar créditos:

- **Iluminação, atmosfera, câmera, escala e posição 3D:** edite `cena3d.json` ou os módulos de cena em `frontend/src/motor3d/cenas/`.
- **Otimização e compressão de `.glb`:** rode `node scripts/assets/otimizar-glb.mjs` (usa `@gltf-transform/core`, `@gltf-transform/extensions`, `@gltf-transform/functions`: `prune`, `dedup`, `weld`, `simplify`, `quantize` via `EXT_mesh_quantization`, resize/WebP `<= 1024×1024`, normalização de pivô em `y = 0` e relatório de triângulos/bytes).
- **Miniaturas e posters de fallback:** rode `node scripts/assets/capturar-miniaturas.mjs` (Playwright headless sobre o renderer WebGL real).
- **Áudio:** ajuste `assets/source/audio/montar.sh` (`ffmpeg -ar 48000 -b:a 192k`) e reexporte.

Nunca edite o `.webp`, `.glb` ou `.mp3` exportado diretamente fora do pipeline — toda saída deve ser reprodutível a partir do master.

## Inspeção visual obrigatória

- Sempre inspecione resultados em **Playwright headless** (desktop `1440×900` e mobile `390×844`) — **nunca** abra janelas visíveis de navegador sem pedido explícito do dono.
- Ao trocar ou adicionar qualquer arquivo em `src/main/resources/static/`, confirme que ele está fora do precache do shell quando pertencer a `/assets/cenarios/<id>/` e rode `./mvnw -q verify` para validar `ServiceWorkerVersaoTest`, `ShellDoServiceWorkerTest` e `AtributosDoGitTest`.

## Verificação do formato

```sh
npx @gltf-transform/cli inspect src/main/resources/static/assets/cenarios/terraco/modelos/lanterna.glb
file src/main/resources/static/assets/cenarios/terraco/miniaturas/lanterna.webp # RIFF ... Web/P image
ffprobe -v error -show_entries stream=codec_name,sample_rate,bit_rate -of csv=p=0 \
  src/main/resources/static/assets/cenarios/terraco/audio/meteoro.mp3          # mp3,48000,192000
```

## Manifesto (obrigatório)

Todo asset novo ou atualizado recebe ou atualiza sua linha em `assets/manifest.md` **no mesmo commit** do export, contendo:
- **fonte:** ferramenta e modelo (ex.: `Hi3D v3.0 + gltf-transform`, `Tripo`, `eleven_text_to_sound_v3`);
- **task id** de cada geração na nuvem;
- **data** (`AAAA-MM-DD`);
- **orçamento medido** (triângulos e tamanho em KB para `.glb`, dimensões para `.webp`, duração/LUFS para `.mp3`);
- **licença:** `CC BY 4.0 (gerado pelo autor no <serviço>)`, `Própria` ou `SIL OFL 1.1`;
- **status:** `PROVISÓRIO` ou `Candidato a FINAL` (somente o dono promove a `FINAL`).

## Erros comuns

| Erro | Correção |
|---|---|
| Usar `Blender.app`, `cena.py` ou `hi3d-studio:blender_*` | Proibido: use `hi3d-studio` nuvem + `otimizar-glb.mjs` + Three.js |
| Usar Draco ou Meshopt nos `.glb` exportados | Proibido: exige WASM na CSP. Use `EXT_mesh_quantization` (`quantize`) + WebP + gzip HTTP |
| Exportar `.glb` acima de 12k tris ou 600 KB | Ajuste razão de `simplify` e limite texturas a `1024×1024` WebP em `otimizar-glb.mjs` |
| Usar PNG ou JPEG em miniaturas/posters | Sempre WebP qualidade 88 |
| Áudio fora do padrão 48 kHz / 192 kbps ou notas > 2,9 s | Passe por `ffmpeg -ar 48000 -b:a 192k` e corte notas abaixo de 3 s (WCAG 1.4.2) |
| Pular `assets/manifest.md` ou marcar `FINAL` sozinho | Preencha o manifesto completo com status `Candidato a FINAL` |
