# Plano de Implementação — Motor 3D em Tempo Real (`terraco` + `praia`) e Remoção do Legado Blender (PR #10)

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:subagent-driven-development` / `/swarm` após aprovação deste plano (Fase 3 sequencial por 1 agente; Fase 4 em paralelo no `/swarm` com `Gemini 4 Hydrogen High` e `workspace: "share"` para autores; Fase 5 com 3 revisores independentes `workspace: "inherit"`). Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Substituir as pré-renderizações estáticas 2D do Blender Cycles por um motor 3D em tempo real (`Three.js + WebGL2`) em chunk lazy dedicado (`motor-3d`), entregando dois cenários completos e jogáveis (`terraco` e `praia`) com sorteio/seleção, pipeline de assets sem Blender, observabilidade sem PII, fallback sem WebGL2 e remoção integral de `assets/source/blender/`.

**Architecture:** O núcleo Java puro (`game/`, `encontro/`, `sala/`) define ambos os cenários (`Terraco`, `Praia`) e mantém o catálogo e sorteio no backend. No frontend, `Cena.tsx` carrega sob demanda `motor-3d` (`three` + `GLTFLoader` sem R3F nem decoders WASM), executando o loop WebGL2 fora do React, projetando âncoras 3D→2D para um overlay DOM semântico acessível (`WCAG 2.2 AA`) e degradando de forma transparente para poster WebP + DOM interativo quando WebGL2 falha ou é perdido.

**Tech Stack:** Java 25 LTS (`Temurin 25.0.4`), Spring Boot 4.2, PostgreSQL 18 + Flyway, ArchUnit, Micrometer; React 19.3, TypeScript 6 (`strict: true`, zero `any`), Tailwind CSS 4, Vite 8 (Rolldown), Vitest 5, Valibot, `three` (`WebGL2`), Playwright Java 1.65.1 + Axe; Pipeline de assets `hi3d-studio` + `@gltf-transform/*` (`EXT_mesh_quantization`) + `tripo-studio` + `elevenlabs` + `ffmpeg`.

**Spec:** [`docs/superpowers/specs/2026-12-07-motor-3d-cenarios-design.md`](../specs/2026-12-07-motor-3d-cenarios-design.md)

## Global Constraints

- **Java & Backend:** Java 25 LTS (`JAVA_HOME=/Users/01bipo/.sdkman/candidates/java/25.0.4-tem`), `-Xlint:all -Werror`, Spotless (`google-java-format`), `ArquiteturaTest` + `RegrasDeArquiteturaTest` verdes (núcleo `game/` Java puro, sem web/JDBC/Spring).
- **Frontend & Bundle:** TypeScript 6 `strict: true` (zero `any`), ESLint (`--max-warnings 0`) + Prettier limpos, `TamanhoDoJsInicialTest <= 102.400 bytes` (`100 KB`) gzip, `motor-3d` fora do JS inicial e fora do `SHELL` do Service Worker, sem ganchos globais `__duora`, CSS sem `:has()`.
- **Segurança & CSP:** `CabecalhosDeSeguranca.CSP` **sem** `'wasm-unsafe-eval'` fora de `/verificacao` (apenas `img-src 'self' data: blob:` e `connect-src 'self' blob:`), zero CDNs externos, `POST /api/metricas/cena` fail-closed e sem PII.
- **ZERO Blender:** proibido `Blender.app`, `cena.py`, `hi3d-studio:blender_*` ou render offline.
- **Execução & Testes:** Playwright sempre **headless**, zero skips em todas as suítes (`Surefire`, `Vitest`, `VisualIT`, `ComparacaoVisualIT`, `Playwright` Chromium/Firefox/WebKit).

## Review Focus

1. **Troca dinâmica de cenário sem leak WebGL:** entrar via `#convite=` de sala `praia` em `/` (ou carregar `/encontro` com `visao.cenario === "praia"`) quando a casca abriu inicialmente em `terraco` deve destruir a instância `MotorCena3D` anterior (`dispose()` completo) e montar `praia` sem erro nem vazamento (coberto na **Task B3** e **Task D1**).
2. **Ausência de WebGL2 ou `webglcontextlost`:** navegador sem WebGL2 ou recebendo `webglcontextlost` deve ativar imediatamente o fallback poster WebP + overlay DOM usando `fallback: { x, y }`, enviar telemetria `"fallback"` / `"contexto_perdido"`, permitir concluir a partida inteira e restaurar o canvas em `webglcontextrestored` (coberto na **Task 3**, **Task B3** e **Task D1**).
3. **StrictMode double-mount e corrida de `GLTFLoader`:** desmontagem enquanto modelos `.glb` ainda carregam não deve anexar meshes à cena morta nem vazar geometrias/texturas/listeners (coberto na **Task 3** e **Task B3**).
4. **Orçamento de bundle e fail-closed de métricas:** JS inicial `<= 102.400 B` gzip, `motor-3d` isolado (`<= 750 KB` sem gzip) e fora do `SHELL` do SW, e `POST /api/metricas/cena` rejeitando cenário desconhecido, campos extras (`400`) e rajadas por IP (`429`) (coberto na **Task 1**, **Task 3** e **Task A2**).
5. **Projeção 3D→2D, acessibilidade WCAG 2.2 AA e determinismo visual:** botões projetados com hit-area `>= 44×44 px` em `1440×900` e `390×844`, foco preservado em `lembrarFoco`, e `prefers-reduced-motion: reduce` congelando shaders/partículas/parallax em `t = 0` para comparação pixel a pixel determinística (coberto na **Task B1**, **Task B2**, **Task D1** e **Task D2**).

---

## Fase 3 — Fundação / Walking Skeleton (Sequencial, 1 agente, antes do `/swarm`)

### Task 1: Dependências 3D, Chunk Lazy `motor-3d`, `.gitattributes` e Remoção do Legado Blender

**Files:**
- Modify: `frontend/package.json` (adicionar `three` em `dependencies`; `@types/three` e `@gltf-transform/{core,extensions,functions}` em `devDependencies`)
- Modify: `frontend/vite.config.ts` (adicionar grupo `motor-3d` em `codeSplitting.groups`, ajustar `chunkSizeWarningLimit` se necessário mantendo checagem explícita em Java)
- Modify: `.gitattributes` (adicionar `src/main/resources/static/**/*.glb binary`)
- Delete: `assets/source/blender/cena.py` (e pasta `assets/source/blender/` inteira)
- Modify: `src/test/java/bipotheking/net/duora/pwa/AtributosDoGitTest.java` (validar `*.glb binary` em vez do `.webp` legado)
- Modify: `src/test/java/bipotheking/net/duora/pwa/ChunksDoFrontTest.java` (exigir chunk `motor-3d` fora do JS inicial, teto `750 KB` sem gzip, e zero ciclo de import com o chunk inicial)

**Interfaces:**
- Produces: grupo Rollup/Rolldown `app/motor-3d-*.js`, atributo Git binário para `.glb`, ausência de `assets/source/blender/`.

- [ ] **Step 1: Escrever testes falhando em `AtributosDoGitTest` e `ChunksDoFrontTest`**

Adicionar testes em `ChunksDoFrontTest`:
```java
@Test
void motor3dNumChunkProprioForaDoJsInicial() {
  List<String> chunks = jsDoApp().stream().filter(c -> c.matches("app/motor-3d-[^/]+\\.js")).toList();
  assertThat(chunks).hasSize(1);
  assertThat(tamanho(chunks.getFirst())).isLessThanOrEqualTo(768_000L);
  assertThat(Estaticos.jsInicial()).noneMatch(url -> url.contains("motor-3d"));
}
```
E em `AtributosDoGitTest`:
```java
@Test
void glbEBinario() throws Exception {
  String caminho = "src/main/resources/static/assets/cenarios/terraco/modelos/lanterna.glb";
  assertThat(checkAttr(caminho)).contains(caminho + ": text: unset");
}
```

- [ ] **Step 2: Rodar os dois testes para confirmar falha esperada**

Run: `./mvnw -q test -Dtest=AtributosDoGitTest,ChunksDoFrontTest`  
Expected: FAIL (`motor-3d` ainda não existe no build; atributo `.glb` ainda não configurado).

- [ ] **Step 3: Atualizar `package.json`, `vite.config.ts`, `.gitattributes` e remover `assets/source/blender/`**

1. Instalar dependências no front via `pnpm` do projeto (`cd frontend && PATH="$PWD/node:$PATH" node node/node_modules/pnpm/bin/pnpm.mjs add three && ... add -D @types/three @gltf-transform/core @gltf-transform/extensions @gltf-transform/functions`).
2. Configurar em `frontend/vite.config.ts` dentro de `codeSplitting.groups`:
   ```ts
   {
     name: "motor-3d",
     test: /node_modules\/three\/|src\/motor3d\//,
     includeDependenciesRecursively: false,
   }
   ```
3. Adicionar `src/main/resources/static/**/*.glb binary` em `.gitattributes` e remover `assets/source/blender/cena.py` (`git rm -r assets/source/blender`).
4. Ajustar `ChunksDoFrontTest.soOChunkDoAmplifyPassaDe500KB` para distinguir `CHUNK_DO_AMPLIFY` e `CHUNK_DO_MOTOR_3D` (`<= 768_000L`), mantendo todos os demais abaixo de `512_000L`.

- [ ] **Step 4: Validar build do front e testes atualizados**

Run: `./mvnw -q test -Dtest=AtributosDoGitTest` *(Obs.: `ChunksDoFrontTest` passa plenamente junto à Task 3 quando `import("../motor3d/criarMotor3D")` existir em `Cena.tsx`; validar `AtributosDoGitTest` + `pnpm run lint` agora).*  
Expected: PASS em `AtributosDoGitTest` e `pnpm run lint`.

- [ ] **Step 5: Commit**

```bash
git add .gitattributes frontend/package.json frontend/pnpm-lock.yaml frontend/vite.config.ts src/test/java/bipotheking/net/duora/pwa/AtributosDoGitTest.java src/test/java/bipotheking/net/duora/pwa/ChunksDoFrontTest.java
git rm -r assets/source/blender
git commit -m "chore: prepara chunk motor-3d, atributo binario glb e remove legado Blender"
```

---

### Task 2: Contratos `cenario.json` / `cena3d.json`, `Praia.java` e Catálogo Sorteável

**Files:**
- Create: `src/main/java/bipotheking/net/duora/game/Praia.java`
- Modify: `src/main/java/bipotheking/net/duora/encontro/CenariosConfig.java` (registrar `@Bean Cenario praia(Environment)`)
- Modify: `src/main/resources/application.properties` (`duora.cenarios.sorteaveis=terraco,praia`)
- Modify: `frontend/src/cenario/tipos.ts`, `frontend/src/cenario/ler.ts`, `frontend/src/cenario/relacoes.ts`, `frontend/src/cenario/carregar.ts`, `frontend/src/dominio/dados.ts`
- Create: `src/main/resources/static/assets/cenarios/terraco/cena/cena3d.json`
- Create: `src/main/resources/static/assets/cenarios/praia/cenario.json`
- Create: `src/main/resources/static/assets/cenarios/praia/cena/cena3d.json`
- Modify: `src/main/resources/static/assets/cenarios/terraco/cenario.json` (adicionar bloco `textos` e adaptar efeitos/sons para 3D)
- Modify: `src/test/java/bipotheking/net/duora/game/CenarioJsonTest.java` (parametrizar sobre `Terraco.CENARIO` e `Praia.CENARIO` lendo `cena3d.json`)
- Modify: `frontend/src/cenario/ler.test.ts`, `frontend/src/cenario/carregar.test.ts`, `frontend/src/teste/cenarioDoTerraco.ts`, `frontend/src/teste/cenarioMinimo.ts`

**Interfaces:**
- Produces: `Praia.CENARIO` (`id = "praia"`, `C1/C2/L1/L2/R1/R2`, `cadeira/guarda-sol/violao/fogueira/cesta/tocha`, `desfecho` com `secundariaA`, `secundariaB`, `ladoCadeira`); `CenarioFront` com `geometria: Geometria3D`, `textos`, `urlModelo(nome)`, `urlMiniatura(peca)`, `urlPoster(momento)`, `eventoSonoro()`.

- [ ] **Step 1: Escrever testes falhando em `CenarioJsonTest` e `ler.test.ts`**

Parametrizar `CenarioJsonTest` com `@MethodSource("cenarios")` cobrindo `Terraco.CENARIO` e `Praia.CENARIO`, exigindo `cena/cena3d.json` (campos `camera`, `lugares` com `pos` `[x,y,z]` e `fallback` `{x,y}`, `props`, `posters`) e `cenario.json` com bloco `textos`. Em `ler.test.ts`, testar validação Valibot de `cena3d.json` válido, rejeição de `pos` fora de 3 números, e `frasesDeRelacao` em distância 3D XZ (`Math.hypot(dx, dz)`).

- [ ] **Step 2: Rodar testes para confirmar falha esperada**

Run: `./mvnw -q test -Dtest=CenarioJsonTest` e `cd frontend && PATH="$PWD/node:$PATH" node node/node_modules/pnpm/bin/pnpm.mjs exec vitest run src/cenario/ler.test.ts`  
Expected: FAIL (`Praia` e `cena3d.json` ainda não existem).

- [ ] **Step 3: Implementar `Praia.java`, registro no `CenariosConfig`, esquema `cena3d.json` e contratos JSON**

1. Criar `Praia.java` seguindo exatamente as assinaturas e validações de `Terraco.java` (Java puro, sem Spring).
2. Registrar `@Bean Cenario praia(Environment)` em `CenariosConfig.java` aplicando `MAXIMO_DA_ABERTURA` (`duora.cenarios.abertura.maximo`), e definir `duora.cenarios.sorteaveis=terraco,praia` em `application.properties`.
3. Atualizar `frontend/src/cenario/{tipos,ler,relacoes,carregar}.ts` e `frontend/src/dominio/dados.ts` para o contrato `Geometria3D` (`cena3d.json`), `textos` obrigatórios e URLs `urlModelo`, `urlMiniatura`, `urlPoster`.
4. Escrever `terraco/cenario.json`, `terraco/cena/cena3d.json`, `praia/cenario.json` e `praia/cena/cena3d.json` com coordenadas coerentes e 12 relações de proximidade.

- [ ] **Step 4: Rodar testes Java e Vitest de contrato**

Run: `./mvnw -q test -Dtest=CenarioJsonTest,ArquiteturaTest` e `cd frontend && PATH="$PWD/node:$PATH" node node/node_modules/pnpm/bin/pnpm.mjs exec vitest run src/cenario/`  
Expected: PASS em ambos.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/bipotheking/net/duora/game/Praia.java src/main/java/bipotheking/net/duora/encontro/CenariosConfig.java src/main/resources/application.properties src/main/resources/static/assets/cenarios/ src/test/java/bipotheking/net/duora/game/CenarioJsonTest.java frontend/src/
git commit -m "feat(cenarios): adiciona Praia e contrato cena3d.json em backend e frontend"
```

