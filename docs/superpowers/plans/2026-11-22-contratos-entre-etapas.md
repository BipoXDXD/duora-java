# Contratos entre etapas (Duora social)

Decisões transversais que todos os planos a partir da Etapa 1a seguem. Este arquivo vale sobre qualquer plano que o contrarie. Para mudar um contrato, primeiro edite este arquivo, depois o plano.

**Conciliação de 2026-12-04:** as regras abaixo incorporam ADR 0012, ADR 0010 e as decisões Q1–Q8 do [desenho atual da Etapa 6](../specs/2026-12-04-etapa-6-conexoes-chat-e-voz-design.md). Trata-se de atualização documental; não comprova execução, produção ou ativação de push/voz.

Spec original: `docs/superpowers/specs/2026-11-21-duora-social-design.md`. A ordem histórica previa voz antes da Etapa 5; o checkpoint atual registra a Etapa 5B entregue. A sequência vigente é núcleo de conexões/chat da Etapa 6 → extensões da Etapa 6 → fundação ausente da Etapa 7 e integração de voz. Os demais grupos mantêm seu escopo; este ajuste não inicia a Etapa 8.

## Back-end
- Java 25 LTS e Spring Boot 4.2.0. Um módulo Maven só, com Maven Wrapper. Compilação com `-Xlint:all -Werror`, Spotless e JaCoCo.
- Pacotes em `bipotheking.net.duora`:
  - de domínio: `game/`, `encontro/` (evolução de `room/`), `conta/`, `perfil/`, `sala/` (encontros públicos e privados, fila contínua), `pareamento/`, `conexao/`, `voz/`, `moderacao/`, `notificacao/` (inclui o `EnvioDeEmail`), `admin/`, `retencao/` (políticas e jobs de expiração);
  - `nucleo/` (Java puro): `ErroDeNegocio`, `CodigoDeErro` e `TipoDeErro`, que não conhecem HTTP. Só o `web/TratamentoDeErros` traduz para status.
  - Dentro de cada módulo, a raiz é a API pública e os casos de uso; `dominio/` fica sem Spring web, JDBC nem Jackson; `web/` e `infra/` guardam os adapters.
  - A `Outbox` (`registrar`, `ProcessadorDeOutbox`) fica em `notificacao/`. Cada `PoliticaDeRetencao` expõe `tamanho()` para a métrica.
  - `pareamento.ParDeContas` (par ordenado `menor`/`maior`) é o tipo compartilhado existente; novos fluxos o reutilizam, sem cópia ou movimentação incidental para `nucleo/`.
  - A tabela de denúncia e bloqueio nasce na Etapa 5 (`moderacao/`), e a Etapa 8 só acrescenta sobre ela. A suspensão de conta é `conta.SuspensaoDeContas.suspender(ContaId, String motivo)`.
  - `piloto/` (Etapa 11): `sala.LimiteDeSimultaneidade` e `conta.PortaoDeCadastro`, que fica fechado em produção até a abertura. As métricas vêm de portas `Estatisticas*`, uma por módulo dono dos dados, com `nucleo.IntervaloDeDia`.
  - O banimento é `BanimentoDeContas`: publica o evento `ContaBanida`, tratado na mesma transação, e chama `CanalDeEventos.encerrarStreams`.
  - Contas de teste usam o domínio `teste.duora.invalid`: nunca são pareadas com contas reais, ficam fora das métricas e nunca viram admin.
  - Prazos de retenção extras, que exigem uma nova versão da política de privacidade: evidência de denúncia (30 dias depois de resolvida, incluindo o clipe de voz da Etapa 5), comentário do feedback (90 dias), registros de acesso (183 dias, Marco Civil art. 15, Etapa 2) e tentativas de verificação de idade (1 dia; só o resultado, a data e o método ficam).
  - Verificação de idade (Etapa 2): AWS em `us-east-1` (Rekognition Face Liveness e DetectFaces), chamada só pelo back-end com o usuário IAM `duora-java-verificacao`; o navegador recebe credencial curta do papel `duora-java-liveness-captura`. Na faixa de dúvida (`Low < 21` e `High ≥ 18`), o documento (RG ou CNH) e a comparação de rosto ficam na **AWS**: Textract `AnalyzeDocument` com Queries lê a data e Rekognition `CompareFaces` compara a frente com a selfie, com bytes inline e sem S3 (dono, 2026-11-28, DOC-AWS, substitui a Didit; o `AnalyzeID` só lê documentos dos EUA). Selfie e documento nunca vão para disco, log nem S3. O estado de conta `AGUARDANDO_VERIFICACAO` fica entre `PENDENTE` e `ATIVA`, e `ContaResumo.verificada()` alimenta o selo "verificado".
  - `conta.LimitesDeContaNova` (Etapa 2) é consumida pelo chat e pelas imagens do encontro (Etapa 5) e pelo convite privado (Etapa 4).
  - de infraestrutura: `web/` (filtros, cabeçalhos, MIME, erros, ids, `Clock`, limite de taxa, pipeline de imagens).
