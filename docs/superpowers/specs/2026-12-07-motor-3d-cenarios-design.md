# Especificação de Design — Motor 3D em Tempo Real (`terraco` + `praia`) e Remoção do Legado Blender (PR #10)

**Data:** 2026-12-07  
**Branch alvo:** `motor-3d-terraco-praia` (a partir da `main` `04c8f7684`, Flyway `v142`)  
**Escopo:** PR #10 — Motor de cenários 3D em tempo real (Three.js + WebGL2) com carregamento lazy + dois cenários completos e jogáveis (`terraco` e `praia`) + remoção integral do legado Blender.

---

## 1. Intenção e Contexto

Até o PR #9, o palco interativo do Duora dependia de sprites 2D pré-renderizados offline pelo Blender Cycles (`assets/source/blender/cena.py` gerando WebPs em 900/1800/2700 px para `crepusculo` e `noite` + `cena.json` com âncoras em pixels) e possuía apenas um cenário jogável no front (`terraco`), embora o backend (`CatalogoDeCenarios`, `SorteioDeCenario`, `EncontrosPrivados`, `CriarConvite`) já suportasse múltiplos cenários sorteáveis.

Este PR substitui definitivamente a renderização estática 2D por um **motor de cenários 3D em tempo real (Three.js + WebGL2)** isolado em chunk lazy (`motor-3d`), entrega **dois cenários completos e jogáveis (`terraco` e `praia`)**, habilita o sorteio e a escolha entre ambos, e remove completamente `assets/source/blender/` e os sprites 2D pré-renderizados legados.

---

## 2. Objetivos, Não-Objetivos e Anti-Objetivos

### Objetivos
1. Entregar o motor 3D `motor-3d` em **Three.js puro + WebGL2**, carregado sob demanda (lazy chunk), fora do JS inicial e fora da `casca-de-conta`.
2. Manter `TamanhoDoJsInicialTest` **`<= 102.400 bytes` (`100 KB`) gzip**.
3. Entregar dois cenários 3D completos, acessíveis e jogáveis ponta a ponta:
   - **`terraco` — Terraço das Estrelas Cadentes:** regras, peças, lugares, abertura `acender-junto`, revelação, meteoros, 12 relações, legenda e sons preservados, agora em cena 3D PBR em tempo real reutilizando e otimizando os 6 masters `.glb` locais.
   - **`praia` — Pôr do Sol na Praia:** novo cenário completo em `bipotheking.net.duora.game.Praia`, registrado em `CenariosConfig` e sorteável (`duora.cenarios.sorteaveis=terraco,praia`), com 6 novos `.glb` (Hi3D + `gltf-transform`), 4 novos áudios (ElevenLabs + `ffmpeg`), shader de mar, iluminação quente de pôr do sol → hora mágica, fogueira acesa e ondas na revelação.
4. Garantir **acessibilidade WCAG 2.2 AA** via overlay DOM semântico sincronizado por projeção 3D→2D (teclado, leitores de tela, foco preservado e alvos `>= 44 px` em desktop e mobile `390×844`).
5. Garantir **fallback 100% jogável** quando WebGL2 não estiver disponível ou ocorrer `webglcontextlost`, com recuperação automática em `webglcontextrestored`.
6. Manter **CSP estrita sem `'wasm-unsafe-eval'` fora de `/verificacao`** e zero CDNs externos.
7. Instrumentar **observabilidade sem PII** no backend (Micrometer + logs estruturados por cenário) e no front (`POST /api/metricas/cena` rate-limited).
8. Remover completamente `assets/source/blender/`, dependências do pipeline Blender e os sprites 2D pré-renderizados de `terraco/cena/*.webp`.

### Não-Objetivos
- Câmera orbit livre 360° (`OrbitControls`) ou zoom contínuo pelo usuário.
- Pós-processamento pesado (bloom multi-pass, SSAO, SSR) ou física Rapier3D.
- Avatares 3D humanos/personagens animados.
- Editor visual de cenários ou importação de assets em runtime por usuários.
- Dependência de CDNs ou serviços externos em runtime para modelos, texturas, decoders ou fontes.