---

### Task 3: Walking Skeleton `motor-3d`, CSP `blob:`, Service Worker e Fallback WebGL2

**Files:**
- Create: `frontend/src/motor3d/tipos.ts`
- Create: `frontend/src/motor3d/projecao.ts`
- Create: `frontend/src/motor3d/recursos.ts` (`disposeObjeto3D`, cache/carregamento `GLTFLoader` com guarda contra unmount)
- Create: `frontend/src/motor3d/cenas/greybox.ts` (cena base funcional com plano, luzes, placeholders e suporte a `GLB` quando disponível)
- Create: `frontend/src/motor3d/criarMotor3D.ts` (loop fora do React, `webglcontextlost`/`webglcontextrestored`, fallback poster+DOM)
- Modify: `frontend/src/componentes/Cena.tsx` (carregamento lazy `import("../motor3d/criarMotor3D")`, overlay DOM + canvas + poster fallback, `data-cena-pronta`)
- Modify: `frontend/src/estilos/cena.css` (camada `.canvas-3d`, `.poster-fallback`, hit-areas `>= 44px`, mantendo compatibilidade de layout)
- Modify: `src/main/java/bipotheking/net/duora/web/CabecalhosDeSeguranca.java` (`img-src 'self' data: blob:` e `connect-src 'self' blob:` na `CSP`)
- Modify: `src/test/java/bipotheking/net/duora/web/CspDaVerificacaoTest.java`
- Modify: `src/test/java/bipotheking/net/duora/pwa/ShellDoServiceWorkerTest.java`

