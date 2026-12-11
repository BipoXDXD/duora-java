# Duora: Antes da primeira estrela

[![CI](https://github.com/BipoXDXD/duora-java/actions/workflows/ci.yml/badge.svg)](https://github.com/BipoXDXD/duora-java/actions/workflows/ci.yml)

Demonstração local para duas pessoas. Uma cria um terraço e envia o convite; a outra entra por
ele. Juntas, cada uma com as próprias peças (telescópio, manta e rádio de um lado; banco,
lanterna e garrafa térmica do outro), montam o terraço em seis lugares. Quando as duas confirmam
a mesma composição, anoitece e o céu é revelado com um resultado que depende do que cada uma
escolheu. Dá para voltar a ajustar e revelar de novo.

![Terraço em montagem no desktop: peças das duas pessoas nos seis lugares, ao crepúsculo](docs/capturas/colocacao-1440x900.webp)

![Céu revelado no desktop depois que as duas pessoas confirmaram a mesma composição](docs/capturas/final-1440x900.webp)

| Entrada | Montagem | Espera | Revelação |
|---|---|---|---|
| ![Tela de entrada no celular](docs/capturas/entrada-390x844.webp) | ![Montagem do terraço no celular](docs/capturas/colocacao-390x844.webp) | ![Espera pela confirmação da outra pessoa no celular](docs/capturas/espera-390x844.webp) | ![Céu revelado no celular](docs/capturas/final-390x844.webp) |

## Arquivos e execuções locais

Todo código, worktree, clone, plano, relatório, captura, log e temporário do projeto deve ficar
dentro da raiz original do repositório. Use `.claude/tmp/<execucao>` dessa raiz para `TMPDIR` e
`java.io.tmpdir`, conforme a preparação em [Gates de merge](docs/gates-de-merge.md).
Ferramentas, SDKs e caches globais normais continuam em seus locais próprios.

Execuções pesadas locais precisam de janela coordenada e compartilham um único lock:
`.claude/locks/duora-pesado.lock` na raiz original, inclusive entre worktrees e clones. Preserve
fontes e evidências antes de uma limpeza autorizada; lock livre não libera a janela por si só.

## Experimentar localmente

Pré-requisitos: JDK 25 e Docker (veja [Banco local](#banco-local)). O Maven vem pelo wrapper
(`./mvnw`).

```sh
./mvnw spring-boot:run
```

O `spring-boot:run` liga o perfil `verificacao-falsa`: a verificação de idade usa a prova de vida e
o documento falsos, sem chamar a AWS. Fora dele, a aplicação só sobe com
`duora.verificacao.provedor` e `duora.verificacao.documento.provedor` configurados.

1. Abra <http://127.0.0.1:8080> numa janela normal, escolha um apelido e crie o terraço.
2. Copie o link do convite e abra-o numa janela anônima (ou em outro navegador): cada janela
   precisa do próprio cookie para ser uma pessoa diferente.
3. Montem o terraço e confirmem as duas.

## Banco local

O Duora usa PostgreSQL 18 com migrações do Flyway (`src/main/resources/db/migration`). Deixe o
Docker Desktop aberto antes de rodar `./mvnw verify`, `./mvnw -Pe2e verify` ou
`./mvnw spring-boot:run`:

- `spring-boot:run` sobe o serviço `postgres` do `compose.yaml` numa porta efêmera do loopback,
  conecta sozinho e o derruba ao sair. Os dados ficam no volume `duora-pg`.
- Os testes sobem um único Postgres 18 por JVM pelo Testcontainers (URL `jdbc:tc:` em
  `src/test/resources/config/application.properties`), removido quando a JVM termina.
- Em produção (`prod`), a conexão vem de `DUORA_DB_URL`, `DUORA_DB_USUARIO` e `DUORA_DB_SENHA`, sem
  valor padrão, e o compose fica desligado.

## TURN local

A fundação TURN usa `coturn/coturn:4.19.2-r0` no profile Compose `voz`. O boot habitual
continua subindo apenas o banco. O serviço publica 3478 TCP/UDP e 49160–49200 UDP somente no
loopback; o adapter permanece desligado com `duora.turn.habilitado=false`.

A base `infra/coturn/turnserver.conf` não contém segredo nem libera peers privados. A fixture de
`CoturnTest` cria uma cópia privada e acrescenta somente os peers exatos do teste. Ela mantém o
segredo em RAM e em arquivo 0600, dentro de diretório 0700, montado como somente leitura. O
container executa com o UID/GID do dono e sem logs. O teste remove seus próprios recursos ao sair.
Não acrescente exceções locais à base compartilhada.

Para uma configuração local autorizada, use os caminhos de `.env.exemplo`; o arquivo completo do
coturn deve ser privado e informar `static-auth-secret`. O Spring lê o mesmo segredo pelo arquivo
privado `duora.turn.segredo` em `DUORA_TURN_SEGREDOS_DIR` (diretório terminado em `/`). Gere ao menos
32 caracteres aleatórios e crie diretório 0700/arquivos 0600 desde o início. Informe somente
caminhos e UID/GID ao processo; não coloque o segredo em variável de ambiente, argumento, Git ou
log. Ativar TURN sem segredo válido impede o boot. O profile é explícito:

```sh
docker compose --profile voz up --detach --no-deps coturn
```

A emissão usa HMAC-SHA1/Base64, username `expiraUnix:nonce` e TTL de 600 segundos a partir do
instante fornecido pelo chamador (PG no fluxo integrado). A expiração recusa novas alocações e não
promete interromper mídia já autorizada. A [evidência local do spike](docs/evidencias/voz/turn-spike.md),
o [ADR 0013](docs/adr/0013-voz-webrtc-e-coturn.md), a [API de voz](docs/api-voz.md) e o quadro
de [validação da voz](docs/evidencias/voz/validacao.md) registram contrato, provas locais e limites;
TURN público, microfone real e 4G permanecem fora dessa prova (Etapa 10).

## Front

O front fica em `frontend/` (React 19, TypeScript, Tailwind e Vite). O `./mvnw` baixa Node e pnpm
em `frontend/node/` e roda instalação, lint, testes e build do front; o build vai para
`target/vite/` e entra no jar, servido pelo Spring em `/app/`.

No primeiro build (e na CI até o cache valer), o log mostra
`[ERROR] Downloading the pnpm … binary for …`. É esperado: o pnpm avisa o download no stderr, e o
`frontend-maven-plugin` registra todo stderr como `[ERROR]`. O build não falha por isso; uma falha
de verdade aparece no código de saída.

Para mexer no front com recarga instantânea, suba o Spring em 8080 e o Vite em outro terminal:

```sh
./mvnw spring-boot:run                       # API em 127.0.0.1:8080
cd frontend && PATH="$PWD/node:$PATH" node node/node_modules/pnpm/bin/pnpm.mjs dev
```

O Vite serve o app e repassa `/api` para o Spring em 8080 (os binários de `/assets/` vêm de
`src/main/resources/static`). Os outros scripts, com o mesmo prefixo: `lint` (ESLint e Prettier,
sem avisos), `test` (Vitest) e `build` (`tsc -b` e build do Vite).

Tamanho do JS inicial (o `index` e o chunk de polling pré-carregado): cerca de 90 KB em gzip
nível 9, sem contar CSS, fontes e imagens. A meta é 80 KB e fica para uma etapa de performance:
carregar a revelação sob demanda não reduz o número, porque o helper de preload do Vite custa mais
do que ela. O `TamanhoDoJsInicialTest` mede a cada `./mvnw verify` (resultado em
`target/tamanho-js-inicial.txt`) e só falha acima de 100 KB, o teto aceito.

## Instalar no Android (teste local)

O Duora é um PWA: com o manifest e o service worker, o Chrome do Android o instala como app. Com
o celular ligado por USB e a depuração USB ativa:

1. `./mvnw spring-boot:run`
2. `adb reverse tcp:8080 tcp:8080`
3. Abra <http://localhost:8080> no Chrome do Android.
4. Menu (⋮) → "Instalar app".

A porta tem de ser a mesma nos dois lados do `adb reverse`: o servidor só aceita pedidos com
`Host` de loopback (`localhost`, `127.0.0.1` ou `[::1]`) na própria porta. O `localhost` também
conta como origem segura, que o service worker exige. A prova automatizada roda num emulador
Android, com os scripts de `scripts/android/`.

### Emulador Android (só local)

Os scripts de `scripts/android/` rodam só na máquina de desenvolvimento: a CI não os executa. A
imagem padrão do emulador é arm64 (`google_apis_playstore;arm64-v8a`), feita para Mac com Apple
Silicon; em outra arquitetura, troque-a por `DUORA_AVD_IMAGEM`. Precisa de Node 22 ou mais novo
para o `pwa-check.mjs`.

```sh
scripts/android/emulador.sh instalar   # SDK, imagem com Play Store e o AVD duora-pixel (Pixel 7)
scripts/android/emulador.sh subir      # liga o emulador sem janela e espera o boot
scripts/android/emulador.sh status     # SDK, AVD e se o emulador está ligado
scripts/android/emulador.sh descer     # desliga o emulador

./mvnw spring-boot:run                 # em outro terminal; a porta padrão é 8080
node scripts/android/pwa-check.mjs --porta 8080
node scripts/android/voz-check.mjs --porta 8080 --sessao <arquivo-0600.json>
```

O `pwa-check.mjs` abre o app no Chrome do emulador, confere a instalabilidade pelo DevTools, exige o
terraço na largura 1800 com o aparelho em pé, captura a tela em pé e deitada (e devolve a rotação de
antes), instala o app, abre o app instalado e exige o modo standalone, sem a barra do navegador. O
resultado (JSON e as capturas `-em-pe`, `-deitado`, `-standalone` e `-home`) fica em
`target/android/`. O `voz-check.mjs` lê a sessão apenas de arquivo `0600` (sem cookie em argumento ou
log), valida chamada de voz WebRTC/TURN no emulador e grava apenas agregados em
`target/android/voz-relatorio.json`. A ordem dos passos e a volta da rotação têm testes que rodam sem
emulador: `node --test 'scripts/android/*.test.mjs'`. Eles ficam fora do `./mvnw verify`: a CI os roda
num passo próprio, depois do verify, com o Node que ele baixou em `frontend/node`.

Atenção: `emulador.sh instalar` aceita sozinho as licenças do Android SDK (`sdkmanager
--licenses`). Leia as licenças antes de rodar se isso importa para você.

## Testes

```sh
./mvnw verify          # formatação (Spotless), compilação com -Werror, testes de regras, API e contraste
./mvnw -Pe2e verify    # inclui as jornadas Playwright no Chromium, com capturas em target/e2e-capturas
```

Localmente, o perfil `e2e` roda no Chromium. Para outro navegador, use
`-Dnavegador=chromium|firefox|webkit`; na primeira execução, o Playwright o baixa. A CI
(`.github/workflows/ci.yml`) roda o `verify` e uma matriz e2e com os três navegadores. O
`InstalabilidadeIT` sempre usa o Chromium completo, porque é o Chrome quem diz se o app pode ser
instalado; por isso todo job e2e instala também o `chromium`.

## Deploy (Coolify)

Os itens abaixo orientam a configuração do projeto; não são uma auditoria da instalação atual.
O SHA efetivamente servido e a estratégia do primeiro rollout compartilhado não foram confirmados.

A imagem de produção sai do `Dockerfile` da raiz (JRE 25 no Ubuntu 24.04, com o libvips 8.15 que o
boot exige). A CI a constrói e confere no job `imagem` (`scripts/ci/checar-imagem.sh`).

- **Build Pack:** Dockerfile. **Porta:** 8080.
- **Armazenamento persistente obrigatório:** um Volume Mount com Destination Path `/dados/imagens`.
  Sem ele, as fotos somem a cada deploy. O processo roda com o UID 10001; um volume novo herda o
  dono da imagem, mas um Directory Mount precisa pertencer a esse UID.
- **Domínio e proxy:** `DUORA_URL_PUBLICA` é obrigatória e precisa bater com o domínio servido
  (por exemplo, `https://meetduora.com`, sem barra final). Os filtros aceitam o `Host` desse
  domínio e exatamente essa origem no `Origin`, além do loopback. Não use labels do Traefik que
  reescrevam `Host` ou `Origin` (por exemplo, para `127.0.0.1:8080`): elas não são necessárias e
  anulam a checagem de mesma origem. Se existirem de deploys anteriores, remova-as.
- **IP do visitante:** em produção o app confia em `CF-Connecting-IP`. A rota do app no Traefik
  precisa aceitar só os IPs do Cloudflare, aplicado antes do deploy (`infra/README.md`, "IP real do
  visitante"); sem isso, o IP pode ser forjado.
- **Tempo real:** `GET /api/eventos` é um stream SSE (ADR 0002). O servidor envia
  `X-Accel-Buffering: no` e um `stream.batimento` a cada 25 s. Bufferização e timeout devem ser
  conferidos no proxy efetivo; a configuração e a estratégia de rollout do Coolify não foram
  verificadas nesta entrega. Se o proxy cortar o stream, o cliente tenta retomar com `ultimoId`
  dentro do histórico disponível; fora dele recebe estado inicial. Não há promessa de reproduzir
  todos os eventos intermediários. A métrica `duora.eventos.aberturas` ajuda a investigar
  reconexões excessivas, sem diagnosticar sozinha a causa.
- **Healthcheck:** a imagem declara `HEALTHCHECK` em `/actuator/health`. O Coolify só o usa com o
  Healthcheck do painel desligado; ligado, o do painel o substitui.
- **Variáveis de ambiente** (a imagem já define `SPRING_PROFILES_ACTIVE=prod`,
  `SERVER_ADDRESS=0.0.0.0` e `DUORA_IMAGENS_DIR=/dados/imagens`; sem as demais, o boot falha):
  - banco: `DUORA_DB_URL`, `DUORA_DB_USUARIO`, `DUORA_DB_SENHA`;
  - e-mail (Resend): `RESEND_API_KEY`;
  - conta: `DUORA_SEGREDO_EMAIL`, `DUORA_URL_PUBLICA`, `TURNSTILE_SITE_KEY`, `TURNSTILE_SECRET`;
  - legal: `DUORA_EMAIL_ENCARREGADO`;
  - verificação e moderação de fotos (AWS): `DUORA_AWS_VERIFICACAO_ACCESS_KEY_ID`,
    `DUORA_AWS_VERIFICACAO_SECRET_ACCESS_KEY`, `DUORA_AWS_PAPEL_CAPTURA_ARN`.
- **Web Push (opcional, ADR 0009):** nasce desligado, e o boot não depende dele. Para ligar, defina
  `DUORA_PUSH_HABILITADO=true` com o par VAPID em `DUORA_VAPID_PUBLICA` e `DUORA_VAPID_PRIVADA`;
  ligado sem as duas chaves, o boot falha. Gere o par com o teste manual `GerarChavesVapid`, que só
  imprime as duas linhas na saída, sem gravar arquivo:
  `./mvnw test -Dtest=GerarChavesVapid -Dvapid.gerar=sim -DenableOutErrElements=false` (a última
  opção tira a saída do relatório XML em `target/`). Trocar o par invalida as inscrições existentes.

## Arquitetura

- `game`: regras puras (composição, portão da primeira peça, confirmações, revelação), sem
  framework, testadas sem HTTP.
- `room`: no protocolo compartilhado, PostgreSQL é a autoridade das salas anônimas, pareadas e
  privadas. Cada operação reconstitui o modelo, aplica regras e grava snapshot e índices na mesma
  transação, sob guarda global de registry; não depende de afinidade a uma JVM. REST (`/api`),
  visão de quem pede, `ETag`/`304` e expiração permanecem. O snapshot contém apelidos, contas
  autenticadas, assentos/reservas, contatos e estado do jogo. Detalhes, retenção e limites no
  [ADR 0010](docs/adr/0010-estado-compartilhado-de-salas-e-streams.md).
- `eventos`: SSE com limite global de três conexões por conta, leases e revogação no PostgreSQL.
  Eventos duráveis têm histórico limitado; efêmeros usam uma mailbox temporária por conexão,
  sem replay. Emissores e filas de transporte continuam locais. O protocolo e o prazo saudável
  de fencing estão no [ADR 0002](docs/adr/0002-sse-e-post-para-tempo-real.md).
- Frontend em React, TypeScript e Tailwind (`frontend/`), construído pelo Vite no build do Maven e
  servido pelo Spring em `/app/` (arquivos com hash, cache imutável); os binários de `/assets/` ficam
  em `src/main/resources/static`. Polling encadeado de 2 s com recuo em falhas (2, 4, 8 e 15 s), num
  chunk próprio.
- Segurança: credenciais de sessão e assento em cookies `HttpOnly; SameSite=Strict`, persistidas
  só como resumos. O convite é um segredo separado: seu valor fica em claro enquanto precisa ser
  reapresentado; a resposta idempotente da criação privada também guarda uma cópia, inclusive após
  encerramento ou exclusão, até a coleta de retenção. Consumir/encerrar invalida o ingresso e não é
  desfeito por recuperar essa resposta. Mutações exigem o cabeçalho `X-Duora`, e `Origin` e
  `Host` são conferidos contra o loopback e o domínio de `duora.url-publica` (proteção contra CSRF
  e DNS rebinding).

## Assets

A cena é renderizada no Blender a partir de `assets/source/blender/cena.py`; os seis props vêm de
modelos gerados no Hi3D. Origem, licença e status de cada arquivo estão em
[`assets/manifest.md`](assets/manifest.md), assim como o comando para regenerar os renders. Os GLBs
originais são grandes e ficam fora do Git.

## Decisões

- Polling encadeado com `ETag` em vez de WebSocket: duas pessoas e mudanças lentas não pedem conexão aberta.
- Sem Spring Security: cookie `SameSite=Strict`, conferência de `Origin` e o cabeçalho `X-Duora` cobrem o CSRF de uma API local.
- Estado compartilhado em PostgreSQL: salas expiram logicamente após 30 minutos sem ação válida;
  consultar não renova esse prazo. O protocolo novo permite retomar entre nós que o implementam,
  sujeito aos testes de integração e aos limites de transição do ADR 0010.
- Câmera ortográfica no Blender: cada prop vira um único sprite, que serve em qualquer lugar do piso sem distorção.

## Limitações

- Em desenvolvimento, escuta só em `127.0.0.1`; a imagem de produção escuta em todas as interfaces
  do contêiner (veja [Deploy (Coolify)](#deploy-coolify)).
- A primeira transição da versão antiga, com salas anônimas em memória, para o protocolo
  compartilhado não importa essa memória nem garante continuidade dessas salas. Dois nós novos
  não provam compatibilidade com um nó antigo. Rollout e versão efetiva em produção não foram
  confirmados; não há alteração de infraestrutura nesta entrega.
- Há contas, perfis, sessões e históricos técnicos mínimos. Encerrar uma sala remove o snapshot,
  o convite reapresentável e os vínculos diretos de conta quando a gravação confirma; mantém
  metadados de encerramento e hashes de assento em uma lápide. Respostas idempotentes e eventos
  têm retenção própria. Não há promessa de anonimização irreversível ou eliminação imediata de
  todas as cópias, backups ou registros de recuperação do banco.
- Mutações de até 80 registros de sala são serializadas no banco. Coordenação SSE acrescenta
  SQL periódico e por envelope; múltiplos nós não implicam throughput linear ou disponibilidade
  durante falha do banco. Não há benchmark de capacidade nesta entrega.
- Revogação em até 3 s é o contrato de fencing lógico e acionamento de encerramento com banco,
  pool e agendador saudáveis. Não é prazo físico de entrega ou retirada de bytes já autorizados,
  bufferizados ou em voo.

## Status

A documentação descreve o candidato de salas e streams compartilhados. A integração das frentes,
as provas com duas portas HTTP e os gates completos do SHA/base finais ainda precisam ser
confirmados; compilar ou passar um foco não substitui essa prova. O gate visual macOS do candidato
anterior passou duas capturas e 22 comparações com a referência histórica intacta; ele não aprova
por herança a integração nova. Consulte os [gates de merge](docs/gates-de-merge.md).
O aceite humano de arte/áudio e o playtest com duas pessoas continuam separados da validação técnica.

## Para onde vai

A Duora vai virar uma rede social de amizade e namoro em que cenários como este terraço são o lugar
do encontro: pareamento por filtros de idade e distância, voz entre conexões mútuas e PWA instalável.
O desenho e as etapas estão em [`docs/superpowers/specs/2026-11-21-duora-social-design.md`](docs/superpowers/specs/2026-11-21-duora-social-design.md).

## Licença

- Código: licença [MIT](LICENSE), que vale só para o código.
- Assets (céu, cena, props, áudio e capturas): [Creative Commons Attribution 4.0 International
  (CC BY 4.0)](LICENSE-ASSETS), com atribuição a BipoXDXD. Origem de cada um em
  [`assets/manifest.md`](assets/manifest.md).
- Fontes: SIL Open Font License 1.1, com o texto da licença ao lado de cada arquivo em
  `src/main/resources/static/assets/fonts/`.