### Anti-Objetivos (falhas proibidas mesmo se o app funcionar)
- Ultrapassar `102.400 B` gzip no JS inicial ou vazar `three` para `index` / `casca-de-conta`.
- Adicionar `'wasm-unsafe-eval'` na `CabecalhosDeSeguranca.CSP` global.
- Qualquer uso de `Blender.app`, `cena.py`, `hi3d-studio:blender_*` ou scripts Python de render offline.
- Introduzir ganchos globais (`window.__duora` etc.) no bundle de produção (proibido por `ChunksDoFrontTest`).
- Tela branca/preta ou bloqueio da partida quando WebGL2 falha ou é perdido.
- Flakiness em `VisualIT` / `ComparacaoVisualIT` por diferenças de GPU ou animações não congeladas; qualquer `skip` em testes.

---

## 3. Abordagens Avaliadas e Decisões Fechadas (`/grill-me` 1A–7A)

| Eixo | Alternativas consideradas | Decisão fechada | Trade-off e justificativa |
|---|---|---|---|
| **1. Motor & Câmera** | **A:** Three.js puro lazy (`motor-3d`) + câmera diorama 3/4 fixa com micro-parallax sutil (desligado em `reduced-motion`).<br>**B:** React Three Fiber + `OrbitControls`. | **A** | Preserva teto `<= 100 KB` gzip inicial, evita atrito R3F/React 19.3/TS 6/Vite 8 Rolldown, mantém botões do overlay DOM estáveis no mobile `390×844` e reaproveita os 6 `.glb` masters locais do terraço. |
| **2. Cenário `praia`** | **A:** Simétrico em zonas (`centro` `C1`/`C2`, `lateral` `L1`/`L2`/`R1`/`R2`), `cadeira` + `fogueira` obrigatórias no centro, `guarda-sol`/`violao`/`cesta`/`tocha` laterais, abertura `acender-junto` com tochas, pôr do sol → hora mágica, ondas + violão.<br>**B:** Topologia assimétrica sem abertura. | **A** | Reutiliza `Regras` e `DefinicaoDeAbertura` sem ramificações no núcleo Java puro; mantém compatibilidade com `duora.cenarios.abertura.maximo=PT0S` no E2E. |
| **3. Seleção, Sorteio e Rotas** | **A:** `duora.cenarios.sorteaveis=terraco,praia`; `/encontro` e `/` carregam dinamicamente o `cenario` vindo de `visao.cenario` (ou `?cenario=` na entrada anônima, padrão `terraco`); textos do inventário/cena lidos de `cenario.json`.<br>**B:** Seletor visual na entrada `/` anônima. | **A** | Ativa sorteio em `SorteioDeCenario` e escolha em `CriarConvite` sem quebrar fluxos nem layout histórico da tela de entrada anônima. |
| **4. Contrato 3D & Miniaturas** | **A:** Novo contrato `cena3d.json` validado em Valibot + miniaturas estáticas `128×128` WebP (`~4–8 KB`) em `miniaturas/<peca>.webp`.<br>**B:** Miniaturas renderizadas via offscreen WebGL em runtime. | **A** | Inventário abre instantaneamente, evita múltiplos contextos WebGL simultâneos e funciona integralmente no fallback sem WebGL2. |
| **5. Compressão `.glb` & CSP** | **A:** `gltf-transform` (`prune`, `dedup`, `weld`, `simplify`, `quantize` via `EXT_mesh_quantization` + WebP `<= 1024×1024`) + gzip HTTP.<br>**B:** Meshopt (exige `'wasm-unsafe-eval'`).<br>**C:** Draco (decoder pesado + worker/WASM). | **A** | Mantém CSP global livre de `'wasm-unsafe-eval'` (apenas `img-src 'self' data: blob:` e `connect-src 'self' blob:` para texturas embarcadas do `GLTFLoader`) e zero arquivos WASM/worker extras no SW. |
| **6. Fallback WebGL2 & Visual Gate** | **A:** Poster WebP estático + overlay DOM usando `fallback: { x, y }`; `VisualIT` com `prefers-reduced-motion: reduce` congelando `t = 0` + SwiftShader (`--use-gl=angle --use-angle=swiftshader --enable-unsafe-swiftshader`) + 28 referências (`22 terraco + 6 praia`) em `src/test/resources/visual/motor-3d/`.<br>**B:** Erro bloqueante sem WebGL2 ou sem baseline de `praia`. | **A** | Jogo 100% utilizável mesmo sem GPU/WebGL2; comparação visual determinística entre macOS (`xcode-27`) e Linux sem ganchos globais. |
| **7. Observabilidade & Limpeza** | **A:** Contadores Micrometer (`cenario`) + logs estruturados sem PII + `POST /api/metricas/cena` rate-limited + remoção total de `assets/source/blender/` e sprites 2D legados.<br>**B:** Apenas logs backend sem endpoint de cena. | **A** | Dá visibilidade real de falhas WebGL2, fallback e latência de carga de `.glb` em produção sem PII. |