- Faixas históricas do Flyway (sem out-of-order): 2 → V1–V19, 3 → V20–V39, 9 → V40–V49, 4 → V50–V69, 7 → V70–V79, 5 → V80–V99, 6 → V100–V119, 8 → V120–V139, 11 → V140–V159. A faixa fecha quando a etapa seguinte entra em produção; não inserir versões abaixo da já aplicada. V70–V79 está fechada, e não receberá agora a fundação ausente da Etapa 7. A última migration real observada é V86; não renumerar histórico.
- **Faixa operacional conciliada em 2026-12-04:** V100 mensagens; V101 leituras; V102 evidência textual de denúncia e `denuncia.resolvida_em`; V103 preferências; V104 claims/cadência/lembretes; V105 chamadas; V106 ocupação de voz; V107 clipes. V108–V119 permanecem livres. Núcleo, extensões e voz seguem essa ordem crescente; ela substitui números propostos em planos anteriores, sem alterar migrations existentes. V100–V104 já foram criadas e verificadas em ambientes locais de teste; V105–V107 permanecem reservadas para voz. Esse estado não comprova aplicação em produção.
- O acesso é negado por padrão: o interceptor `ExigeSessao` cobre `/api/**`, com uma allowlist em `RotasPublicas` (o terraço anônimo `/api/sala(s)/**` fica nela até a Etapa 5).
- O link mágico leva o token no fragmento (`#t=`) e o consome por POST, então o token nunca chega ao log do servidor nem ao cabeçalho Referer.
- `duora.sessao.cookie-seguro` (padrão `true`) só pode ficar `false` em testes e2e locais por http, porque o WebKit descarta o cookie `Secure`.
- **Banco:**
  - PostgreSQL 18 com Flyway, migrações em `src/main/resources/db/migration/V<n>__<descricao>.sql`, e números novos sempre crescentes.
  - Conforme [ADR 0012](../../adr/0012-jpa-e-hibernate-em-modulos-novos.md), módulos novos a partir da Etapa 5B (`chat`, `moderacao`, `conexao` e novos domínios posteriores) usam Spring Data JPA/Hibernate. Entidades e repositórios ficam apenas em `..infra..`; domínio puro e DTOs na fronteira, OSIV desabilitado, `ddl-auto=validate`, Flyway exclusivo, concorrência explícita e planos de consulta verificados.
  - Módulos consolidados (`conta`, `perfil`, `pareamento`, `sala`, `encontro`) preservam Spring Data JDBC/`JdbcClient`. Cada tabela tem um único dono de escrita; integração transacional JPA/JDBC exige datasource/gerenciador compartilhados comprovados, sem duas tecnologias escrevendo a mesma tabela.
  - Testes com Testcontainers (`postgres:18`), uma suíte com Docker por vez na máquina.
- **IDs e tempo:**
  - IDs são UUID v7 gerados na aplicação, guardados em colunas `uuid`.
  - Todo tempo vem de um bean `java.time.Clock` injetado, nunca de `Instant.now()` direto. Os testes usam um relógio fixo.
- **Sessão:**
  - Cookie `duora_sessao` (`HttpOnly; Secure; SameSite=Lax; Path=/`). O banco guarda só o SHA-256 do token.
  - Controllers recebem `ContaId` por um argument resolver anotado com `@ContaAtual`. Sem sessão, a resposta é 401 `NAO_AUTENTICADO`.
  - A CSRF continua coberta pelos filtros atuais `MesmaOrigem` e `X-Duora`.
