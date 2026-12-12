# Idiomas, PR 2: textos em inglês

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** com o cookie `idioma=en`, nenhuma tela (fora o admin), e-mail, aviso ou página legal mostra português.

**Architecture:** cada texto do site vira um par `emIdioma({ pt, en })` no `textos.ts` da pasta. Cenários ganham `textos.en.json`. O servidor escolhe entre dois textos por `Idioma`. Uma base curta vem primeiro; depois, 4 frentes em worktrees próprias, cada uma dona dos seus arquivos.

**Tech Stack:** React 19, TypeScript 6, Vitest 5, Java 25, Spring Boot 4.2, PostgreSQL 18.

**Spec:** `docs/superpowers/specs/2026-12-12-ingles-e-portugues-design.md`

## Global Constraints

- O português não muda: nenhum teste existente troca a frase que espera. Exceção: os textos legais (versão nova).
- Inglês americano, frases curtas e calmas, reescritas e não traduzidas ao pé da letra. Sem "please", sem exclamação, sem culpar a pessoa.
- `frontend/src/admin/` fica em português, com `lang="pt-BR"`.
- JS inicial até 102.400 bytes em gzip (hoje 94,9 KB). Catálogo de tela carregada depois não pode ser importado pela entrada.
- Nada de `!`, `any` ou supressão sem motivo escrito. Sem dependência nova.
- TDD: teste falhando, código mínimo, teste passando, commit em português.
- Comando pesado (Maven, build, Vitest completo) só pelo `pesado.sh`, um por vez na máquina.
- Nenhuma frente faz push, muda de branch ou mexe em arquivo de outra frente.

## Glossário (vale para todas as frentes)

| Português | Inglês | | Português | Inglês |
|---|---|---|---|---|
| encontro | hangout | | fila | queue |
| convite | invite | | terraço / praia | terrace / beach |
| O Terraço Estrelado | The Starlit Terrace | | O Pôr do Sol Vermelho | The Red Sunset |
| peça | item | | lanterna / tocha | lantern / torch |
| apelido | nickname | | Meu perfil | My profile |
| Minha conta | My account | | Encontrar alguém | Meet someone |
| Como você quer usar o Duora | How you want to use Duora | | Namoro / Amizade | Dating / Friendship |
| Prefiro descrever | Prefer to describe | | Conexões | Connections |
| denunciar | report | | bloquear | block |
| pedido de revisão | appeal | | avisos | notifications |
| Termos de uso | Terms of Use | | Política de privacidade | Privacy Policy |
| Central de segurança | Safety Center | | Encarregado de dados | Data protection contact |
| entrar (conta) / sair | sign in / sign out | | entrar (encontro) / sair | join / leave |
| prova de vida | face check | | documento | ID |
| A outra pessoa | The other person | | Tente de novo | Try again |

Frase que também existe no servidor usa a mesma tradução de `src/main/resources/idioma/mensagens.en.json`.

## Review Focus

1. Frase montada com artigo ou gênero ("da praia", "o telescópio"): em inglês sai inteira e correta para os dois cenários e para todas as peças.
2. Plural e contagem ("1 day", "2 days"; "1 character", "2 characters").
3. Apelido, bio ou mensagem em português dentro da tela em inglês passa intacto.
4. Conta em inglês que pede o link de entrada com o navegador em português: o link vem no idioma do pedido; os outros e-mails, no da conta.
5. `legal/en` ausente, com versão diferente ou marcador desconhecido derruba o boot, como já ocorre em português.

---

### Task 0: base comum (coordenador)

**Files:** Create `frontend/src/teste/emIngles.ts`, `frontend/src/teste/emIngles.test.ts`; Modify `frontend/eslint.config.js`.

**Interfaces (Produces):**
- `importarEmIngles<T>(importar: () => Promise<T>): Promise<T>`: põe o cookie `idioma=en`, zera os módulos e importa; o cookie sai no `afterEach`.
- `portuguesEm(texto: string): string[]`: palavras do texto que são português (acento ou lista fixa de palavras comuns).
- ESLint: fora de `emIdioma({ pt })`, texto com acento, texto solto no JSX e rótulo literal em atributo são erro nas pastas já traduzidas. A lista `PENDENTES` tem uma linha por pasta; cada frente apaga as suas.

- [ ] Teste de `portuguesEm("Entrar na fila")` não vazio e de `portuguesEm("Join the queue")` vazio; teste de `importarEmIngles` com um módulo que usa `emIdioma`. Ver falhar, implementar, ver passar, commit.

### Roteiro de cada pasta (frentes 1 a 3)

- [ ] Teste `ingles.test.tsx` na pasta: para cada tela, importar com `importarEmIngles`, renderizar nos estados que têm texto e esperar `portuguesEm(document.body.textContent)`, os `aria-label` e o `document.title` vazios. Para catálogos, percorrer todas as chaves e chamar as funções. Ver falhar.
- [ ] Levar texto solto do componente para o `textos.ts` da pasta; envolver cada catálogo com `emIdioma`. Datas e números com `localeDe(idiomaDaPagina)`.
- [ ] Apagar a linha da pasta em `PENDENTES`; `eslint`, `tsc -b` e os testes da pasta passam. Commit por pasta.