---

## 4. Arquitetura do Motor 3D (`frontend/src/motor3d/`)

### 4.1 Fronteira e Carregamento Lazy
- O bundle inicial (`inicio.tsx`, `App.tsx`, `TelaDoEncontro.tsx`, `Cena.tsx`) **não** importa `three` estaticamente.
- `Cena.tsx` realiza `import("../motor3d/criarMotor3D")` de forma assíncrona dentro de `useEffect` (ou helper dedicado `carregarMotor3D()`), mantendo um canvas `<canvas className="canvas-3d">` e a camada de fallback `<img className="poster-fallback">`.
- `vite.config.ts` define o grupo `motor-3d` em `build.rolldownOptions.output.codeSplitting.groups` capturando `node_modules/three/` e `src/motor3d/` (`includeDependenciesRecursively: false`), garantindo:
  - `TamanhoDoJsInicialTest <= 102.400 B` gzip.
  - Nenhum ciclo entre o chunk da aplicação e `motor-3d`.
  - Teto explícito do chunk `motor-3d`: **`<= 750 KB` sem gzip** (`<= 190 KB` gzip), validado em `ChunksDoFrontTest`.

### 4.2 Interface Imperativa `MotorCena3D`
Evolução da interface `CenaImperativa` (`frontend/src/motor3d/tipos.ts`):
```ts
export interface OpcoesMotor3D {
  conteiner: HTMLElement;
  camadaPecas: HTMLElement;
  camadaLugares: HTMLElement;
  cenario: CenarioFront;
  momentoInicial: Momento;
  ladoEventoInicial: string | null;
  movimentoReduzido: () => boolean;
  aoEscolherPeca: (peca: string, minha: boolean) => void;
  aoEscolherLugar: (lugar: string, bloqueio: string | null) => void;
  aoTocarAbertura: () => void;
  aoEventoPeriodico: () => void;
  aoMudarEstadoWebGL?: (estado: EstadoWebGL) => void;
}

export interface MotorCena3D {
  desenhar(visao: Visao, marcas: MarcasDaCena): void;
  atualizarMomento(momento: Momento): void;
  atualizarLadoEvento(lado: string | null): void;
  limpar(): void;
  focarPrimeiroLugar(): boolean;
  focarPeca(peca: string): boolean;
  destruir(): void;
}
```

### 4.3 Loop de Render, Determinismo e Ciclo de Vida
- **Game/Render Loop fora do React:** gerenciado exclusivamente em `criarMotor3D.ts`. Zero `useState` dentro de ticks `requestAnimationFrame`.
- **Render sob demanda vs contínuo:**
  - Quando `movimentoReduzido()` é `true`: **sem animação contínua** (`t = 0` fixo para shaders, partículas, ondas, chama, meteoros estáticos e parallax `0,0`). O renderer desenha exatamente 1 frame a cada alteração de estado (`desenhar`, `atualizarMomento`, `atualizarLadoEvento`, `resize`, carga de `.glb`) e pausa o loop.
  - Quando `movimentoReduzido()` é `false`: render contínuo a até 60 fps enquanto houver animação ativa (abertura acesa, transição de momento, água/chama/vapor/meteoros na revelação ou suavização de micro-parallax), encerrando automaticamente quando o motor é destruído ou a aba fica oculta (`document.visibilityState === "hidden"`).