- **Erros:** `application/problem+json` (RFC 9457) com os campos extras `codigo` (`<CODIGO_EM_MAIUSCULAS>`) e `mensagem` (pt-BR, igual a `detail`) pelo `TratamentoDeErros` existente. 422 para regra de negócio, 409 para conflito ou versão, 429 para limite de taxa (com `Retry-After`).
- **Limite de taxa:** o `web.LimiteDeTaxa` atual usa Bucket4j/Caffeine em memória, por JVM, com chave por IP/conta/e-mail e configuração em `application.properties`; esse mecanismo não comprova limite global entre instâncias. Preservá-lo nos fluxos existentes. Cotas, exclusividade, cadência e claims novos de conexões/avisos/voz usam PostgreSQL compartilhado e testes de concorrência/reinício; não atribuir ao bucket local garantias que ele não oferece.
- **Tempo real:**
  - SSE em `GET /api/eventos` segue [ADR 0010](../../adr/0010-estado-compartilhado-de-salas-e-streams.md) e a implementação compartilhada: sessão, geração, lease e presença são consultados no PostgreSQL; mapa local guarda emissores, sem autoridade sobre elegibilidade. Preservar os limites/expulsão de streams existentes. Eventos usam prefixos `fila.*`, `encontro.*`, `chat.*`, `voz.*`, `conexao.*`, `moderacao.*`.
  - Comandos HTTP ficam no domínio dono. Reconexão com `Last-Event-ID`, o `seq` de `evento_conta`, preserva ordem por conta com lock até o commit. Efêmeros usam `publicarEfemero` e mailbox compartilhada com TTL, sem histórico/replay durável de sinalização. Novo chat publica referências mínimas; resolver mensagem exige ACL/sessão atuais, inclusive em replay/retry. O polling com ETag permanece no encontro.
- **E-mail:**
  - A interface `EnvioDeEmail` tem duas implementações: `EmailResend`, pela API HTTP do Resend via `RestClient`, e `EmailNoLog`, para desenvolvimento e testes, que escreve o link no log.
  - A chave fica em variável de ambiente e nunca entra no Git.
- **Antirrobô:** Cloudflare Turnstile, com a verificação no servidor atrás da interface `VerificacaoHumana`. Os testes usam as chaves oficiais de teste da Cloudflare, que sempre passam ou sempre falham.
- **Imagens enviadas:**
  - O servidor reprocessa com libvips (CLI `vips`, presente na imagem Docker e na CI): remove metadados, gera WebP q88 nítido, máximo de 1600 px no maior lado, e a versão borrada.
  - Os arquivos ficam no disco em `duora.imagens.dir`, um volume na VPS, servidos por um controller que confere a permissão. Nunca são estáticos públicos.
- **Voz:** WebRTC 1:1 só de áudio. coturn com credenciais TURN REST (HMAC-SHA1, TTL de 10 min). A sinalização usa o SSE e o POST acima. Tipos de contexto/estado usados pelos donos ficam na API pública Java pura de voz, com DTOs sem ContaId. Os donos autorizam/cortam pela porta pública; voz não importa eventos de seus donos. Aviso CHAMADA usa porta UUID/JDK de notificacao implementada em voz.infra, mantendo o writer de conexão e evitando push→voz. Fachada recebe SessaoAtiva real e clienteId do documento em RAM; GET/filtro usam consulta fresca sem locks, mutações conferem sessão antes das ocupações. A coleta de exclusão e os testes de ordem/legado detalhados no plano de voz ainda aguardam implementação/prova; não são garantia já obtida.
- **Push:** Web Push com VAPID. As chaves ficam em variável de ambiente; a biblioteca é escolhida no plano da Etapa 4, conferida pelo Context7.

## Front (a partir da Etapa 1a)
- **Código e build:**
  - O código fica em `frontend/`: Vite, React 19, TypeScript `strict` (com `noUncheckedIndexedAccess`) e Tailwind CSS 4 sem preflight, para não alterar o visual atual.