### Task 1: frente "entrada e conta"

**Files:** `frontend/src/{componentes,rotas,sessao,conta,piloto}/`, `frontend/src/telas/{conta,verificacao,legal}/`, `frontend/src/{inicio.tsx,despachar.ts,pwa.ts}`, `frontend/src/api/`.

- [ ] Roteiro acima em cada pasta. O `Turnstile` recebe `language: "en"` em inglês; `TEXTOS_DO_DETECTOR` tem as mesmas chaves nos dois idiomas.
- [ ] A nota "20 caracteres" e os limites citados batem com os do servidor (foto do documento: 5 MB).

### Task 2: frente "perfil, busca e conexões"

**Files:** `frontend/src/telas/{perfil,encontrar}/`, `frontend/src/{conexao,moderacao,notificacao,geo}/`.

- [ ] Roteiro acima. Raios em inglês exatamente: "Within 5 km (3 mi)", "Within 20 km (12 mi)", "Within 50 km (31 mi)"; a área guardada, "about 5 km (3 mi) wide".
- [ ] Os rótulos citados pelos erros do servidor saem iguais: My profile, How you want to use Duora, Dating, Prefer to describe.

### Task 3: frente "encontro, voz e cenários"

**Files:** `frontend/src/{dominio,cenario,cena,encontro,voz,motor3d,eventos}/`; Create `src/main/resources/static/assets/cenarios/{terraco,praia}/textos.en.json`.

**Interfaces (Produces):** `aplicarTextos(cenario: unknown, textos: unknown): unknown` em `cenario/textosDoCenario.ts`: devolve o cenário com os textos trocados e lança `ErroCenario` se faltar ou sobrar caminho.

- [ ] Teste: os dois `textos.en.json` cobrem exatamente os textos do seu `cenario.json` (nomes, artigos, instruções, legendas, relações) e nenhum tem português.
- [ ] `carregar.ts` busca `textos.en.json` só em inglês, em paralelo, e aplica antes de `ler`.
- [ ] Frases com preposição e artigo em `dominio/mensagens.ts` viram frase inteira por idioma, testadas com os dois cenários e todas as peças.
- [ ] Roteiro acima no resto. O service worker já guarda `/assets/`: conferir que o arquivo novo entra na mesma regra.

### Task 4: frente "servidor, e-mails, avisos e páginas legais"

**Files:** `conta/{DocumentosLegais,Cadastro,VerificacaoDeIdade,EntradaDeTeste,MensagensDeEntrada,AvisoDeMudancaLegal,DenunciasPublicas}.java`, `conta/web/`, `moderacao/{AvisoDeSancao,Moderacao,TextosDeMotivo}.java`, `push/**`, `frontend/src/sw/`, `src/main/resources/legal/**`, `admin` (só o `lang`), testes ao lado.

**Interfaces (Produces):**
- `IdiomaDaConta.de(ContaId): Idioma` (pacote `conta`, público; conta inexistente dá `PT`).
- `DocumentosLegais.atual(DocumentoLegal, Idioma)` e `html(DocumentoLegal, Idioma)`.
- Payload do push: `{"tipo", "conexaoId"?, "idioma": "en"?}`; `idioma` só em inglês.

- [ ] Legal: teste de boot com `legal/en` ausente, versão diferente e marcador desconhecido; `GET /api/legal/termos` com o cookie devolve inglês; o aceite grava o SHA-256 do texto em inglês. Escrever `legal/en/{termos,privacidade,seguranca,biometria}.md`. Versão `2026-12-12` ou maior nos que mudarem, igual nos dois idiomas.
- [ ] Segurança em inglês conforme o desenho; conferir cada link externo com um pedido HTTP e guardar o resultado no relatório da frente.
- [ ] E-mails: teste por mensagem nos dois idiomas, assunto, texto e HTML. Entrada usa o idioma do pedido; sanção, resposta do pedido de revisão e mudança legal usam `IdiomaDaConta`; denúncia pública usa o do pedido.
- [ ] Push: teste do payload em português idêntico ao de hoje e do inglês com `idioma`; no worker, `notificacaoDoPush('{"tipo":"mensagem","conexaoId":"…","idioma":"en"}')` abre a conversa e mostra "You have a new message on Duora."
- [ ] As três respostas de sucesso (`RecursoController`, `DenunciasPublicas`, `PedidoDeEntrada`) saem no idioma do pedido. O 413 da foto do documento passa a dizer 5 MB.
- [ ] `<html lang>` do admin é sempre `pt-BR`.

### Task 5: integração (coordenador)

- [ ] Juntar as 4 branches na ordem 4, 1, 2, 3; `PENDENTES` fica vazia e some do ESLint.
- [ ] Vitest completo, `tsc -b`, ESLint, Prettier, build, tamanho do JS inicial, testes Java afetados.
- [ ] Uma jornada e2e com o cookie `idioma=en` (entrada, cadastro, perfil, fila, encontro) que falha ao achar português.
- [ ] /code-review, /design-skills:design-critique, /security-review; PR com merge automático e Auto-fix.
