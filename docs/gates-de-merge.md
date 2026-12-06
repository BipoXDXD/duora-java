# Gates para autorizar merge

O merge exige revisão independente aprovada e todos os gates abaixo verdes para o commit
e a base atuais. Nenhum comando de validação usa flags para pular testes ou formatação.

## Área local e coordenação

Todo novo código, worktree, clone, plano, relatório, captura, log e temporário do projeto fica
dentro da raiz original do repositório. Use `.claude/tmp/<execucao>` para temporários e mantenha
as evidências dentro dessa raiz, associadas ao SHA executado. Ferramentas, SDKs e caches globais
normais continuam nos locais próprios; essa regra não exige migrá-los.

O exemplo abaixo deduz a raiz original nos worktrees ligados ao mesmo diretório Git. Em clone
independente, defina `DUORA_RAIZ` antes para a raiz original; o clone não cria outra âncora.
As variáveis valem para esta sessão de comandos, sem alterar configuração global:

```sh
if [ -z "${DUORA_RAIZ:-}" ]; then
  DUORA_RAIZ="$(git rev-parse --path-format=absolute --git-common-dir)"
  DUORA_RAIZ="$(cd "$DUORA_RAIZ/.." && pwd -P)"
fi
mkdir -p "$DUORA_RAIZ/.claude/tmp" "$DUORA_RAIZ/.claude/locks"
DUORA_EXECUCAO="$(mktemp -d "$DUORA_RAIZ/.claude/tmp/gate-XXXXXXXX")"
export TMPDIR="$DUORA_EXECUCAO"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Djava.io.tmpdir=\"$DUORA_EXECUCAO\""
DUORA_LOCK="$DUORA_RAIZ/.claude/locks/duora-pesado.lock"
```

Após obter a janela coordenada, cada comando pesado local deve tomar esse mesmo lock, mesmo
que rode em outro worktree. Lock livre não substitui a liberação da janela. Exemplo de execução
limpa, com prevenção de suspensão no macOS:

```sh
(
  until mkdir "$DUORA_LOCK" 2>/dev/null; do sleep 15; done
  trap 'rmdir "$DUORA_LOCK"' EXIT
  if command -v caffeinate >/dev/null 2>&1; then
    caffeinate -dims ./mvnw -B clean verify
  else
    ./mvnw -B clean verify
  fi
)
```

Não remova lock ou recursos de outra execução. Antes de `clean`, preserve fontes, relatórios e
capturas necessários dentro da raiz, fora das pastas que o comando vai limpar. As instruções
de coordenação acima são locais; os jobs da CI mantêm seus ambientes efêmeros próprios.

## Isolamento das jornadas no PostgreSQL

Cada job da matriz E2E tem runner e processo próprios. Dentro de uma JVM, a configuração de
teste pode compartilhar o mesmo PostgreSQL entre contextos Spring: `TC_DAEMON` mantém o
contêiner local vivo entre contextos; a CI visual no macOS usa o PostgreSQL do runner.
Esse isolamento de execução não separa os dados das classes no mesmo banco.

As salas persistem no PostgreSQL. `@DirtiesContext(AFTER_CLASS)` encerra o contexto Spring,
mas não apaga suas linhas. O contrato da fixture `IsolamentoSqlDasJornadas` é atribuir um
schema exclusivo a cada contexto/classe de jornadas, com datasource e Flyway apontando para
esse mesmo schema. Na finalização da classe (`afterTestClass`), a aplicação e o pool devem
estar fechados antes de remover somente o schema criado pela fixture. A limpeza preserva
`public` e os schemas alheios, sem truncamento global.

O isolamento mantém o limite de produção de 20 salas anônimas ativas e as 274 jornadas E2E
existentes por navegador, com a mesma descoberta, seleção e expectativas. A aprovação desse
contrato depende da execução dos gates completos e dos XMLs no SHA final; sua documentação
não comprova runtime verde.

## Gates obrigatórios