- Os bundles com hash são servidos em `/app/` com `Cache-Control: immutable` (só quando o arquivo existe; um 404 sai sem cache), e `/` e `/index.html` com `no-cache`. **O prefixo `/app/` é reservado aos bundles:** nenhuma rota do SPA (React Router, Etapa 2 em diante) nem do servidor pode começar por `/app/`, que tem cache imutável no servidor e cache primeiro no service worker. O `sw.js` é gerado no build a partir do manifest do Vite, e os testes de guarda leem `target/classes/static`.
  - O build roda pelo `frontend-maven-plugin`, com Node e pnpm fixados e baixados pelo plugin. A saída vai para `target/classes/static/` e não é versionada.
  - Os assets binários continuam em `src/main/resources/static/assets/`.
- **Rotas e dados:** React Router (modo de dados, rotas com lazy loading) e TanStack Query para o estado do servidor, ambos entrando **na Etapa 2**, que é quando surgem várias telas. A 1a mantém a tela única, e o encontro mantém o próprio laço de polling até o SSE. Sem Redux. Os formulários usam elementos nativos com validação de UI; a validação de verdade fica no servidor.
- **Testes:**
  - Unidade e componentes com Vitest e Testing Library.
  - O e2e continua no Playwright Java (`*IT`), com seletores por papel, rótulo e texto, nunca por classe CSS.
  - Axe em toda tela nova.
- **Service worker:** a lista do shell sai do manifest do Vite, e a versão do cache sai da impressão digital (guarda criada na Etapa 1). Nunca há cache de `/api`.
- **CSP:** sem `unsafe-inline` nem `unsafe-eval` no app. Só duas páginas ganham `'wasm-unsafe-eval'`, cada uma com CSP própria, e o SPA chega a elas por navegação de página inteira, nunca pelo roteador:
  - o fliperama (9b, `/jogos/fliperama/**`), com entrada HTML própria;
  - a verificação de idade (Etapa 2b, `/verificacao`). Ela é uma rota da casca de conta (mesmo `index.html`), isolada por navegação de documento: o roteador troca a entrada e a saída por `redirectDocument`. O back serve a CSP e a `Permissions-Policy: camera=(self), microphone=()` só para a URI exata `/verificacao`, com `connect-src` liberando `https://cdn.liveness.rekognition.amazonaws.com` e `wss://streaming-rekognition.us-east-1.amazonaws.com`. Nenhum service worker é registrado nela, e o detector do Amplify só chega por `import()` depois do consentimento. As outras respostas levam `camera=(), microphone=()`. Detalhes em `2026-11-27-etapa-2b-verificacao.md` (F1, F3).
- **Texto e estilo:** todo texto em pt-BR e com gênero neutro quando se refere à pessoa. O estilo segue `~/.claude/knowledge/ui-design.md` (Refactoring UI).

## Assets e ferramentas
- **Formatos:** imagens em WebP q88, áudio em MP3 192 kbps / 48 kHz. Sempre um formato por tipo, sem exceções. Todo asset é registrado em `assets/manifest.md` pela skill `duora-assets`.
- **Ferramentas de geração e edição:**
  - 3D: Hi3D (assinatura). Se o Hi3D falhar ou não tiver o recurso, Tripo ou Rodin-Business, avisando o dono do custo.
  - Imagens 2D: Tripo (`chat_image_2.5_sunburst`, 4K).
  - Áudio: ElevenLabs. Vídeo ou efeito, se for preciso: Higgsfield.
  - Edição, render e export: Blender local (MCP ou headless).
  - Fliperama: Godot 4 pelo MCP Godot-AI, com export web single-thread.
- **Provas no Android:** emulador local (`scripts/android/`). Playtests são feitos por agentes. Ao dono só chegam escolhas, nunca tarefas.
- **Máquina:** comandos pesados (Maven, Blender, Docker, emulador) correm um por vez, em janela coordenada, com `.claude/locks/duora-pesado.lock` na raiz original e `caffeinate -dims`, conforme [gates](../../gates-de-merge.md). Antes de bootstrap/gates, medir bytes livres/swap e estimar pico+folga; só iniciar se `livre - pico - folga > 140.000.000.000`. Evidências/temporários ficam na raiz original; não remover locks/consumidores alheios. Encerrar com limpeza seletiva de gerados reconstruíveis liberados ou retenção atribuída, preservando fontes, Git, bancos e evidências.