- **Sinal de prontidão (`data-cena-pronta` / `.ceu-pintado`):**
  - Somente após todas as malhas `.glb` obrigatórias/visíveis (ou pré-carga do cenário) terminarem e o **primeiro frame real** ser renderizado no WebGL2 (ou poster carregado no fallback), o `Cena.tsx` notifica o pai para marcar `.app.ceu-pintado` e `data-cena-pronta="true"` no palco.
- **Race Conditions & `dispose()`:**
  - Toda carga assíncrona (`GLTFLoader.loadAsync`) verifica flag `destruido` ao resolver; se o componente desmontou (ex.: React `StrictMode` ou troca de cenário), descarta a cena carregada imediatamente sem acoplar à cena antiga.
  - `destruir()` cancela `requestAnimationFrame`, desconecta `ResizeObserver`, remove listeners de ponteiro/`webglcontextlost`/`webglcontextrestored`, percorre a árvore Three.js chamando `geometry.dispose()`, `material.dispose()`, `texture.dispose()` em todas as texturas e `PMREMGenerator`/`renderTarget.dispose()`, e chama `renderer.dispose()`.

### 4.4 Overlay DOM Semântico Sincronizado (Projeção 3D→2D) e Acessibilidade
- Os botões interativos (`button.peca`, `button.lugar`, `button.botao-lanterna`) e marcas visuais (`selo`, `selo-sinal`, `selo-mudou`, `anel-destaque`, `lugar-sugerido`) continuam como elementos DOM reais sobre o canvas (`camadaPecas`, `camadaLugares`), **não** sprites clicáveis apenas no canvas.
- Em modo WebGL2, `projecao.ts` projeta a âncora 3D `[x, y + alturaAncora, z]` de cada lugar/peça com `Vector3.project(camera)` e converte para `%` de `left` e `top` da camada; as caixas de hit-area mantêm tamanho mínimo `>= 44×44 px` e `lembrarFoco` preserva o foco após redesenho.
- Em modo fallback (sem WebGL2 ou durante `webglcontextlost`), o poster WebP do momento (`crepusculo` / `noite`) preenche o palco com `object-fit: cover` e `projecao.ts` usa as coordenadas normalizadas `fallback: { x, y }` de `cena3d.json`, mantendo 100% das interações, miniaturas das peças colocadas sobre o poster, foco por teclado e leitores de tela.

### 4.5 Orçamentos 3D Rígidos
- **Triângulos por prop `.glb`:** `<= 12.000` tris.
- **Tamanho por prop `.glb`:** `<= 600 KB` (alvo `150–450 KB`).
- **Texturas embarcadas:** max `1024×1024`, formato **WebP** (`EXT_texture_webp`).
- **Cena completa:** `<= 70.000` tris totais e `<= 30` draw calls por frame.
- **Pixel ratio:** `Math.min(window.devicePixelRatio || 1, 2)`.
- **Shadow maps:** `PCFSoftShadowMap`, `1024×1024` (ou `512×512` em mobile `< 640 px`) em uma única luz direcional principal que projeta sombras (`castShadow`), evitando sombras caras em múltiplas `PointLight`s.

---

## 5. Especificação dos Dois Cenários

### 5.1 `terraco` — Terraço das Estrelas Cadentes
- **Domínio Java (`Terraco.java`):** inalterado (`id = "terraco"`, `nome = "Terraço das Estrelas Cadentes"`, `C1/C2/L1/L2/R1/R2`, `telescopio`, `manta`, `radio`, `banco`, `lanterna`, `garrafa`, `acender-junto`, `desfecho` com `secundariaA`, `secundariaB`, `ladoTelescopio`).
- **Modelos `.glb`:** 6 props otimizados em `static/assets/cenarios/terraco/modelos/{telescopio,manta,radio,banco,lanterna,garrafa}.glb` a partir dos masters existentes em `assets/source/modelos/`.
  - `telescopio` gira dinamicamente em `C1` (apontando para a esquerda do céu) e `C2` (apontando para a direita), via `rotacaoPorLugar` no `cena3d.json`, eliminando a necessidade de dois modelos separados.
