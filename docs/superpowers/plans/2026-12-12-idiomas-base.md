# Base dos dois idiomas (PR 1 de 3)

> **Para agentes:** use superpowers:executing-plans, task por task.

**Goal:** o servidor e o site sabem em que idioma responder, e todo erro da API sai em inglês quando o pedido é em inglês.

**Architecture:** o cookie `idioma` (`en` ou `pt`) decide, e sem ele vale o português até o PR 3. No servidor, um `ResponseBodyAdvice` troca os textos do `ProblemDetail` na saída, usando a frase em português como chave. No site, um módulo pequeno resolve o idioma uma vez por carga.

**Tech Stack:** Java 25, Spring Boot 4.2, PostgreSQL 18, React 19, TypeScript 6, Vitest 5.

**Spec:** `docs/superpowers/specs/2026-12-12-ingles-e-portugues-design.md`

## Global Constraints

- Sem o cookie, nada muda para ninguém: português em tudo.
- Nenhuma dependência nova. JavaScript inicial até 100 KB em gzip.
- Inglês americano, frases curtas e calmas; encontro = *hangout*, fila = *queue*, convite = *invite*, denúncia = *report*.
- `nucleo` continua Java puro. Nenhum teste pulado.
- A migração funciona com a versão anterior ainda no ar.

## Review Focus

- Cookie repetido, vazio ou com valor desconhecido: português, nunca erro.
- Frase sem tradução em produção: sai em português, com aviso no log, sem virar 500.
- `motivo` de conta suspensa ou banida: traduzido se for frase fixa; texto livre da moderação passa intacto.
- Campos extras do erro (`visao`, `situacao`, `codigo`): nunca alterados.
- Conta criada pela versão antiga durante o deploy: nasce com `pt`.

### Task 1: idioma no servidor e catálogo de erros

**Files:** criar `nucleo/Idioma.java`, `web/IdiomaDoPedido.java`, `web/MensagensEmIngles.java`, `web/TraducaoDeProblemas.java`, `resources/idioma/mensagens.en.json`; alterar `src/test/resources/config/application.properties`; testes `web/IdiomaDoPedidoTest`, `web/MensagensEmInglesTest`, `web/TraducaoDeProblemasApiTest`.

**Produces:** `enum Idioma { PT, EN }` com `String codigo()` e `static Optional<Idioma> deCodigo(String)`; `IdiomaDoPedido.de(HttpServletRequest): Idioma`; `MensagensEmIngles.de(String portugues): Optional<String>`.

- [ ] Testes: `en` → EN; `pt`, ausente, vazio e `fr` → PT; dois cookies `idioma` → vale o primeiro.
- [ ] Teste: todo `titulo()` e toda `mensagem()` dos enums `CodigoDeErro` tem entrada não vazia no catálogo, e nenhuma entrada em inglês é igual à frase em português.
- [ ] Teste de API: a rota inexistente com `Cookie: idioma=en` devolve `title`, `detail` e `mensagem` em inglês e o mesmo `codigo`; sem cookie, em português.
- [ ] Implementar. `duora.idioma.estrito=true` só na configuração de teste: frase fora do catálogo lança `IllegalStateException`. Em produção, aviso no log com o `codigo`.
- [ ] Commit: `feat(idioma): traduzir os erros da API para ingles`.

### Task 2: idioma da conta

**Files:** criar `V144__idioma_da_conta.sql`; alterar `RepositorioDeContas`, `ContasJdbc`, `ConfirmacaoDeEntrada`, `ConfirmacaoController`, `EntradaDeTeste`; testes `ContasJdbcTest`, `ConfirmacaoApiTest`.

**Produces:** `criarPendente(Email, Idioma): Optional<ContaId>`.

- [ ] Teste: confirmar o link com `idioma=en` cria a conta com `idioma = 'en'`; sem cookie, `'pt'`; uma conta que já existe não muda.
- [ ] Migração: `alter table conta add column idioma text not null default 'pt' check (idioma in ('pt', 'en'));`.
- [ ] Commit: `feat(idioma): guardar o idioma da conta na criacao`.

### Task 3: módulo de idioma do site

**Files:** criar `frontend/src/idioma/idioma.ts` e `idioma.test.ts`; alterar `frontend/src/main.tsx`.

**Produces:** `type Idioma = "pt" | "en"`; `lerIdioma(cookie: string): Idioma`; `idiomaDaPagina: Idioma`; `escolherTextos(idioma, { pt, en })`; `emIdioma({ pt, en })`; `plural(n, { one, other }, idioma?)`; `LOCALE_DA_PAGINA` (`pt-BR` ou `en-US`).

- [ ] Testes: leitura do cookie como no servidor; `escolherTextos` com textos e funções; plural de 0, 1 e 2 nos dois idiomas (em português, 0 é singular na regra do `Intl`: conferir o texto escolhido); teste de tipo (`@ts-expect-error`) para chave faltando em inglês.
- [ ] `main.tsx` põe `document.documentElement.lang` antes de montar.
- [ ] Commit: `feat(idioma): resolver o idioma da pagina no site`.

### Task 4: validar e abrir o PR

- [ ] Testes Java afetados, `pnpm lint`, `pnpm test` e `pnpm build`; suíte completa na CI.
- [ ] /code-review, /design-skills:design-critique e /security-review sem pendências; PR com merge automático.