## Cenários (a partir da Etapa 1b; ADR 0003)
- **Caminho canônico:** `src/main/resources/static/assets/cenarios/<id>/`, com `cenario.json` (apresentação, escrita à mão), `cena/` (sprites e `cena.json`, a geometria gerada pelo `cena.py`), `ceu/` e `audio/`. URL pública: `/assets/cenarios/<id>/cenario.json` (e `/assets/cenarios/<id>/cena/cena.json`).
- **Identidade:** o id do cenário é permanente e casa `^[a-z0-9-]+$` (validado na construção do `Cenario`); nunca é renomeado nem removido, porque a Etapa 4 o grava em `cenario_jogado` e a 5 em `encontro`. Os ids de peça e de lugar também são estáveis.
- **Modelo no back-end:** `game.Cenario` é um record de dados (`id`, `nome` de exibição, `lugares`, `pecas`, `limiteAntesDoParceiro`, `duracaoSinal`, `pecasPorPessoaCompleta`, `desfecho`, `abertura`); cenários novos acrescentam componentes, não subclasses. Componente novo entra no fim, com um construtor secundário que delega com o valor neutro. A 1c acrescentou `abertura` (`Optional<DefinicaoDeAbertura>`, vazio por padrão) e o construtor de 8 argumentos, então nenhum `new Cenario(...)` existente muda.
- **Desfecho:** `game.Desfecho` é a Strategy de cada cenário (`Resultado de(Composicao, Cenario)`), pura e determinística (sem relógio, sorteio nem estado) e chamada só com a composição completa.
- **Resultado:** `Resultado.valores()` preserva a ordem de inserção (`Collections.unmodifiableMap(new LinkedHashMap<>(…))`, nunca `Map.copyOf`), porque o `ETag` é o SHA-256 dos bytes do JSON.
- **Regras:** `game.Regras` é estática e recebe o `Cenario` como 1º parâmetro em toda função pública (`Regras.colocar(Cenario, Estado, …)`), inclusive as que etapas seguintes criarem.
- **Catálogo:** `game.CatalogoDeCenarios` (Java puro: `porId(String) → Optional<Cenario>`, `todos()`) é montado como bean por `room/CenariosConfig`; registrar um cenário é acrescentar um `@Bean Cenario` ali. O catálogo fica em `game/` mesmo quando `room/` virar `encontro/` (Etapa 5).
- **API:** `POST /api/salas` aceita `{"cenario": "<id>"}` (ausente ou `null` → `"terraco"`); id desconhecido ou fora do padrão → `422 CENARIO_INVALIDO`, sem criar sala. A `Visao` traz `cenario` (o id) como 1º campo.
- **Cenário da sala no front:** o front pré-carrega o terraço (`CENARIO_PADRAO`) para a primeira pintura e, quando a visão traz `cenario` diferente do carregado, carrega o `cenario.json` daquele id e remonta o app com ele; id desconhecido mostra a tela de erro de cenário. Dono: Etapa 9b, Task 2b (`Visao.cenario` no TS e `OpcoesDaSessao.aoTrocarCenario`); a Etapa 4 reaproveita esse caminho. Até essa task, nenhuma sala com cenário diferente do terraço é aberta pelo front.
- **Front:** o valibot só é importado por `frontend/src/cenario/ler.ts` e, desde a Etapa 3, por `frontend/src/api/perfil.ts` (validação das respostas da API de perfil, num chunk lazy); a guarda no ESLint permite só esses dois. `ler.ts` lê `cenario.json` e `cena.json` com esquema estrito (`strictObject`) e devolve um `CenarioFront`; os consumidores usam só os métodos dele (`peca`, `lugar`, `sprite`, `som`, `audio`, `revelacao`, `frasesDeRelacao`, `abertura`, `legenda`…), nunca o JSON cru. Desde a 1c, `audio(nome)` monta a URL de um som de efeito pelo nome-base (`/assets/cenarios/<id>/audio/<nome>.mp3`), e `frasesDeRelacao(colocadas)` devolve até 2 frases de posição relativa, na ordem do JSON.
- **Efeitos:** a chave `revelacao` do `cenario.json` mapeia peça → `Efeito[]`; na 1b a união `Efeito` tem `brilho-piso` e `halo`, e as etapas seguintes só acrescentam variantes.
- **Espelho conferido:** o `CenarioJsonTest` confere o `cenario.json` contra o `Cenario` do servidor (id, nome, peças com dono, zona e obrigatoriedade, lugares). Desde a 1c, também espelha a `abertura` (presente se e só se o `Cenario` declara, com o mesmo `tipo`) e confere que todo `notas.som` tem o arquivo `audio/<som>.mp3`.
- **Nomes de exibição:** o terraço chama-se **Terraço das Estrelas Cadentes**; o nome de cada cenário novo é decidido pelo dono depois de construí-lo (Etapa 9b), sem padrão único.