| Gate obrigatório | Comando local | Job da CI |
| --- | --- | --- |
| Formatação, compilação, lint/build/Vitest, unidade e API Java | `./mvnw -B verify` | `verify` |
| Captura Chromium do HEAD e comparação visual histórica em macOS arm64 | `./mvnw -B -Pvisual verify` | `visual` |
| Jornadas Chromium | `./mvnw -B -Pe2e verify -Dnavegador=chromium` | `e2e (chromium)` |
| Jornadas Firefox | `./mvnw -B -Pe2e verify -Dnavegador=firefox` | `e2e (firefox)` |
| Jornadas WebKit | `./mvnw -B -Pe2e verify -Dnavegador=webkit` | `e2e (webkit)` |
| Scripts Android | `frontend/node/node --test 'scripts/android/*.test.mjs'` | `verify` |
| Imagem de produção | `docker build -t duora-java:ci .` e `scripts/ci/checar-imagem.sh duora-java:ci` | `imagem` |

As suítes com Spring exigem PostgreSQL 18 e libvips. Os jobs Linux usam Testcontainers/Docker;
o job visual macOS prepara seu PostgreSQL efêmero conforme descrito abaixo. Localmente, a
configuração padrão continua usando Docker. Instale os navegadores da versão do Playwright
declarada no POM antes dos gates de navegador. No desenvolvimento local, execute
as suítes pesadas em série sob o lock global e com prevenção de suspensão da máquina.

Após trocar de branch ou de conjunto de migrações, use uma execução limpa antes de atribuir
resultados ao candidato: por exemplo, `./mvnw -B clean verify`,
`./mvnw -B -Pvisual clean verify` e `./mvnw -B -Pe2e clean verify -Dnavegador=chromium`
(analogamente para Firefox/WebKit), após preservar as evidências anteriores. A limpeza evita
classes/resources/XMLs residuais; não altera a seleção de testes. Vincule comandos, fontes e
relatórios ao SHA/base efetivamente executados.

