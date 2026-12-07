# Plano Completo — Etapa 10 (Hardening/CI/Smoke/Infra Coolify) + Etapa 11 (Piloto Aberto) + Backlog PR #8

**Repositório:** `/Users/01bipo/Documents/Projetos/Java/Duora` (base: `main` em `2f193eb336781472cb65c14c221f27db1184dfb4`, CI pós-merge `47631697612` 6/6 verde)
**Branch de trabalho:** `etapa-10-11-infra-piloto`

## Escopo e Adaptação Real à Infraestrutura
- **Etapa 10 (sobre Coolify atual em `meetduora.com` / VPS `stillon`):** `/api/saude` público, `HostsPermitidos`/`EnderecoPublico`, `PortaoDeCadastro` (`duora.cadastro.aberto=false` em `prod`), `POST /api/teste/sessao` (fail-closed, timing-safe, apenas `@teste.duora.invalid`), `SmokeIT` (`-Psmoke`), job `seguranca` na CI (`gitleaks` + `shellcheck` + `Trivy`), `infra/backup/{backup.sh,drill.sh,lib.sh}` com `restic` + postgres descartável, `infra/host/verificar-host.sh`, `infra/coturn/turnserver.prod.conf.modelo` e `infra/bin/montar-coturn`. Provisionamento externo (TURN público DNS/UFW, Cloudflare CSAM/Logpush, bucket B2/R2, monitores) fica para passo operacional após este PR.
- **Backlog PR #8 (4 itens menores):** SSE `moderacao.conta` multi-JVM, re-banimento com novo recurso (índice parcial em `recurso`), constraint `denuncia_resolvida_coerente` endurecida (`V126`), paginação real em `FotosAdminController` (`pagina >= 0`), URL oficial PF unificada em `CasoTela.tsx`.
- **Etapa 11 (Piloto Aberto):** `V140__configuracao_piloto.sql`, `V141__feedback_encontro.sql`, `V142__metrica_diaria.sql`, `LimiteDeSimultaneidade` dinâmico, 5 portas de estatística (`EstatisticasDeEncontros`, `EstatisticasDeConexoes`, `EstatisticasDeModeracao`, `EstatisticasDeContas`, `EstatisticasDaFila`), `Feedbacks` + `RetencaoDeComentarios` (`P90D`, `privacidade.md` v3), `MetricasDoPiloto` + `CalculoDiarioDeMetricas` + `CriterioDeSucesso` + `RecomendacaoDeCapacidade`, `/api/admin/piloto` e `/api/admin/metricas`, UI React `/admin/piloto`, `/admin/metricas` e `FeedbackTela` pós-decisão, E2E (`FeedbackIT`, `PilotoAdminIT`, `AxePilotoIT`) e `RodadaDeAgentesIT` (`-Ppiloto`).

## Ondas
- **Onda 0 (Sequencial na raiz):** migrations `V126`, `V140–V142`, contratos raiz sem ciclos ArchUnit (`nucleo.IntervaloDeDia`, `conta.PortaoDeCadastro`, `conta.ContasDeTesteDoAmbiente`, `sala.LimiteDeSimultaneidade`, `encontro.ParticipacaoEmEncontros`, métodos públicos em `moderacao.Auditoria`), propriedades, `AplicacoesDeTeste`.
- **Onda 1 (4 workers paralelos via `/swarm`, `workspace: "share"`, `gemini-4-hydrogen-high`):**
  1. `worker-backlog`: 4 ajustes menores PR #8 + testes multi-JVM/re-banimento/paginação.
  2. `worker-etapa10-app`: `/api/saude`, `PortaoPorConfiguracao`, `PedidoDeEntrada` (portão), `POST /api/teste/sessao`, guarda convite teste/real.
  3. `worker-etapa10-infra`: `.gitleaks.toml`, CI `seguranca` + Trivy, `infra/backup/`, `infra/host/verificar-host.sh`, `turnserver.prod.conf.modelo`, `infra/README.md`, `SmokeIT` (`-Psmoke`).
  4. `worker-piloto-stats`: 5 portas `Estatisticas*` + `ParticipacaoEmEncontrosJdbc`, `Feedbacks`/`RetencaoDeComentarios`/`FeedbackController`, `privacidade.md` + `PrazosDaPlataformaTest`.
- **Onda 2 (3 workers paralelos via `/swarm`, `workspace: "share"`, `gemini-4-hydrogen-high`):**
  5. `worker-piloto-core`: `LimiteDeSimultaneidade` dinâmico em `sala/`, `ConfiguracaoDoPiloto`, `CriterioDeSucesso`, `RecomendacaoDeCapacidade`, `MetricasDoPiloto`, `CalculoDiarioDeMetricas`, `PilotoAdminController`, `MetricasAdminController`.
  6. `worker-piloto-ui`: `FeedbackTela` + integração `DecisaoTela`, `/admin/piloto`, `/admin/metricas`, `RotasDoSpa`/`caminhosDaCasca`/`rotas.tsx`/`admin/rotas.tsx`/`LayoutAdmin.tsx`.
  7. `worker-piloto-e2e`: `FeedbackIT`, `PilotoAdminIT`, `AxePilotoIT`, `RodadaDeAgentesIT` (`-Ppiloto`), `ExclusaoApagaTudoDoPerfilTest`.
- **Onda 3 (Série na raiz):** `lsp_diagnostics`, frontend lint/test/build, `./mvnw -B verify`, `-Pvisual verify`, Playwright E2E Chromium/Firefox/WebKit, `shellcheck` + scripts de teste infra, build e check da imagem Docker.
- **Onda 4 (3 revisores independentes paralelos via `/swarm`, `workspace: "inherit"`, `gemini-4-hydrogen-high`):** `code-reviewer`, `security-reviewer`, `design-critic` → 3/3 `APPROVED`.
- **Onda 5:** Push, PR, CI 100% verde (0 skips), merge, deploy Coolify (`kdzrkasgghw5cnii0wudxwac`), verificação HTTPS + Flyway `v142`, atualização de `CONTINUACAO.md`, `docs/HANDOFF/retomada-duora.md` e `.claude/handoff/_mapa.md`.