## Processo
- **Planos:** um plano por entrega coesa, em `docs/superpowers/plans/AAAA-MM-DD-<tema>.md`, no formato da skill writing-plans; especificação e contratos acompanham a execução. A coordenação atual está no [índice operacional](2026-12-04-etapa-6-plano-operacional.md), com [núcleo](2026-12-04-etapa-6-nucleo-operacional.md), [extensões](2026-12-04-etapa-6-extensoes-operacional.md) e [fundação de voz](2026-12-04-fundacao-voz-operacional.md), conciliados com o complemento JPA e o legado.
- **Execução:** subagent-driven-development, conforme orientação atual do usuário: exclusivamente `gpt-6.1-sol`/`xhigh` em todos os papéis, com 2–4 autores de implementação em áreas/worktrees internas isoladas e sem escrita simultânea no mesmo arquivo. Quatro vagas totais incluem o coordenador: até três subagentes simultâneos, em ondas quando necessário. Autores recebem contratos e entregas concretas; revisão independente não conta como implementação. Respeitar dependências e transferência explícita de autoria; a ordem atual do usuário prevalece sobre padrões históricos das skills.
- **Commits:** Conventional Commits em pt-BR; eventual `Co-Authored-By` identifica autoria real verificada, sem atribuir automaticamente o modelo/autor histórico. Revisão independente, gates completos e evidências devem corresponder ao head/base atuais.
- **Decisões do dono:** um plano que precise de uma escolha que só o dono pode fazer (fornecedor, custo, algo irreversível) a lista numa seção "Decisões do dono", com opções e uma recomendação, e não bloqueia o resto.

## Princípios de engenharia (pedido do dono, 2026-11-22)
Valem as regras de `~/.claude/knowledge/regras-globais.md`: Qualidade de código, Design patterns, Arquitetura, Sistemas distribuídos e dados, Testes. Os revisores citam o smell ou o refactoring pelo nome (Fowler, Clean Code) e a regra violada.

**Clean Code e Refactoring**
- Commit de refatoração separado de commit de comportamento, sempre com testes verdes.
- "Make the change easy, then make the easy change": um plano que mexe em código ruim começa com uma task de refatoração.
- Funções curtas com nome de intenção, sem flag argument, guard clauses, "parse, don't validate" na fronteira (tipos de domínio nascem válidos) e módulos profundos.

**Clean Architecture**
- **Dependências:** o domínio (`game/`, regras de `pareamento/`, `encontro/`, `conexao/`) não importa Spring web, JDBC nem Jackson. As portas são interfaces no núcleo, e os adapters ficam na infraestrutura, com o sufixo `...Adapter` ou o nome da tecnologia.
- **Portas:** só onde há borda real: `Clock`, `EnvioDeEmail`, `VerificacaoHumana`, `ProcessadorDeImagem`, `EnvioDePush`, `CredenciaisTurn`, `ProvaDeVida` (AWS) e `ConferenciaDeDocumento` (AWS Textract e Rekognition) na Etapa 2, `ClassificadorDeImagem` (ONNX, Etapa 5; Sightengine, Etapa 8) e os repositórios. Nada de interface 1:1 por reflexo.
- **Boundary:** parcial por padrão, com a completa só quando a parcial começar a custar.
- **Fronteiras com fitness functions (ArchUnit no `verify`):**
  - nenhum ciclo entre módulos;
  - nenhum módulo importa as classes internas de outro, só a API pública dele (package-private por padrão);
  - o domínio não depende de `org.springframework.web` nem `..jdbc..`;
  - a ArchUnit entra na Etapa 2.