- **Cenário 3D procedural (`terraco.ts`):**
  - Piso de terraço em pedra/madeira com mureta baixa e guarda-corpo metálico.
  - Horizonte urbano distante em silhuetas 3D de edifícios com pontos/janelas emissivas que acendem no momento `noite`.
  - Skydome shader gradiente (`crepusculo`: azul crepuscular com faixa âmbar no horizonte → `noite`: azul-marinho profundo), estrelas 3D (`Points` determinísticas com seed fixa) e lua suave.
  - Abertura `acender-junto`: duas lanternas em escala `0.5` posicionadas em `L2` e `R2`, com ponto de luz quente ao acender e tremor sutil se apenas uma tocou.
  - Revelação (`noite`): luzes `PointLight` quentes na lanterna (com chama/halo em billboard/partícula e tremor suave), glow da manta/banco, vapor em partículas subindo da tampa da garrafa, notas musicais visuais/áudio no rádio (`radio-notas.mp3`) e **4 meteoros 3D com rastro luminoso** cruzando o lado correspondente a `ladoTelescopio` (congelados em posições fixas quando `movimentoReduzido()` está ativo).
- **Áudio:** preservados os 4 arquivos existentes em `static/assets/cenarios/terraco/audio/{ambiente,meteoro,revelacao,radio-notas}.mp3`.

### 5.2 `praia` — Pôr do Sol na Praia
- **Domínio Java (`Praia.java`):** novo cenário em `bipotheking.net.duora.game`:
  - `ID = "praia"`, `nome = "Pôr do Sol na Praia"`.
  - `CENTRO = new Zona("centro")`, `LATERAL = new Zona("lateral")`.
  - Lugares: `C1`, `C2` (`CENTRO`) e `L1`, `L2`, `R1`, `R2` (`LATERAL`).
  - Peças:
    - Assento A: `cadeira` (`CENTRO`, `obrigatoria = true`), `guarda-sol` (`LATERAL`, `false`), `violao` (`LATERAL`, `false`).
    - Assento B: `fogueira` (`CENTRO`, `obrigatoria = true`), `cesta` (`LATERAL`, `false`), `tocha` (`LATERAL`, `false`).
  - Regras: `limiteAntesDoParceiro = 1`, `duracaoSinal = Duration.ofSeconds(20)`, `pecasPorPessoaCompleta = 2`.
  - Abertura: `Optional.of(new DefinicaoDeAbertura("acender-junto", Duration.ofSeconds(5), Duration.ofSeconds(90)))` — registrada em `CenariosConfig` aplicando `duora.cenarios.abertura.maximo` igual ao `terraco`.
  - Desfecho (`Praia::desfecho`): chaves `secundariaA`, `secundariaB` e `ladoCadeira` (`"esquerdo"` quando `cadeira` em `C1`, `"direito"` em `C2`).
- **Legenda e 12 Relações (`praia/cenario.json`):**
  - Título: `"Um fim de tarde de {secundariaA.nomeMinusculo} e {secundariaB.nomeMinusculo}"`.
  - Texto: `"A cadeira de {nomeA} fica virada para o mar do lado {ladoCadeira}, onde as ondas quebram na areia. {nomeA} trouxe {secundariaA.artigo}; {nomeB}, a fogueira e {secundariaB.artigo}."`
  - `raioPerto: 2.0`, 12 pares cobrindo todas as combinações `(guarda-sol|violao) × (fogueira|cesta|tocha)` e `(cadeira) × (fogueira|cesta|tocha)` + `(guarda-sol, cadeira)` e `(violao, cadeira)`... *(exatamente os 12 pares análogos ao terraço: 2 secundárias A × 2 secundárias B = 4, 2 secundárias A × obrigatória B = 2, 2 secundárias B × obrigatória A = 2, mais 4? Nota: no `terraco/cenario.json` são 4 pares `(secA, obligB/secB)`? Conferindo: `{manta,banco}, {radio,banco}, {lanterna,telescopio}, {garrafa,telescopio}, {manta,telescopio}, {radio,telescopio}, {lanterna,banco}, {garrafa,banco}, {manta,lanterna}, {manta,garrafa}, {radio,lanterna}, {radio,garrafa}` = 12 pares entre cada peça de A e cada peça de B menos `(telescopio, banco)` = `3×3 - 1?` Não: `2×2` secundárias + `2` secA×obligB + `2` secB×obligA + `2` secA×obligA + `2` secB×obligB = `12`!).*