**Interfaces:**
- Produces: `criarMotor3D(opcoes: OpcoesMotor3D): MotorCena3D` (lazy chunk `motor-3d`); `projetarPonto3D(...)` + `coordenadasFallback(...)` em `projecao.ts`; `disposeObjeto3D(raiz: Object3D): void` em `recursos.ts`.
- Consumes: `CenarioFront` e `Geometria3D` da **Task 2**.

- [ ] **Step 1: Escrever testes falhando de CSP, SW, bundle e projeção/fallback**

1. Atualizar `CspDaVerificacaoTest` para exigir `img-src 'self' data: blob:` e `connect-src 'self' blob:` na `CSP` padrão e **proibir** `'wasm-unsafe-eval'` fora de `/verificacao`.
2. Atualizar `ShellDoServiceWorkerTest` para ler `cena/cena3d.json` de todos os cenários (`terraco`, `praia`) e garantir que `motor-3d` e `.glb` **não** estão no `SHELL` de precache.
3. Criar `frontend/src/motor3d/projecao.test.ts` e `frontend/src/motor3d/recursos.test.ts` testando projeção 3D→2D, coordenadas fallback e `dispose()` completo.

- [ ] **Step 2: Rodar os testes para confirmar falha esperada**

Run: `./mvnw -q test -Dtest=CspDaVerificacaoTest` e `vitest run src/motor3d/`  
Expected: FAIL.