- **ADR:** toda decisão significativa vira `docs/adr/NNNN-titulo.md`. As retroativas são: 0001 monólito modular + Postgres, 0002 SSE + POST, 0003 motor de cenários, 0004 front React, 0005 PWA e cache por impressão.

**GoF, só quando o problema existe**
- **Strategy:** `Desfecho` por cenário, como função ou record.
- **State:** as fases do encontro, com tipo selado (`sealed interface`) e `switch` exaustivo em vez de enum mais ifs espalhados.
- **Adapter:** em volta do Resend, do Turnstile, do libvips, do Web Push e do coturn.
- **Observer:** pelos eventos do Spring (`ApplicationEventPublisher`) só quando houver vários efeitos independentes, por exemplo encontro encerrado → decisão, métricas e notificação.
- **Proibido:** Singleton manual e `static` mutável. A injeção é sempre pelo construtor.

**DDIA**
- **Sem dual write:** e-mail, push e eventos para outros módulos saem por transactional outbox (tabela `outbox` na mesma transação, despachante com retry, backoff e jitter, idempotente).
- **Idempotência:** POSTs repetíveis (pedir link mágico, decidir, aceitar convite, enviar mensagem) aceitam o cabeçalho `Idempotency-Key`, gravado com o efeito, com `UNIQUE` e limpeza automática.
- **Concorrência:**
  - sem read-modify-write;
  - o encontro usa versão otimista (`versao`) e UPDATE condicional;
  - invariantes viram constraints, por exemplo um encontro ativo por conta com índice único parcial e um par já decidido "não" com `UNIQUE (menor_id, maior_id)`;
  - o pareamento retira da fila com `SELECT ... FOR UPDATE SKIP LOCKED` numa transação curta.
- **Ordem e tempo:**
  - o `Last-Event-ID` do SSE e a ordem do chat vêm de sequências coordenadas no banco, nunca de timestamp; o chat serializa atribuição e confirmação por conversa até commit/rollback, pois sequência isolada não garante ordem de commit;
  - instantes em `timestamptz` UTC;
  - durações locais usam relógio monotônico; deadlines/cotas compartilhados usam instantes persistidos e relógio do banco, revalidados entre instâncias, sem autoridade de relógio/mapa JVM.
- **Robustez:**
  - timeout em toda chamada externa (Resend, Turnstile, Push, libvips via processo);
  - filas, pools e consultas limitados;
  - todo acúmulo (sessões, tokens, outbox, chaves de idempotência, chat de 30 dias) tem job de limpeza e métrica de tamanho.
- **Logs:** estruturados (JSON), com correlation ID por requisição desde a Etapa 2.

**Skills a usar (superpowers e mattpocock)**
| Momento | Skill |
|---|---|
| Ideia nova ou etapa sem spec | `superpowers:brainstorming`; `mattpocock-skills:grilling` para apertar requisitos |
| Modelagem de domínio (contas, encontro, conexão, moderação) | `mattpocock-skills:domain-modeling` |
| Desenho de módulo ou interface antes do plano | `mattpocock-skills:codebase-design` (com duas alternativas, regra 34) |
| Plano | `superpowers:writing-plans` |
| Execução | `superpowers:subagent-driven-development`; implementadores com `superpowers:test-driven-development` ou `mattpocock-skills:tdd` |
| Bug ou teste instável | `superpowers:systematic-debugging` ou `mattpocock-skills:diagnosing-bugs` |
| Dúvida técnica ou de biblioteca | `mattpocock-skills:research` + Context7 |
| Experimento descartável (WebRTC, Godot, SSE) | `mattpocock-skills:prototype` |
| Revisão | `superpowers:requesting-code-review`, `mattpocock-skills:code-review`; ao receber, `superpowers:receiving-code-review` |
| Antes de dizer "pronto" | `superpowers:verification-before-completion`, depois `duora-etapa` |
| Fechar a branch | `superpowers:finishing-a-development-branch` |