- **Modelos `.glb`:** 6 novos props gerados via `hi3d-studio` e otimizados via `otimizar-glb.mjs`:
  - `cadeira.glb` (espreguiçadeira/cadeira de praia em madeira clara e lona listrada coral/areia, virada para o mar);
  - `fogueira.glb` (troncos cruzados sobre círculo de pedras baixas na areia);
  - `guarda-sol.glb` (guarda-sol de lona bicolor listrada inclinado);
  - `violao.glb` (violão acústico apoiado em suporte/areia);
  - `cesta.glb` (cesta de piquenique de vime com coco/bebida);
  - `tocha.glb` (tocha de bambu para areia).
- **Cenário 3D procedural (`praia.ts`):**
  - Terreno de areia modelado com elevação suave da praia descendo para a linha da água + micro-ondulações sutis e textura/shader granular quente.
  - Plano do oceano ao fundo com **shader GLSL customizado** (ondas suaves, espuma discreta na linha da maré e brilho especular dourado refletindo o sol baixo; congelado em `t = 0` em `reduced-motion`).
  - Skydome de pôr do sol dourado/coral (`crepusculo`) transitando suavemente para hora mágica violeta-índigo com estrelas tênues (`noite`) e disco solar baixo tocando o horizonte.
  - Abertura `acender-junto`: duas tochas de bambu em escala `0.55` em `L2` e `R2`.
  - Revelação (`noite`): fogueira acesa com chama estilizada e brasas subindo (`PointLight` âmbar-alaranjada aquecendo a areia ao redor), tocha acesa se colocada, efeito periódico de **ondas luminosas/espuma na beira do mar** do lado `ladoCadeira` disparando o SFX `onda.mp3`, e acordes curtos no violão (`violao-notas.mp3`, `<= 2,9 s`).
- **Áudio:** 4 arquivos MP3 192 kbps / 48 kHz em `static/assets/cenarios/praia/audio/`:
  - `ambiente.mp3` (loop de ondas suaves + brisa + trilha calma de fim de tarde);
  - `onda.mp3` (som curto de onda quebrando na areia);
  - `revelacao.mp3` (acorde quente de transição para a hora mágica);
  - `violao-notas.mp3` (`<= 2,9 s`, `-20 LUFS`, WCAG 1.4.2).

---

## 6. Contratos JSON (`cenario.json` e `cena3d.json`) e Carregamento Dinâmico

### 6.1 Evolução do `cenario.json`
Adiciona ao contrato validado em `frontend/src/cenario/ler.ts` (Valibot `strictObject`):
- **`textos`:**
  ```json
  "textos": {
    "noLocal": "No terraço",
    "retirar": "Tirar do terraço",
    "tituloCena": "Terraço",
    "acaoAbertura": "Acender sua lanterna",
    "pronto": "Pronto para olhar o céu"
  }
  ```
  *(Para `praia`: `"Na praia"`, `"Tirar da praia"`, `"Praia"`, `"Acender sua tocha"`, `"Pronto para ver o pôr do sol"`.)*
- **`revelacao`:** troca `"meteoros"` por efeito parametrizado `{ "tipo": "evento-ceu" }` (ou mantém `"meteoros"` / `"ondas"` tipados na union discriminada de `ler.ts` e `tipos.ts`), e **`sons`** aceita `{ "ambiente": Som, "evento": SomComNome?, "meteoro": Som?, "revelacao": Som }` (permitindo `evento: { "som": "onda", "volume": 0.5 }` na `praia` e `meteoro`/`evento: { "som": "meteoro", "volume": 0.5 }` no `terraco`).

