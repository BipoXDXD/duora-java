# Plano de Resposta a Incidentes de Segurança e Privacidade — Duora

**Base normativa:** LGPD (art. 48) e Resolução CD/ANPD nº 15/2024  
**Prazo legal de comunicação:** até **3 dias úteis** após o conhecimento do incidente relevante

## 1. Fluxo de resposta

### 1.1 Detectar
- Fontes: alertas operacionais/métricas, fila de moderação e SLA (`/admin`), canal público (`/denunciar`), e-mail de contato ou notificação de fornecedor (Cloudflare, AWS, Resend, Hostinger).
- Ação imediata: registrar horário de conhecimento (`T0`), abrir registro interno do incidente e acionar a Coordenação e o Encarregado.

### 1.2 Conter
- **Sessões comprometidas:** revogar sessões das contas afetadas via `Sessoes.revogarTodas(contaId)` (ou invalidação ampla na tabela `sessao` em incidente sistêmico).
- **Rotação de segredos e chaves** (no Coolify / arquivos de segredo da VPS):
  - **AWS:** rotacionar `DUORA_AWS_VERIFICACAO_ACCESS_KEY_ID`, `DUORA_AWS_VERIFICACAO_SECRET_ACCESS_KEY` e revisar `DUORA_AWS_PAPEL_CAPTURA_ARN`.
  - **Resend:** revogar e gerar nova `RESEND_API_KEY`.
  - **Web Push (VAPID):** rotacionar `DUORA_VAPID_PUBLICA` e `DUORA_VAPID_PRIVADA` (ou desativar `DUORA_PUSH_HABILITADO=false`).
  - **Coturn / TURN:** rotacionar o segredo em `duora.turn.segredo` (`DUORA_TURN_SEGREDOS_DIR`).
  - **Demais segredos conforme escopo:** `DUORA_SEGREDO_EMAIL`, `TURNSTILE_SECRET`, senha do PostgreSQL (`DUORA_DB_SENHA`) e chaves SSH/Coolify.
- **Borda e rede:** bloquear origem abusiva ou ativar modo restritivo no Cloudflare e redeploy imediato após troca de variáveis.

### 1.3 Avaliar
- Identificar sistemas afetados, período de exposição, volume de contas e categorias de dados (especialmente dados sensíveis: biometria de verificação, namoro/orientação, evidências ou clipes de voz).
- Classificar risco ou dano relevante aos titulares conforme critérios da Res. CD/ANPD nº 15/2024.

### 1.4 Comunicar (até 3 dias úteis)
- Havendo risco ou dano relevante, comunicar formalmente em **até 3 dias úteis** a partir de `T0`:
  1. **ANPD:** peticionamento eletrônico com natureza dos dados, número de afetados, riscos, medidas de contenção e contato do Encarregado.
  2. **Pessoas afetadas:** envio direto por e-mail (sem expor dados de terceiros).

> **Modelo curto de aviso às pessoas afetadas**  
> **Assunto:** Aviso de segurança sobre seus dados no Duora  
> Identificamos um incidente de segurança em [DATA] envolvendo [DESCRIÇÃO OBJETIVA DOS DADOS]. Já realizamos [MEDIDAS DE CONTENÇÃO: ex. revogação de sessões e troca de chaves]. Como prevenção, [ORIENTAÇÃO: ex. desconsidere e-mails suspeitos fora de meetduora.com e confira suas sessões]. Dúvidas e pedidos: entre em contato com nosso Encarregado de Dados em [EMAIL_ENCARREGADO].

### 1.5 Registrar
- Consolidar linha do tempo (`T0`, contenção, comunicações), causa raiz, protocolos da ANPD/autoridades e evidências técnicas em registro interno seguro (sem segredos nem PII desnecessária no repositório).

### 1.6 Revisar
- Executar pós-incidente: corrigir causa raiz, adicionar teste de regressão, revisar controles de acesso e atualizar o [RIPD](ripd.md) se houver mudança de risco.

## 2. Contatos por papel

| Papel | Responsabilidade | Canal (sem PII no repositório) |
|---|---|---|
| **Coordenação / Operação** | Contenção técnica, rotação de chaves e deploy | Canal interno do responsável / Coolify / Hostinger |
| **Encarregado de Dados (DPO)** | Avaliação LGPD, comunicação à ANPD e titulares | `DUORA_EMAIL_ENCARREGADO` (`/encarregado`) |
| **Moderação / Segurança** | Triagem de denúncias, banimentos e casos CSAM | `/admin` e `duora.contato.email` |
| **Autoridades externas** | Comunicação regulatória e reportes criminais | ANPD; Polícia Federal / SaferNet Brasil |