- [ ] **Step 3: Implementar `motor3d/`, integrar lazy em `Cena.tsx`, atualizar `CabecalhosDeSeguranca` e `ShellDoServiceWorkerTest`**

1. Implementar `projecao.ts`, `recursos.ts`, `cenas/greybox.ts` e `criarMotor3D.ts` respeitando `movimentoReduzido()` (`t = 0` fixo), `devicePixelRatio <= 2`, `webglcontextlost`/`webglcontextrestored`, e fallback poster+DOM.
2. Atualizar `Cena.tsx` para importar `../motor3d/criarMotor3D` dinamicamente, mantendo `CenaRef` (`focarPrimeiroLugar`, `focarPeca`), `lembrarFoco` e atributos acessíveis intactos.
3. Atualizar `CabecalhosDeSeguranca.CSP` apenas com `blob:` em `img-src` e `connect-src`.
4. Atualizar `ShellDoServiceWorkerTest` para validar que `motor-3d` está fora de `SHELL` (e preparar validação dos `.glb`/miniaturas/posters assim que os assets reais forem gerados).

- [ ] **Step 4: Validar build completo do front e testes Java de bundle/CSP**

Run: `./mvnw -q test -Dtest=TamanhoDoJsInicialTest,ChunksDoFrontTest,CspDaVerificacaoTest` e `vitest run src/motor3d/ src/componentes/Cena.test.tsx`  
Expected: PASS com `TamanhoDoJsInicialTest <= 102.400 B` gzip e `ChunksDoFrontTest` verde (`motor-3d` em chunk próprio fora do JS inicial).

- [ ] **Step 5: Commit**

```bash
git add frontend/src/ src/main/java/bipotheking/net/duora/web/CabecalhosDeSeguranca.java src/test/java/bipotheking/net/duora/web/CspDaVerificacaoTest.java src/test/java/bipotheking/net/duora/pwa/
git commit -m "feat(motor-3d): implementa walking skeleton WebGL2 lazy, fallback e CSP blob"
```

---

### Task 4: Scripts Reproduzíveis de Pipeline de Assets (ZERO Blender)

**Files:**
- Create: `scripts/assets/otimizar-glb.mjs`
- Create: `scripts/assets/capturar-miniaturas.mjs`
- Create: `scripts/assets/otimizar-glb.test.mjs`

**Interfaces:**
- Produces: CLI Node `scripts/assets/otimizar-glb.mjs --entrada <dir-ou-glb> --saida <dir> [--max-tris 12000] [--max-kb 600]` e `scripts/assets/capturar-miniaturas.mjs --cenario <id>`.

- [ ] **Step 1: Escrever teste unitário falhando em `scripts/assets/otimizar-glb.test.mjs`**

Testar geração/otimização de um `.glb` sintético em memória (`@gltf-transform/core`) validando:
- aplicação de `prune`, `dedup`, `weld`, `quantize` (`EXT_mesh_quantization` presente, **sem** Draco/Meshopt);
- normalização de pivô na base (`minY === 0` dentro de tolerância `1e-4`);
- falha explícita quando `tris > maxTris` ou `bytes > maxBytes`.

- [ ] **Step 2: Rodar o teste para confirmar falha esperada**

Run: `frontend/node/node --test 'scripts/assets/*.test.mjs'`  
Expected: FAIL (`otimizar-glb.mjs` ainda não existe).