### 6.2 Novo Contrato `cena/cena3d.json`
Substitui `cena/cena.json` (medidas de sprites 2D). Validado estritamente por `ler.ts`:
```json
{
  "versao": 1,
  "tema": "terraco",
  "raioPerto": 2.0,
  "camera": {
    "desktop": { "pos": [0, 5.4, 8.6], "alvo": [0, 0.7, -0.4], "fov": 38 },
    "mobile":  { "pos": [0, 6.2, 10.4], "alvo": [0, 0.6, -0.2], "fov": 44 },
    "parallaxMax": [0.18, 0.08]
  },
  "lugares": {
    "C1": { "pos": [-1.45, 0, -0.55], "fallback": { "x": 0.408, "y": 0.555 } },
    "C2": { "pos": [ 1.45, 0, -0.55], "fallback": { "x": 0.578, "y": 0.513 } },
    "L1": { "pos": [-3.25, 0, -0.75], "fallback": { "x": 0.210, "y": 0.546 } },
    "L2": { "pos": [-2.45, 0,  1.25], "fallback": { "x": 0.301, "y": 0.688 } },
    "R1": { "pos": [ 3.05, 0, -1.25], "fallback": { "x": 0.731, "y": 0.417 } },
    "R2": { "pos": [ 3.25, 0,  0.85], "fallback": { "x": 0.768, "y": 0.573 } }
  },
  "props": {
    "telescopio": {
      "modelo": "telescopio",
      "escala": 1.0,
      "rotacaoY": 1.5708,
      "alturaAncora": 1.15,
      "rotacaoPorLugar": { "C1": 1.5708, "C2": -1.5708 }
    }
  },
  "posters": {
    "crepusculo": "posters/poster-crepusculo.webp",
    "noite": "posters/poster-noite.webp"
  }
}
```
- `relacoes.ts` passa a calcular a distância real em metros no plano XZ (`Math.hypot(a.pos[0] - b.pos[0], a.pos[2] - b.pos[2]) <= raioPerto`).
- O arquivo `CenarioFront` expõe `urlModelo(nome)`, `urlMiniatura(peca)`, `urlPoster(momento)` e `textos` sem expor JSON cru.

### 6.3 Carregamento Dinâmico no Front
1. `inicio.tsx` lê `?cenario=<id>` (quando presente e válido, senão `terraco`) para a tela inicial anônima `/` e, ao receber a primeira `Visao` (ex.: entrar por `#convite=` de uma sala sorteada como `praia`), se `visao.cenario !== cenarioAtual.id`, carrega o `CenarioFront` correto e atualiza o provedor sem recarregar a página.
2. `iniciarEncontro.tsx` consulta antes (ou lê de `GET /api/encontro` / primeira visão) qual é `visao.cenario` quando há encontro ativo, carregando diretamente `praia` ou `terraco` sem baixar assets do cenário errado.

---

## 7. Segurança, Service Worker, Observabilidade e Gates

### 7.1 CSP (`CabecalhosDeSeguranca.java`)
- Atualiza `CabecalhosDeSeguranca.CSP` apenas para permitir URLs `blob:` usadas pelo `GLTFLoader` ao decodificar texturas WebP embarcadas no `.glb`:
  - `img-src 'self' data: blob:`
  - `connect-src 'self' blob:`
- **Proibido** adicionar `'wasm-unsafe-eval'` à `CSP` global. `CSP_VERIFICACAO` em `/verificacao` permanece intacta.
- `CspDaVerificacaoTest` atualizado com teste explícito garantindo ausência de `'wasm-unsafe-eval'` em `/` e `/encontro` e presença exata das diretivas permitidas.

### 7.2 Service Worker e `.gitattributes`
- `frontend/src/sw/rotas.ts`:
  - `assets/cenarios/<id>/cenario.json` e `cena3d.json` seguem em `"rede-guardando"`.
  - `.glb`, `.webp` (miniaturas, posters, céus) e `.mp3` em `/assets/cenarios/` seguem em `"cache-primeiro"` **em runtime** (nunca no array `SHELL` de precache inicial).
  - O chunk `motor-3d-*.js` **não** faz parte do `SHELL` de precache inicial (é importado dinamicamente).