O run [46576197798](https://github.com/BipoXDXD/duora-java/actions/runs/46576197798),
no SHA `a910dcf3ce445f4eaa2bde721a28f70dea1cb949`, concluiu o gate macOS com duas capturas e
22 comparações, sem falhas/erros/skips, preservando os goldens. É evidência anterior à integração
de múltiplas instâncias: cada novo candidato final precisa executar seu gate completo.

## Casos visuais e lifecycle

Os três casos permanecem no mesmo arquivo/classe, com os nomes e asserts originais:

| Caso antes e depois (`ComparacaoVisualTest`) | Comando anterior na CI | Execução obrigatória atual |
| --- | --- | --- |
| `imagensIguaisTemZeroDiferencas` | `./mvnw -B -q verify`, Surefire | `./mvnw -B verify`, Surefire, job `verify` |
| `umPixelMudadoAlemDoLimiteConta` | `./mvnw -B -q verify`, Surefire | `./mvnw -B verify`, Surefire, job `verify` |
| `capturasIguaisApagamODiffDeUmaRodadaAnterior` | `./mvnw -B -q verify`, Surefire | `./mvnw -B verify`, Surefire, job `verify` |

Os comandos anteriores abaixo são históricos, conforme os JavaDocs de `VisualIT` e
`ComparacaoVisualTest`, a CI e o POM no commit `9f40d34`. Não são comandos de aprovação atuais.
As fontes dos dois comandos visuais são
`9f40d34:src/test/java/bipotheking/net/duora/e2e/VisualIT.java` e
`9f40d34:src/test/java/bipotheking/net/duora/visual/ComparacaoVisualTest.java`.

| Casos do mapa | Comando anterior exato | Local anterior | Comando e local atuais |
| --- | --- | --- | --- |
| Duas capturas `VisualIT#capturaOsEstadosDoTerraco`, 1440×900 e 390×844 | `./mvnw -q -Pe2e verify -Dit.test=VisualIT -Dvisual.saida=<dir>` | Failsafe, `target/failsafe-reports`; PNGs em `<dir>`; exigia propriedade de saída e Chromium | `./mvnw -B -Pvisual verify`; Failsafe, `target/visual-captura-reports`; PNGs em `target/visual-capturas` |
| Todos os 22 IDs PNG do quadro abaixo, factory `capturasDeDepoisBatemComAsDeAntes` | `./mvnw -q test -Dtest=ComparacaoVisualTest -Dvisual.antes=<dir> -Dvisual.depois=<dir>` | `ComparacaoVisualTest`, Surefire, `target/surefire-reports`; factory condicional às duas pastas; diffs em `<depois>/diff/` | `./mvnw -B -Pvisual verify`; `ComparacaoVisualIT`, Failsafe, `target/visual-comparacao-reports`; diffs em `target/visual-capturas/diff/` |

Os dois `<dir>` da comparação representavam pastas distintas: referência histórica e capturas
novas. A execução antiga com as propriedades também coletava os três unitários do comparador.
No `verify` anterior da CI, somente a factory real era omitida por falta das propriedades;
os três unitários rodavam normalmente.

A matriz E2E anterior usava
`./mvnw -B -Pe2e -DskipUnitTests=true -Dspotless.check.skip=true verify -Dnavegador=${{ matrix.navegador }}`
em `9f40d34:.github/workflows/ci.yml`. Esse comando com flags de omissão é apenas registro
histórico. Os comandos atuais da matriz, sem essas flags, são os da tabela de gates obrigatórios.

`ReferenciasVisuaisTest` verifica rejeição
de referências alteradas, ausentes ou omitidas, nomes duplicados ou fora da pasta e PNG extra.

A fábrica real `capturasDeDepoisBatemComAsDeAntes` saiu de `ComparacaoVisualTest` para
`ComparacaoVisualIT`. Ela não tem condições que possam omitir execução. O perfil `visual`
limpa somente suas capturas e relatórios na fase `initialize`, executa `VisualIT` na fase
`integration-test`, executa `ComparacaoVisualIT` na fase `post-integration-test` e verifica
os dois sumários Failsafe em `verify`. A execução `default` é a mesma herdada do
`spring-boot-starter-parent`: sua seleção é limitada à captura. Criar somente IDs novos deixaria
uma execução herdada ampla rodar todas as jornadas antes da captura. O modelo efetivo esperado é:

| Execução Failsafe no perfil visual | Fase/goal | Seleção e efeito |
| --- | --- | --- |
| `default` | `integration-test` | Somente `VisualIT`: duas capturas, Chromium |
| `comparar-visual` | `post-integration-test` / `integration-test` | Somente `ComparacaoVisualIT`: 22 comparações |
| `default` | `verify` | Agrega os sumários de captura e comparação |

O perfil `e2e` também usa a execução `default`, com a seleção completa das jornadas e sua
configuração própria. O `verify` sem perfis não ativa Failsafe.
Zero testes, arquivo ausente, manifesto inválido,
hash diferente ou comparação reprovada fazem o gate falhar.

`VisualIT` produz duas jornadas de captura, uma por viewport. `ComparacaoVisualIT` autentica
o manifesto histórico e os 22 PNGs e registra um teste dinâmico por arquivo. Todos os estados
abaixo são comparados nos dois tamanhos, totalizando 22 casos. Para cada PNG do quadro,
o ID dinâmico continua sendo o próprio nome do arquivo: antes estava em
`ComparacaoVisualTest#capturasDeDepoisBatemComAsDeAntes`, condicional às pastas; depois está
em `ComparacaoVisualIT#capturasDeDepoisBatemComAsDeAntes`, obrigatório via
`./mvnw -B -Pvisual verify`, job `visual`, relatório `target/visual-comparacao-reports`:

| Estado | Desktop | Celular |
| --- | --- | --- |
| com-pecas | `com-pecas-1440x900.png` | `com-pecas-390x844.png` |
| confirmar-saida | `confirmar-saida-1440x900.png` | `confirmar-saida-390x844.png` |
| convite | `convite-1440x900.png` | `convite-390x844.png` |
| encerrado | `encerrado-1440x900.png` | `encerrado-390x844.png` |
| entrada | `entrada-1440x900.png` | `entrada-390x844.png` |
| entrada-convite | `entrada-convite-1440x900.png` | `entrada-convite-390x844.png` |
| montagem | `montagem-1440x900.png` | `montagem-390x844.png` |
| revelado | `revelado-1440x900.png` | `revelado-390x844.png` |
| selecionando | `selecionando-1440x900.png` | `selecionando-390x844.png` |
| sinal | `sinal-1440x900.png` | `sinal-390x844.png` |
| sugerindo | `sugerindo-1440x900.png` | `sugerindo-390x844.png` |

O perfil `e2e` executa as jornadas no motor pedido. Captura e comparação pertencem ao gate
`visual` separado e obrigatório, evitando uma condição Chromium que omitiria casos em
Firefox/WebKit. Capturas, diffs e relatórios visuais são publicados mesmo em falha da CI.
A referência é do macOS. O job visual usa o runner padrão `xcode-27` arm64 para aproximar o
ambiente histórico; compatibilidade dos pixels precisa ser demonstrada pelo run real.
Diferenças devem ser diagnosticadas por inspeção dos diffs; o build nunca substitui a referência
nem amplia limites.

## Serviços reais fora do gate padrão

`VerificacaoAwsSmokeIT` é um smoke opt-in de serviços reais AWS, com custo, credenciais e
imagens fornecidas para esse fim. `TurnstileChavesDeTesteIT` usa a rede real da Cloudflare.
Ambos permanecem fora dos gates padrão; isso não comprova os serviços reais. Sua execução
exige uma tarefa própria e autorização aplicável. Os testes de unidade, API e jornadas usam
os provedores de teste já definidos pelo projeto. Registre os dois smokes como não executados
quando não forem realizados; não contabilize sua exclusão como cobertura real.

As exclusões preexistentes são documentadas em [Etapa 2a, Task P2 e dúvidas da trilha C](superpowers/plans/2026-11-23-etapa-2a-contas.md)
e em [Etapa 2b, restrições globais e smokes reais](superpowers/plans/2026-11-27-etapa-2b-verificacao.md).
Somente `VisualIT` passa de ferramenta opt-in a gate padrão obrigatório nesta mudança.

O job `imagem` verifica o empacotamento e as propriedades da imagem. O Dockerfile mantém o
empacotamento com `skipTests`/`skipUnitTests` (Java e Vitest), pois Testcontainers exige Docker;
os testes completos são obrigação dos jobs anteriores e dos gates acima.

## Evidência XML da CI

Cada job Maven publica o diretório completo `target/surefire-reports`, incluindo XMLs e
relatórios de texto, mesmo em falha: `junit-verify`, `junit-visual` e
`junit-e2e-<navegador>`. Os artefatos `visual-chromium` e `e2e-capturas-<navegador>` continuam
publicando capturas, diffs e XMLs Failsafe. O upload dos relatórios unitários/API falha se
não encontrar arquivos.

Após cada gate, `scripts/ci/conferir-relatorios-junit.py` verifica todas as pastas JUnit
aplicáveis ao job. Ele exige XMLs `TEST-*.xml`, contadores inteiros consistentes com os casos,
algum teste executado em cada pasta e zero `skipped`, `failures` e `errors`. Também rejeita
os elementos individuais `skipped`, `failure` e `error`, mesmo com resumo zerado. O checker
roda com `if: always()`; o upload permanece ativo se a conferência reprovar.

Essa conferência cobre os XMLs produzidos. A revisão do denominador e a execução dos comandos
completos continuam obrigatórias: o checker não infere uma classe de teste removida da coleta.
Os testes leves da CLI rodam no job `verify` com
`python3 -B -m unittest discover -s scripts/ci -p 'test_*.py' -v`.

## Prazo dos jobs de navegador

A matriz E2E tem timeout de 30 minutos. No run 46557248676, Chromium executou os 273 casos
com zero skips/falhas/erros em 18m07 de Maven (19m24 de job). Firefox completou os mesmos
273 casos em 18m46 de Maven e foi encerrado pelo limite de 20 minutos antes dos passos finais;
WebKit também foi interrompido antes de concluir. A diferença de cerca de 1m17 entre Maven
e job Chromium evidencia tempo adicional de setup e publicação. Os 30 minutos dão margem
para esse trabalho e para a variação entre os motores. Isso não é prova de execução do
próximo commit: a matriz inteira precisa concluir e publicar os relatórios.

O timeout visual foi ampliado para 30 minutos (no run 47586396959 todos os testes, checagens JUnit,
uploads e cleanup passaram dentro de 20 minutos, mas o job foi cancelado em 20m14s durante o
post-save do cache do Playwright). No run 46557248676, a execução visual havia revelado uma falha de
herança do lifecycle, corrigida controlando a execução `default`; aumentar o prazo sem essa correção
não teria resolvido a seleção e a ordem.

## Ambiente do gate visual histórico

Somente o job `visual` usa `xcode-27`, runner hospedado padrão macOS arm64. `verify`, a matriz
E2E completa nos três motores e `imagem` continuam em Ubuntu 24.04. O repositório é público;
[GitHub documenta a gratuidade dos runners padrão em repositórios públicos](https://docs.github.com/en/actions/reference/runners/github-hosted-runners).
O [inventário de xcode-27](https://raw.githubusercontent.com/actions/runner-images/main/images/macos/xcode-27-arm64-Readme.md)
consultado informa macOS 27.0.1, imagem 20261123.0387.2; o controle local verde usou 27.2.1.
Isso aproxima major/arquitetura, sem garantir equivalência de rasterização, tempos ou pixels.

No runner efêmero, Homebrew instala `vips` e [`postgresql@18`](https://formulae.brew.sh/formula/postgresql@18).
`initdb` cria um cluster próprio sob `RUNNER_TEMP`, com autenticação SCRAM e a credencial
sintética `test/test` já esperada pelas fixtures de concorrência. `pg_ctl` inicia somente esse
cluster em `127.0.0.1:55432`, sem socket Unix, e cria o banco sintético `duora`. O job fornece
`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` e `SPRING_DATASOURCE_PASSWORD` explícitos;
não altera a URL padrão versionada nem o pool de quatro conexões ou o limite de transação
ociosa de 30s. A etapa `always()` de cleanup encerra somente esse cluster; não usa serviço
Homebrew persistente. Nenhuma credencial real é usada.

O comando continua `./mvnw -B -Pvisual verify`, incluindo unidade/API, duas capturas e todas
as 22 comparações, seguido do checker que rejeita falhas/erros/skips e publica os XMLs completos.
A instalação Playwright preserva o plugin `org.codehaus.mojo:exec-maven-plugin:3.7.0:java`.
As chaves Node/pnpm do job incluem sistema e arquitetura. O cache de navegadores usa
`~/Library/Caches/ms-playwright`, [caminho padrão documentado para macOS](https://playwright.dev/java/docs/browsers#managing-browser-binaries),
e chave específica de xcode-27/sistema/arquitetura. Os caches Linux permanecem como antes.

`visual-macos-ambiente` preserva versões de runner, Java, Chromium, PostgreSQL e vips, hashes
das três fontes web e log do PostgreSQL, inclusive em falha. O diagnóstico SQL registra também
`datlocprovider`, `datcollate`, `datctype`, `datlocale` e a codificação pelo
[catálogo `pg_database` do PostgreSQL 18](https://www.postgresql.org/docs/18/catalog-pg-database.html),
com `pg_encoding_to_char(encoding)`. A consulta mantém `ON_ERROR_STOP`; o cluster usa UTF-8/locale C
e não pressupõe igualdade de collation com a imagem Debian usada no Linux. O prazo inicial de
20 minutos foi ajustado para 30 minutos após o run 47586396959 concluir testes, uploads e cleanup e
estourar aos 20m14s apenas no post-save do cache do Playwright.
As referências, os 22 hashes e os limites 32/0,001 permanecem intocados. Destaques temporários
controlados por JavaScript ainda podem variar por tempo de execução; essa hipótese exige
inspeção se houver reprovação, sem mascarar elementos ou aceitar uma nova baseline.