- [ ] **Step 3: Implementar `otimizar-glb.mjs` e `capturar-miniaturas.mjs`**

1. `otimizar-glb.mjs`: pipeline `@gltf-transform/functions` (`prune`, `dedup`, `weld`, `simplify` se `> maxTris`, `textureCompress` WebP `<= 1024×1024`, `quantize` via `EXT_mesh_quantization`), centralização XZ e alinhamento da base em `y = 0`, relatório JSON com `tris`, `drawCalls`, `tamanhoBytes`, erro explícito se violar orçamento.
2. `capturar-miniaturas.mjs`: sobe preview local ou página dedicada e usa Playwright headless (Chromium + SwiftShader) para renderizar cada `.glb` em fundo transparente `128×128` WebP q88 (`miniaturas/<peca>.webp`) e os posters WebP q88 (`posters/poster-{crepusculo,noite}.webp`).

- [ ] **Step 4: Rodar testes Node**

Run: `frontend/node/node --test 'scripts/assets/*.test.mjs'`  
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add scripts/assets/
git commit -m "chore(assets): adiciona pipeline reprodutivel gltf-transform e captura headless sem Blender"
```

---

## Fase 4 — Implementação Paralela via `/swarm` (`Gemini 4 Hydrogen High`, `workspace: "share"`)

> Pré-requisito: **Tasks 1–4** da Fase 3 100% verdes. Abrir `/swarm` com 3 frentes independentes em paralelo (`back-obs`, `motor-front`, `assets-3d`) e, após integrar as 3, executar a Frente D (`e2e-visual`).

### Frente A (`back-obs`): Backend, Regras de `Praia`, Observabilidade e Segurança

#### Task A1: Testes Completos de `Praia` e Catálogo/Sorteio
**Files:**
- Create: `src/test/java/bipotheking/net/duora/game/PraiaTest.java`
- Modify: `src/test/java/bipotheking/net/duora/encontro/CenariosConfigTest.java` (ou criar se não existir)
- Modify: `src/test/java/bipotheking/net/duora/sala/dominio/SorteioDeCenarioTest.java`

- [ ] **Step 1:** Escrever testes de regras de `Praia` (6 peças, obrigatórias no centro `cadeira`/`fogueira`, secundárias na lateral, abertura `acender-junto`, desfecho `ladoCadeira` esquerdo/direito, validações de recusa), e testes do catálogo com `terraco,praia` sorteáveis e `Praia` obedecendo `duora.cenarios.abertura.maximo=PT0S`.
- [ ] **Step 2:** Rodar `./mvnw -q test -Dtest=PraiaTest,SorteioDeCenarioTest,CenariosConfigTest` para confirmar vermelho inicial.
- [ ] **Step 3:** Ajustar eventuais lacunas em `Praia.java` / `CenariosConfig.java` / `EncontrosPrivados.java` (sem violar `ArquiteturaTest`).
- [ ] **Step 4:** Rodar `./mvnw -q test -Dtest=PraiaTest,SorteioDeCenarioTest,CenariosConfigTest,ArquiteturaTest` -> PASS.
- [ ] **Step 5:** Commit focado.

#### Task A2: Observabilidade Micrometer por Cenário + `POST /api/metricas/cena`
**Files:**
- Modify: `src/main/java/bipotheking/net/duora/encontro/MetricasDoEncontro.java` (e eventos/serviço de criação/sorteio para emitir `cenarioId`)
- Create: `src/main/java/bipotheking/net/duora/web/MetricasDaCenaController.java`
- Modify: `src/main/resources/application.properties` (regra de rate limit `duora.limites.regras.metricas-cena-ip.capacidade=30`, `periodo=PT1M`)
- Create: `src/test/java/bipotheking/net/duora/web/MetricasDaCenaControllerTest.java`
- Modify: `src/test/java/bipotheking/net/duora/encontro/MetricasDoEncontroTest.java` (ou criar)

**Interfaces:**
- Produces: `POST /api/metricas/cena` aceitando `{ "cenario": string, "evento": "carga" | "fallback" | "contexto_perdido", "duracaoMs"?: number }` → `204 No Content` (`400` se inválido/desconhecido, `429` se exceder rate limit).

- [ ] **Step 1:** Escrever testes MockMvc em `MetricasDaCenaControllerTest` cobrindo `204` válido, rejeição `400` para cenário desconhecido, evento inválido, campo extra desconhecido, `duracaoMs` negativa/absurda, rate limit `429` e incremento de `MeterRegistry` sem PII; e teste de `duora.encontros.{criados,sorteados,encerrados}` com tag `cenario`.
- [ ] **Step 2:** Rodar `./mvnw -q test -Dtest=MetricasDaCenaControllerTest` -> FAIL.
- [ ] **Step 3:** Implementar `MetricasDaCenaController` (injetando `CatalogoDeCenarios`, `LimitesDeTaxa`, `MeterRegistry`) e enriquecer `MetricasDoEncontro` com tag `cenario`.
- [ ] **Step 4:** Rodar `./mvnw -q test -Dtest=MetricasDaCenaControllerTest,ArquiteturaTest` -> PASS.
- [ ] **Step 5:** Commit focado.

---

### Frente B (`motor-front`): Cenas 3D `terraco` e `praia`, Dinamismo de Cenário, Som e Telemetria

#### Task B1: Cena 3D Completa do `terraco` (`terraco.ts`)
**Files:**
- Create: `frontend/src/motor3d/cenas/terraco.ts`
- Create: `frontend/src/motor3d/cenas/terraco.test.ts`
- Modify: `frontend/src/motor3d/criarMotor3D.ts` (registrar fábrica por `cenario.id`)

- [ ] **Step 1:** Escrever testes em `terraco.test.ts` verificando criação do ambiente (piso, mureta, guarda-corpo, horizonte, skydome, estrelas seed fixa), transição `crepusculo` → `noite`, abertura `acender-junto` (2 lanternas escala `0.5` em `L2`/`R2`), revelação (chama lanterna, vapor garrafa, 4 meteoros no lado de `ladoTelescopio`), congelamento em `movimentoReduzido() === true` e `dispose()` sem sobras.
- [ ] **Step 2:** Rodar `vitest run src/motor3d/cenas/terraco.test.ts` -> FAIL.
- [ ] **Step 3:** Implementar `frontend/src/motor3d/cenas/terraco.ts` usando `threejs-lighting`, `threejs-materials`, `threejs-shaders`, `threejs-performance` (orçamento `<= 30` draw calls, luz direcional única com `castShadow`).
- [ ] **Step 4:** Rodar `vitest run src/motor3d/` -> PASS.
- [ ] **Step 5:** Commit focado.

#### Task B2: Cena 3D Completa da `praia` (`praia.ts`)
**Files:**
- Create: `frontend/src/motor3d/cenas/praia.ts`
- Create: `frontend/src/motor3d/cenas/praia.test.ts`
- Modify: `frontend/src/motor3d/criarMotor3D.ts`

- [ ] **Step 1:** Escrever testes em `praia.test.ts` verificando areia modelada, shader de mar com uniforme `uTempo` congelado em `t = 0` sob `movimentoReduzido() === true`, pôr do sol (`crepusculo` → `noite`), abertura com 2 tochas em `L2`/`R2`, fogueira acendendo na revelação (`PointLight` + partículas de brasas) e onda luminosa periódica no lado `ladoCadeira`.
- [ ] **Step 2:** Rodar `vitest run src/motor3d/cenas/praia.test.ts` -> FAIL.
- [ ] **Step 3:** Implementar `frontend/src/motor3d/cenas/praia.ts` (shader GLSL de mar + skydome quente + fogueira/brasas + ondas periódicas + `dispose()` completo).
- [ ] **Step 4:** Rodar `vitest run src/motor3d/` -> PASS.
- [ ] **Step 5:** Commit focado.

#### Task B3: Carregamento Dinâmico de Cenário, Textos Parametrizados, Áudio Generalizado e Telemetria
**Files:**
- Modify: `frontend/src/inicio.tsx`, `frontend/src/encontro/iniciarEncontro.tsx`, `frontend/src/App.tsx`, `frontend/src/encontro/TelaDoEncontro.tsx`
- Modify: `frontend/src/componentes/Inventario.tsx`, `frontend/src/componentes/Cena.tsx`, `frontend/src/componentes/Resultado.tsx` (remover hardcodes `"terraço"` onde depende de `cenario.textos`)
- Modify: `frontend/src/cena/som.ts`, `frontend/src/useSomDaRevelacao.ts` (generalizar som de evento periódico e `notas` por cenário)
- Create: `frontend/src/motor3d/metricasCena.ts` (chamada fire-and-forget para `POST /api/metricas/cena`)
- Remove (legado 2D substituído): `frontend/src/cena/cena.ts`, `frontend/src/cena/ceu.ts`, `frontend/src/cena/efeitos.ts`, `frontend/src/cena/meteoros.ts` (após atualizar consumidores e testes)
- Modify/Create testes: `frontend/src/inicio.test.tsx`, `frontend/src/encontro/TelaDoEncontro.test.tsx`, `frontend/src/componentes/Cena.test.tsx`, `frontend/src/componentes/Inventario.test.tsx`, `frontend/src/cena/som.test.ts`, `frontend/src/motor3d/metricasCena.test.ts`

- [ ] **Step 1:** Escrever testes falhando cobrindo:
  - abertura de `/?cenario=praia` e troca automática quando `visao.cenario === "praia"` difere do inicial (`terraco`), sem leak WebGL;
  - `Inventario.tsx` e `Cena.tsx` exibindo `cenario.textos.noLocal`, `retirar`, `tituloCena`, `acaoAbertura`, `pronto`;
  - `som.ts` tocando evento `onda` ou `meteoro` conforme `cenario`;
  - `metricasCena.ts` disparando payload válido sem bloquear nem lançar erro offline.
- [ ] **Step 2:** Rodar `vitest run` nos arquivos afetados -> FAIL.
- [ ] **Step 3:** Implementar alterações, remover código morto 2D (`cena.ts`, `ceu.ts`, `efeitos.ts`, `meteoros.ts`) e adaptar `Cena.tsx` / `App.tsx` / `TelaDoEncontro.tsx`.
- [ ] **Step 4:** Rodar suíte completa Vitest (`pnpm run lint && pnpm run test`) e build (`pnpm run build`) -> PASS.
- [ ] **Step 5:** Commit focado.

---

### Frente C (`assets-3d`): Geração, Otimização e Integração dos Assets de `terraco` e `praia` (ZERO Blender)

#### Task C1: Otimização dos 6 `.glb` do `terraco` e Remoção dos Sprites 2D Legados
**Files:**
- Create: `src/main/resources/static/assets/cenarios/terraco/modelos/{telescopio,manta,radio,banco,lanterna,garrafa}.glb`
- Create: `src/main/resources/static/assets/cenarios/terraco/miniaturas/{telescopio,manta,radio,banco,lanterna,garrafa}.webp`
- Create: `src/main/resources/static/assets/cenarios/terraco/posters/poster-{crepusculo,noite}.webp`
- Delete: `src/main/resources/static/assets/cenarios/terraco/cena/*.webp` e `src/main/resources/static/assets/cenarios/terraco/cena/cena.json`
- Modify: `src/main/resources/static/assets/cenarios/terraco/cena/cena3d.json` (calibração de escalas/rotações/âncoras)
- Modify: `assets/manifest.md`

- [ ] **Step 1:** Conferir falha de `ShellDoServiceWorkerTest` antes dos arquivos finais existirem em `terraco/modelos/`, `terraco/miniaturas/` e `terraco/posters/`.
- [ ] **Step 2:** Rodar `node scripts/assets/otimizar-glb.mjs --entrada assets/source/modelos --saida src/main/resources/static/assets/cenarios/terraco/modelos --max-tris 12000 --max-kb 600` (usando `hi3d-studio:retopology` apenas se algum master não simplificar limpo).
- [ ] **Step 3:** Capturar miniaturas `128×128` WebP e posters WebP via `capturar-miniaturas.mjs --cenario terraco`; remover `terraco/cena/*.webp` e `terraco/cena/cena.json`; inspecionar visualmente via Playwright headless (`1440×900` e `390×844`).
- [ ] **Step 4:** Validar `ShellDoServiceWorkerTest`, `AtributosDoGitTest` e `CenarioJsonTest` para `terraco` -> PASS.
- [ ] **Step 5:** Atualizar `assets/manifest.md` e commitar.

#### Task C2: Geração e Otimização dos 6 `.glb`, 4 Áudios, Miniaturas e Posters da `praia`
**Files:**
- Create: `src/main/resources/static/assets/cenarios/praia/modelos/{cadeira,fogueira,guarda-sol,violao,cesta,tocha}.glb`
- Create: `src/main/resources/static/assets/cenarios/praia/miniaturas/{cadeira,fogueira,guarda-sol,violao,cesta,tocha}.webp`
- Create: `src/main/resources/static/assets/cenarios/praia/posters/poster-{crepusculo,noite}.webp`
- Create: `src/main/resources/static/assets/cenarios/praia/audio/{ambiente,onda,revelacao,violao-notas}.mp3`
- Modify: `src/main/resources/static/assets/cenarios/praia/cena/cena3d.json`
- Modify: `assets/manifest.md` (e `assets/source/audio/brutos/` escolhidos + `.gitignore` se necessário)

- [ ] **Step 1:** Gerar os 6 props no `hi3d-studio` nuvem (`text_to_3d` / `image_to_3d`, zero `blender_*`), baixar para `assets/source/modelos/praia-*.glb` e otimizar via `otimizar-glb.mjs` (`<= 12k tris`, `<= 600 KB`, `EXT_mesh_quantization`, WebP `<= 1024×1024`).
- [ ] **Step 2:** Gerar 4 áudios da `praia` no `elevenlabs`, normalizar com `ffmpeg -ar 48000 -b:a 192k` (`-20 LUFS`, `violao-notas.mp3 <= 2,9 s`) e validar com `ffprobe`. *(Se algum skybox/textura 2D complementar for necessária no `tripo-studio`, consultar `tripo_plan` e confirmar créditos antes.)*
- [ ] **Step 3:** Capturar miniaturas `128×128` WebP e posters WebP via `capturar-miniaturas.mjs --cenario praia`; calibrar `praia/cena/cena3d.json` e inspecionar em Playwright headless (`1440×900` e `390×844`).
- [ ] **Step 4:** Rodar `ShellDoServiceWorkerTest`, `CenarioJsonTest`, `AtributosDoGitTest` e `./mvnw -q verify` -> PASS (0 skips).
- [ ] **Step 5:** Atualizar `assets/manifest.md` com todos os `task_id`s, orçamentos e status `Candidato a FINAL` e commitar.

---

### Frente D (`e2e-visual`): E2E Cross-Browser, Acessibilidade e Regressão Visual (após integração A+B+C)

#### Task D1: E2E `PraiaIT`, `AxePraiaIT`, `FallbackWebglIT` e Atualização de `ImagensIT` / `TerracoPagina`
**Files:**
- Modify: `src/test/java/bipotheking/net/duora/e2e/TerracoPagina.java` (suportar textos/peças de `praia` ou extrair/parametrizar `CenarioPagina` preservando API atual)
- Modify: `src/test/java/bipotheking/net/duora/e2e/ImagensIT.java` (validar lazy load de `motor-3d`, carga de `.glb` e miniaturas WebP `<= DPR 2`, sem sprites 2D legados)
- Create: `src/test/java/bipotheking/net/duora/e2e/PraiaIT.java` (fluxo completo em `praia`: abertura tochas → montagem cadeira/fogueira/secundárias → sugestão/sinal → revelação com `ladoCadeira`, fogueira, violão e relações → encerramento)
- Create: `src/test/java/bipotheking/net/duora/e2e/AxePraiaIT.java` (auditoria WCAG 2.2 AA em `praia` desktop + mobile `390×844`)
- Create: `src/test/java/bipotheking/net/duora/e2e/FallbackWebglIT.java` (forçar ausência de WebGL2 / contexto perdido e provar partida jogável ponta a ponta via poster + DOM)

- [ ] **Step 1:** Escrever `PraiaIT`, `AxePraiaIT`, `FallbackWebglIT` e atualizar `ImagensIT`.
- [ ] **Step 2:** Rodar `-Pe2e -Dit.test=ImagensIT,PraiaIT,AxePraiaIT,FallbackWebglIT` em Chromium -> validar falhas/ajustes necessários.
- [ ] **Step 3:** Corrigir seletores/acessibilidade encontrados e rodar em **`chromium`**, **`firefox`** e **`webkit`**.
- [ ] **Step 4:** Todos os ITs verdes nos 3 navegadores com zero skips -> PASS.
- [ ] **Step 5:** Commit focado.

#### Task D2: `VisualIT` Determinístico (SwiftShader + 28 Referências) e `ComparacaoVisualIT`
**Files:**
- Modify: `src/test/java/bipotheking/net/duora/e2e/Navegador.java` (suporte opcional a `abrirDeterministicoWebGL` com `--use-gl=angle --use-angle=swiftshader --enable-unsafe-swiftshader` para Chromium)
- Modify: `src/test/java/bipotheking/net/duora/e2e/VisualIT.java` (aguardar `data-cena-pronta="true"` + `.app.ceu-pintado`; capturar 22 estados do `terraco` + 6 estados da `praia`: `montagem`, `com-pecas`, `revelado` em `1440×900` e `390×844`)
- Create: `src/test/resources/visual/motor-3d/antes/` (28 PNGs auditados) e `src/test/resources/visual/motor-3d/antes.sha256`
- Delete: `src/test/resources/visual/etapa-1a/` (referências 2D legadas)
- Modify: `src/test/java/bipotheking/net/duora/visual/ComparacaoVisualIT.java` (apontar para `motor-3d` e novo digest SHA-256 exato)

- [ ] **Step 1:** Configurar SwiftShader e capturas de `terraco` + `praia` em `VisualIT` (`PRONTO` verificando `data-cena-pronta="true"`).
- [ ] **Step 2:** Executar `./mvnw -B -Pvisual verify` em rodada inicial para gerar as 28 capturas em `target/visual-capturas/`.
- [ ] **Step 3:** Inspecionar visualmente (via `read_file` nos PNGs relevantes) as capturas desktop `1440×900` e mobile `390×844` de `terraco` e `praia` para garantir enquadramento, iluminação, sombras, selos e contraste antes de promover a baseline.
- [ ] **Step 4:** Gravar os 28 PNGs + `antes.sha256` em `src/test/resources/visual/motor-3d/`, remover `etapa-1a/`, atualizar o literal SHA-256 em `ComparacaoVisualIT.java` e rodar `./mvnw -B -Pvisual clean verify` duas vezes seguidas para provar determinismo e **0 skips**.
- [ ] **Step 5:** Commit focado.

---

## Fase 5 — Revisões Independentes Obrigatórias no `/swarm`

Com `git diff main...HEAD` completo e estável, executar 3 revisões independentes em paralelo com **`Gemini 4 Hydrogen High`** e **`workspace: "inherit"`** (somente leitura) até **`3/3 APPROVED`** e **0 achados bloqueantes**:
1. **`code-reviewer` (`/code-review`):** Java 25 + TS 6 + `lsp_diagnostics`, arquitetura/ArchUnit, `dispose()` WebGL, draw calls, zero skips.
2. **`security-reviewer` (`/security-review`):** CSP sem `'wasm-unsafe-eval'` fora de `/verificacao`, SW, rate-limit/allowlist de `/api/metricas/cena`, ausência de PII/segredos, `gitleaks`/`shellcheck`.
3. **`design-critic` (`/design-critique`):** qualidade visual 3D de `terraco` e `praia` nas capturas desktop `1440×900` e mobile `390×844`, estados loading/erro/fallback, WCAG 2.2 AA.

---

## Fase 6 — Gate Final, Confirmação Explícita e Handoff

1. Executar todos os gates locais em estado limpo, **100% verdes e sem skips**:
   - `./mvnw -B clean verify`
   - `./mvnw -B -Pvisual clean verify`
   - `./mvnw -B -Pe2e clean verify -Dnavegador=chromium`
   - `./mvnw -B -Pe2e clean verify -Dnavegador=firefox`
   - `./mvnw -B -Pe2e clean verify -Dnavegador=webkit`
   - `frontend/node/node --test 'scripts/assets/*.test.mjs'` e `frontend/node/node --test 'scripts/android/*.test.mjs'`
   - `docker build -t duora-java:ci .` + `scripts/ci/checar-imagem.sh duora-java:ci`
   - `gitleaks` e `shellcheck -S style`
2. **Parar e pedir confirmação explícita do dono** antes de `git push`, abertura/merge do PR #10 e deploy no Coolify (`ssh stillon`, app `kdzrkasgghw5cnii0wudxwac`, `https://meetduora.com`), conferindo também o CI 7/7 verde no GitHub Actions.
3. Atualizar `CONTINUACAO.md`, `docs/HANDOFF/retomada-duora.md` e `.claude/handoff/_mapa.md` (mantidos fora do Git via `.git/info/exclude`).
