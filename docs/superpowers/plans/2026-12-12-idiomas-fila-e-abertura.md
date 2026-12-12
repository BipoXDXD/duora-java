# Idiomas, PR 3: idioma falado, fila e abertura do inglês

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** o Duora abre em inglês para quem usa o navegador em inglês, deixa trocar de idioma e só junta na fila quem fala um idioma em comum.

**Architecture:** o perfil guarda os idiomas falados e o pareamento exige interseção. A escolha do idioma do site vem do cookie, depois do navegador, depois inglês, com a mesma regra no site e no servidor. Os contratos abaixo são fixos para as 4 frentes andarem juntas.

**Tech Stack:** React 19, TypeScript 6, Java 25, Spring Boot 4.2, PostgreSQL 18, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-12-ingles-e-portugues-design.md`

## Global Constraints

- As do PR 2, mais: migração compatível com a versão anterior durante o deploy (coluna com padrão constante; sem reescrever tabela).
- Contas existentes ficam com português. Contas de teste e reais continuam separadas na fila.
- O seletor não aparece na fila nem no encontro.
- Alvo de toque de 44 px, foco visível e nome acessível no próprio idioma ("English", "Português", cada um com o seu `lang`).

## Contratos entre as frentes

- `V145__idiomas_falados_e_fuso.sql`: `perfil.fala_ingles boolean not null default false`, `perfil.fala_portugues boolean not null default true`, `check (fala_ingles or fala_portugues)`; `push_inscricao.fuso text` (nulo = São Paulo).
- `GET /api/perfil` e `PUT /api/perfil`: `idiomasFalados: ("EN" | "PT")[]`. No `PUT`, ausente mantém o gravado (no perfil novo, vale o idioma do pedido); vazio ou repetido dá 400 `IDIOMAS_INVALIDOS`, "Escolha ao menos um idioma que você fala." / "Choose at least one language you speak." No `GET` sem perfil vem `[]`.
- Perfil de outra pessoa e parceiro no encontro: `idiomasFalados` e `idiomasEmComum`, mesmos códigos.
- `fila.estado`: `semGenteDoIdioma: boolean`, verdadeiro quando não há na fila outra pessoa do mesmo grupo (teste ou real) com idioma em comum.
- `GET /api/conta`: `idioma: "en" | "pt"`. `PUT /api/conta/idioma` com `{"idioma":"en"}` dá 204; valor fora da lista, 400 `IDIOMA_INVALIDO`, "Escolha inglês ou português." / "Choose English or Portuguese."
- `PUT /api/push/inscricao`: `fuso?: string` (IANA). Desconhecido é ignorado e grava nulo.
- Idioma sem cookie: o primeiro entre português e inglês em `navigator.languages` ou `Accept-Language` (com peso `q`); nenhum dos dois, inglês.

## Review Focus

1. `Accept-Language` malformado, `*`, `q=0` ou enorme: responde em inglês, sem erro.
2. Página aberta da versão anterior salva o perfil sem `idiomasFalados`: o idioma gravado não muda.
3. Duas abas, uma trocou o idioma: a outra segue inteira no idioma antigo até recarregar, sem misturar.
4. Conta em inglês entra em aparelho sem escolha e com navegador em português: a página recarrega uma vez só, sem laço, mesmo com cookies bloqueados.
5. Fuso com horário de verão e fuso adiante um dia (Pacific/Auckland): 8h e 22h locais, limites incluídos como hoje.

---

### Task 1: frente "fila e banco" (Java)

**Files:** `db/migration/V145__idiomas_falados_e_fuso.sql`, `perfil/**`, `pareamento/**`, `sala/{Fila,EstadoNaFila,AvisoDeCompativel}.java`, `encontro/PonteDeEncontros.java`, `push/**`, testes ao lado.

**Interfaces (Produces):** `IdiomasFalados` (pacote `perfil`, record com `Set<Idioma>` não vazio; `de(List<Idioma>)`, `emComum(IdiomasFalados)`); `PerfilDeFila` e `Candidato` ganham `IdiomasFalados idiomas`.

- [ ] Banco com a skill supabase-postgres-best-practices: teste da migração (padrão, `check`, contas antigas em português).
- [ ] `Compatibilidade.compativeis` exige idioma em comum: casos EN×PT falso, EN×EN+PT verdadeiro, PT×PT verdadeiro; o convite privado não exige.
- [ ] Contratos do perfil, do parceiro e de `fila.estado`, com testes de API.
- [ ] Fuso: teste do aviso às 7h59, 8h, 21h59 e 22h locais em America/New_York, Europe/Lisbon e Pacific/Auckland. O filtro fica na consulta, para quem dorme não ocupar a página de candidatas.

### Task 2: frente "idioma do site no servidor e abertura"

**Files:** `web/IdiomaDoPedido.java`, `conta/**` (idioma da conta), `frontend/index.html`, `manifest.webmanifest`, `frontend/src/idioma/`, `frontend/src/main.tsx`, `frontend/src/sessao/`.

**Interfaces (Produces):** `escolherIdioma(cookies: string, preferidos: readonly string[]): Idioma`; `trocarIdioma(idioma: Idioma): Promise<void>` (grava o cookie por 1 ano, `Path=/; SameSite=Lax; Secure` em HTTPS, avisa o servidor se houver sessão e recarrega); `acompanharConta(idioma: Idioma): void` (aparelho sem cookie adota o idioma da conta, uma vez).

- [ ] Mesma tabela de casos no Vitest e no JUnit para a escolha do idioma.
- [ ] Inverter o catálogo do JS inicial: o inglês, padrão do site, passa a ir nele, e o português vira o chunk (`idioma/inicial.pt.ts`). Hoje quem usa inglês espera um arquivo a mais.
- [ ] `PUT /api/conta/idioma` e o campo no `GET`, com testes de API.
- [ ] O aceite dos termos e o consentimento biométrico levam o idioma da página no corpo (validado por `Idioma.deCodigo`), e o resumo gravado é o do texto desse idioma, não o do cookie. Teste: página aberta em português com o cookie já em `en` grava o resumo do português.
- [ ] Privacidade nos dois idiomas: o site passa a gravar o cookie `idioma`, e o texto hoje diz "dois cookies essenciais (sessão e assento no terraço)". Passa a três, com a versão nova igual nos dois arquivos. Entra também o item do idioma guardado na conta (o do site no cadastro), usado nos e-mails e avisos.
- [ ] `index.html` em inglês com `description`, `og:title`, `og:description`, `og:image`, `og:url`, `twitter:card`; `lang` do documento certo antes do primeiro texto. Manifest em inglês.

### Task 3: frente "telas" (seletor, perfil, fila e cartão)

**Files:** `frontend/src/componentes/{SeletorDeIdioma,Rodape,Entrada}.tsx`, `frontend/src/telas/{perfil,encontrar,conta}/`, cartões da outra pessoa em `frontend/src/{encontro,conexao}/`.

- [ ] Seguir "Visual das telas novas" do desenho: textos, ordem e estados estão fechados lá.
- [ ] `SeletorDeIdioma`: dois itens, o atual marcado com `aria-current`, 44 px, no topo da entrada, no rodapé e em Minha conta; ausente na fila e no encontro.
- [ ] Perfil: grupo "Idiomas que você fala" com duas caixas, idioma do site marcado no perfil novo; erro ligado ao grupo.
- [ ] Fila: 60 segundos seguidos com `semGenteDoIdioma` mostram a mensagem com "Criar convite" e, se couber, "Ativar avisos"; some quando alguém aparece.
- [ ] Horários com mais gente no fuso da pessoa: a API conta em São Paulo; converter na tela e tirar "(Brasília time)". Testar com fuso de meia hora (Asia/Kolkata) e virada do dia.
- [ ] Cartão: "Vocês dois falam inglês" / "You both speak English"; com dois, "inglês e português"; sem nenhum, "Fala português".

### Task 4: frente "testes em dois idiomas"

**Files:** `frontend/src/teste/configurar.ts`, `src/test/java/**/e2e/**`, `docs` dos testes.

- [ ] Vitest e todo contexto do Playwright fixados em `pt-BR` num ponto só por ferramenta (inclusive os `NewContextOptions` soltos e o smoke).
- [ ] `JornadaEmInglesIT`: navegador `en-US`, sem cookie, do cadastro ao encontro com voz, falhando em qualquer texto em português; duas pessoas sem idioma em comum não são pareadas.
- [ ] Referências visuais em inglês só da entrada, do perfil e da fila, em celular e desktop.

### Task 5: integração (coordenador)

- [ ] Juntar na ordem 1, 2, 3, 4; suíte como no PR 2; três revisões; PR com merge automático e Auto-fix; conferir o deploy (Flyway 145, healthy, `/` em inglês e em português pelo `Accept-Language` e pelo cookie).
