# Plano de Implementação — Etapa 8 (Moderação e Painel Admin) + Etapa 9 Task 4 (Central de Segurança, Termos/Privacidade v2, RIPD e Plano de Incidente)

**Branch:** `etapa-8-moderacao-admin` (a partir de `main` `fae2b6621`, Flyway `V107`)
**Gate:** Revisão independente (`APPROVED`) + 100% dos testes (0 skips) + 6/6 jobs CI verdes → merge e deploy em produção via Coolify (`kdzrkasgghw5cnii0wudxwac`).

## Referências de Design Coletadas no Mobbin
- **Fila e badges de severidade / SLA:** `incident.io` — https://mobbin.com/screens/0342ef33-24a6-47bd-8cb2-93dfedf5a9aa?utm_source=antigravity&utm_medium=ai-assistant&utm_source_platform=mcp (sidebar agrupada, badges P0/P1/P2 de severidade e duração)
- **Fila operacional com abas e ações diretas:** `Reddit` Mod Queue — https://mobbin.com/screens/c20fd251-fbfe-471b-b3a4-c0175cf1ada4?utm_source=antigravity&utm_medium=ai-assistant&utm_source_platform=mcp
- **Detalhe em duas colunas com timeline de evidência e nota interna separada:** `Plain` — https://mobbin.com/screens/f3f14996-34dd-4210-aa99-b18a36731f78?utm_source=antigravity&utm_medium=ai-assistant&utm_source_platform=mcp
- **Tabela de auditoria cronológica com filtros e paginação:** `Cloudflare` Audit Logs — https://mobbin.com/screens/fa5520ff-fda8-435f-b65b-bf910991fab4?utm_source=antigravity&utm_medium=ai-assistant&utm_source_platform=mcp

## Decisões Arquiteturais
- **Migrations consolidadas (Onda 0):** `V120` (`denuncia` + `evidencia_denuncia`), `V121` (`acao_admin` append-only com trigger), `V122` (`banimento` + `email_bloqueado` com `BANIMENTO`), `V123` (`alerta_fila`), `V124` (`recurso`), `V125` (`caso_abuso_infantil`).
- **ADR 0012 & ArchUnit:** JPA em `moderacao/infra/`; `conta/`, `admin/`, `perfil/`, `push/` em `JdbcClient`; zero ciclos entre módulos (`admin -> moderacao` unilateral; SPIs em `conta` e `moderacao`).
- **Evidência unificada:** `V102` (`evidencia_mensagem_conexao`) mantida intacta + `V120` (`evidencia_denuncia`) + `V107` (`clipe_de_voz`), lidos juntos em `DetalheDaDenuncia` e expirados em `RetencaoDeEvidenciasDeDenuncia` (30 dias após resolução).
- **Banimento e corte de voz:** `conta.BanimentoDeContas` replica a ordem global V3 (`guardaAntesDeRevogar` → `AoBanirConta` `@Order(-1900)` de voz/eventos → encontro → bloqueio HMAC `BANIMENTO` → revogar sessões → `ContaBanida` na transação → `moderacao.conta` SSE → fechar streams após commit).
- **Legal v2 & Segurança (`/seguranca`):** `DocumentoLegal.SEGURANCA` sem aceite no cadastro; aviso único por e-mail para contas `ATIVA` acionado sob demanda via `POST /api/admin/legal/avisar-mudanca`; `docs/legal/ripd.md` e `docs/legal/plano-de-incidente.md`.

## Ondas de Execução
- **Onda 0 (Sequencial):** Migrations `V120–V125`, contratos públicos/SPIs, `ArmazemDeImagens.copiar`, rotas SPA, `AdminController /api/admin/eu`, `GLOSSARY.md`.
- **Onda 1 (4 subagentes paralelos):** `W1-A` Banimento multi-módulo + voz + 403/SSE; `W1-B` Auditoria + Evidências `V120/V102` + Fila/Detalhe; `W1-C` Central `/seguranca` + Termos/Privacidade v2 + RIPD/Incidente; `W1-D` Front `/conta/indisponivel`, `/recurso`, `AvisoDeSaida` `"Denunciar link"` e rotas.
- **Onda 2 (3 subagentes paralelos):** `W2-A` `Moderacao.executar` + Fotos + Recursos 24 h + Denúncias Públicas + Casos CSAM + Controllers Admin; `W2-B` SLA `ResumoDaFila` + `AlertaDaFila` + `MetricasDaFila`; `W2-C` Painel Admin React lazy (`/admin/**`).
- **Onda 3 (Sequencial):** Playwright E2E (`ModeracaoIT`, `RecursoIT`, `CasoDeAbusoInfantilIT`, `LegalIT`, `AxeIT`), `lsp_diagnostics`, gates locais 1 por vez.
- **Onda 4:** Revisão independente -> PR -> CI 6/6 -> Merge -> Deploy Coolify (`stillon`).