## Decisões do dono já tomadas (2026-11-22)
Valem sobre as seções "Decisões do dono" dos planos.
- **Etapa 5, decisão pós-encontro:** três respostas. "Sim" cria a conexão se for mútuo. "Agora não" bloqueia o par. "Topo outro encontro antes de decidir" permite reencontro se ninguém disse não.
- **Etapa 9b, créditos:**
  - O lote inteiro está aprovado: Tripo (~360) para 2D e ElevenLabs (~10–14 mil) para os sons de todos os cenários.
  - O 3D sai do Hi3D. Se o Hi3D falhar ou não tiver o recurso, o fallback é o **Rodin-Business**: antes de gerar, consultar `rodin_estimate` e registrar o custo e o motivo do fallback. Não usar o Tripo para 3D.
- **Etapa 9b, aceite de cada cenário (D4):** o cenário entra no sorteio se o playtest por agentes der "sim" nas perguntas 2–5 e as capturas não tiverem defeito visual. O dono recebe o pacote (capturas e relatório) e pode vetar, mas o padrão é liberar.
- **Etapa 10, hospedagem:**
  - VPS Hostinger em São Paulo, operada pelo conector Hostinger, num subdomínio de `meetduora.com`;
  - backup no Backblaze B2 com Object Lock;
  - monitoramento com UptimeRobot e Healthchecks.io;
  - imagem pública no GHCR;
  - um ambiente só, com o cadastro fechado até a abertura;
  - (dono, 2026-11-22) o domínio de produção fica atrás do **proxy da Cloudflare** (plano Free) com o **CSAM Scanning Tool** ligado, que só varre o que passa pelo cache da Cloudflare; `turn.<domínio>` fica só DNS (o proxy não carrega TURN). O app lê o IP do cliente de `CF-Connecting-IP`, aceito só de faixas da Cloudflare;
  - (dono, 2026-11-22) `DUORA_EMAIL_ENCARREGADO` (contato do encarregado, Etapa 2 Task 16) é definido junto com o domínio.
- **Etapa 8, moderação:** o dono é o único admin. Fila com severidade (spec, 2026-11-22): **P0 ≤ 12 h** (parece menor, suspeita de abuso infantil), **P1 ≤ 24 h** (imagem sensível, assédio, imagem da triagem automática, fotos de perfil) e **P2 ≤ 48 h** (spam ou golpe, outro, denúncia pública sem conta), com alerta por e-mail. A suspensão por "parece menor" continua automática.

**Escolhas padrão feitas pelo controlador** (o dono pode reverter):
- **Remetente e contato:** `meetduora.com`.
- **Gêneros:** lista inclusiva com "Prefiro descrever".
- **Controlador na política de privacidade:** "o responsável pelo Duora".
- **"Sair" na 1c:** mostra uma tela neutra; a decisão privada chega na Etapa 5.
- **Prova de voz:** no emulador, forçado a passar pelo TURN, repetida na Etapa 10 com o coturn da VPS.
- **JS inicial (da 1a em diante):** teto 100 KB gzip (revisto na 1c por decisão do dono; era 90 KB), que é o limite do `TamanhoDoJsInicialTest` (`LIMITE_BYTES = 102_400`), e meta 80 KB, perseguida numa etapa de performance; os planos verificam o teto. Lazy da revelação não reduz (o helper de preload do Vite custa ~714 bytes). Acima do teto, avaliar preact/compat.
- **Critério do piloto e rampa de capacidade (3 → 5 → 10):** confirmar com o dono antes de abrir o cadastro na Etapa 11.
- **Paridade com o mercado (2026-11-22), padrões configuráveis aceitos pelo dono:** idade aprovada com `AgeRange.Low ≥ 21`, recusada com `AgeRange.High < 18`, prova de vida com confiança ≥ 90; contas com menos de 7 dias: 200 mensagens, 10 imagens e 3 convites privados por dia; triagem de imagem bloqueia com pontuação NSFW ≥ 0,90 e manda à fila de 0,50 a 0,90.
- **Feedback pós-encontro:** sai da Etapa 11 (Task 2) para a Etapa 5 (Task 18), com a migração `V89`; a Etapa 11 só o mede.
