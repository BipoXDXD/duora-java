# Glossário do Domínio — Duora

Termos canônicos usados no código, nos contratos entre módulos e na interface do produto.

## Encontros e Conexões
- **Terraço:** ponto de entrada do aplicativo (`/`) e primeiro cenário de encontro a dois.
- **Fila:** espera contínua por compatibilidade (`sala/`) para entrar num encontro.
- **Encontro:** conversa efêmera a dois com duração de 30 minutos em um cenário.
- **Conexão:** vínculo mútuo aberto após o encontro (`conexao/`), com chat persistente e chamada de voz opcional.
- **Bloqueio:** decisão unilateral e bilateralmente invisível de uma pessoa contra outra, que encerra encontro/conexão e impede novo pareamento.

## Moderação, Segurança e Recursos
- **Denúncia:** pedido de uma conta (ou da triagem automática) para a moderação analisar o comportamento de outra pessoa num contexto (`ENCONTRO`, `MENSAGEM_ENCONTRO`, `IMAGEM_ENCONTRO`, `CONEXAO`, `MENSAGEM_CONEXAO`). Situação: `PENDENTE`, `CONFIRMADA`, `DESCARTADA` ou `ENCERRADA` (fechada sem análise porque a conta alvo já foi banida por outra denúncia).
- **Denúncia pública:** relato enviado sem login pela rota `/denunciar`, sujeito a verificação humana (Turnstile) e limite por IP.
- **Evidência:** snapshot imutável capturado no momento da denúncia (`evidencia_denuncia`, `evidencia_mensagem_conexao` e `clipe_de_voz`), limitado ao conteúdo produzido pelo denunciado; sobrevive à expiração do chat.
- **Conteúdo denunciado:** exclusivamente mensagens de texto, imagens ou clipes enviados pela pessoa denunciada no contexto avaliado (nunca mensagens ou perfil de quem denunciou, exceto o apelido).
- **Severidade:** prioridade objetiva `P0`, `P1` ou `P2` derivada do motivo e da origem, com prazos de SLA de `12 h`, `24 h` e `48 h`.
- **Prazo (SLA):** instante até o qual um item pendente deve ser analisado; após esse instante, o item fica **vencido**.
- **Suspensão:** bloqueio temporário automático (ex.: denúncia `PARECE_MENOR` ou abertura de caso de abuso infantil), que termina em **reativação** ou **banimento**.
- **Banimento:** encerramento definitivo da conta por decisão administrativa; revoga sessões, encerra chamadas de voz e encontros ativos, desfaz conexões, limpa inscrições push, bloqueia o e-mail por HMAC e envia aviso com o motivo da regra e link de recurso.
- **Recurso:** pedido único da pessoa banida (`/recurso#t=...`) para revisão da decisão; só pode ser julgado pela moderação após **24 h** do banimento, e a resposta (`MANTIDA` ou `REVERTIDA`) é definitiva.
- **Caso de abuso infantil:** registro manual (`caso_abuso_infantil`) aberto a partir de suspeita em imagem (`DENUNCIA`, `ADMIN` ou `CLOUDFLARE`); oculta a imagem, suspende a conta suspeita, preserva cópia na categoria isolada `abuso`, exige registro de protocolo PF/SaferNet antes do descarte explícito do material e audita cada visualização (`MATERIAL_VISTO`).
- **Ação de moderação / Auditoria:** decisão executada por `Moderacao.executar` e gravada atomicamente na tabela somente-inclusão `acao_admin`.