- `ShellDoServiceWorkerTest` atualizado para validar `cena3d.json`, a existência de cada `modelos/<modelo>.glb`, `miniaturas/<peca>.webp`, `posters/poster-{crepusculo,noite}.webp` e áudios de **todos os cenários registrados** (`terraco` e `praia`), além de verificar que `motor-3d` não entra no `SHELL`.
- `.gitattributes` inclui `src/main/resources/static/**/*.glb binary`, validado em `AtributosDoGitTest`.

### 7.3 Observabilidade (`observability-and-instrumentation`)
- **Backend:**
  - `MetricasDoEncontro.java`: contadores Micrometer `duora.encontros.criados`, `duora.encontros.sorteados` e `duora.encontros.encerrados` com tag `cenario` (somente IDs válidos do catálogo, sem PII).
  - Logs estruturados na criação/sorteio e erro de cenário sem expor apelidos, tokens ou IDs de sessão.
  - Novo endpoint `POST /api/metricas/cena` em `web/MetricasDaCenaController.java`:
    - Aceita payload estrito `{ "cenario": string, "evento": "carga" | "fallback" | "contexto_perdido", "duracaoMs": number? }` (`fail-on-unknown-properties=true`).
    - Valida `cenario` contra `CatalogoDeCenarios` (rejeita desconhecidos com `400`).
    - Rate limit por IP (`duora.limites.regras.metricas-cena-ip`: ex. 30 req/min).
    - Registra contador/timer Micrometer (`duora.cena.eventos`, `duora.cena.carga`) e retorna `204 No Content`. Sem persistência de PII ou IP.
- **Frontend:**
  - `metricasCena.ts` mede o carregamento de `motor-3d` + cenário com `performance.now()` e envia via `navigator.sendBeacon` / `fetch` `POST /api/metricas/cena` em background (falha silenciosa, nunca bloqueia renderização).

### 7.4 Pipeline de Assets e Remoção do Legado Blender
- Scripts em `scripts/assets/`:
  - `otimizar-glb.mjs`: aplica `prune`, `dedup`, `weld`, `simplify` (alvo `<= 12k` tris), `quantize` (`EXT_mesh_quantization`), compressão WebP max `1024×1024`, reposiciona pivô na base (`minY = 0`) e normaliza escala em metros; falha se exceder `12.000` tris ou `600 KB`.
  - `capturar-miniaturas.mjs`: abre Playwright headless contra cena de estúdio/palco Three.js e gera `miniaturas/<peca>.webp` (`128×128`, WebP q88) e `posters/poster-{crepusculo,noite}.webp` (WebP q88).
- Remoção completa:
  - `assets/source/blender/` (`cena.py` e quaisquer rastreados).
  - Sprites 2D legados `src/main/resources/static/assets/cenarios/terraco/cena/*.webp` e `cena/cena.json`.
  - Código 2D substituído (`frontend/src/cena/{cena,ceu,efeitos,meteoros}.ts` se não mais necessário após migração).

### 7.5 Critérios de Aceitação do PR #10
1. `./mvnw -B clean verify` 100% verde (0 falhas, 0 erros, 0 skips), com `TamanhoDoJsInicialTest <= 102.400 B` gzip, `ChunksDoFrontTest`, `ShellDoServiceWorkerTest`, `CspDaVerificacaoTest`, `CenarioJsonTest`, `ArquiteturaTest` e Vitest completo.
2. `./mvnw -B -Pvisual clean verify` 100% verde com 28 referências em `src/test/resources/visual/motor-3d/` (`22 terraco + 6 praia`) auditadas visualmente.
3. Playwright E2E + Axe WCAG 2.2 AA (`PraiaIT`, `AxePraiaIT`, `FallbackWebglIT`, `ImagensIT`, `VisualIT` e toda a suíte existente) 100% verde em `chromium`, `firefox` e `webkit`, 0 skips.
4. `node --test 'scripts/assets/*.test.mjs'` e `scripts/android/*.test.mjs` verdes.
5. `docker build -t duora-java:ci .` + `scripts/ci/checar-imagem.sh`, `gitleaks` e `shellcheck -S style` limpos.
6. Revisões independentes no `/swarm` (`code-reviewer`, `security-reviewer`, `design-critic`) com **3/3 `APPROVED`** e 0 bloqueantes.
