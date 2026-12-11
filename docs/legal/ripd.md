# Relatório de Impacto à Proteção de Dados Pessoais (RIPD) — Duora

**Data:** 2026-12-06  
**Referência legal:** Lei nº 13.709/2018 (LGPD), art. 5º, XVII e art. 38  
**Controlador:** o responsável pelo Duora  
**Encarregado pelo Tratamento de Dados Pessoais (DPO):** canal configurado em `duora.encarregado.email` (`/encarregado`)

## 1. Descrição e finalidade dos tratamentos

O Duora é uma plataforma de encontros a dois (18+) em cenários ilustrados com chat, voz opcional e conexões. Os dados pessoais são tratados estritamente para:

- **Acesso e autenticação sem senha:** e-mail, link mágico de uso único (15 min), cookie de sessão (30 dias) e registros de acesso (IP, porta e horário por 6 meses — Marco Civil da Internet, art. 15).
- **Verificação de idade (18+):** data de nascimento declarada, selfie em vídeo (prova de vida e estimativa de idade) e, na faixa de dúvida, frente e verso de RG ou CNH com nova selfie.
- **Pareamento e encontros:** apelido, intenção, bio, área aproximada de cerca de 5 km, preferências de busca e dados opcionais de namoro/orientação.
- **Moderação e segurança:** denúncias (internas e via `/denunciar`), bloqueios mútuos, snapshots de evidência, clipe de voz consentido (até 60 s), recursos de banimento e casos de suspeita de abuso infantil (CSAM).

## 2. Bases legais (LGPD)

- **Execução de contrato (art. 7º, V):** criação de conta, entrada por link, pareamento, encontros, conexões e suporte.
- **Consentimento específico e destacado (art. 7º, I e art. 11, I):**
  - Biometria na verificação de idade (aceite versionado `BIOMETRIA` na primeira sessão da versão).
  - Gênero, quem a pessoa quer conhecer e orientação sexual opcional.
  - Localização aproximada (~5 km) e notificações Web Push opcionais.
  - Envio opcional de clipe de voz em denúncia (consentimento explícito por envio).
- **Cumprimento de obrigação legal/regulatória (art. 7º, II e art. 11, II, 'a'):** guarda de registros de acesso (6 meses), vedação de acesso a menores de 18 anos e reporte de material de abuso infantil às autoridades competentes.
- **Exercício regular de direitos e proteção da incolumidade (art. 7º, VI e art. 11, II, 'd'/'e'):** preservação limitada de evidências de denúncias, bloqueios por HMAC de contas banidas ou de menores, e trilha de auditoria administrativa.

## 3. Tratamentos sensíveis e de alto risco

1. **Verificação biométrica de idade (art. 5º, II e art. 11, I):** uso de vídeo selfie e eventual comparação documental (RG/CNH + selfie) via Amazon Web Services (EUA). Risco potencial: exposição de biometria facial ou documento oficial, ou acesso de menor de idade.
2. **Dados de namoro e orientação sexual (art. 5º, II):** gênero, preferência de pareamento e orientação opcional em contexto de relacionamentos. Risco potencial: exposição indevida de esfera íntima ou perfilamento abusivo.

## 4. Minimização e medidas de mitigação (Privacy by Design)

- **Sem armazenamento de biometria nem de documentos:** a selfie em vídeo e as imagens de RG/CNH são processadas em memória e descartadas após a checagem pela AWS sem guarda no Duora; persistem apenas resultado, data, método e aceite versionado.
- **Bloqueio irreversível sem PII:** e-mails recusados por menoridade ou banimento são bloqueados por resumo HMAC com chave secreta (`email_bloqueado`), impedindo recuperação do endereço original.
- **Projeção e arredondamento geográfico:** coordenadas exatas são descartadas; persiste apenas área aproximada (~5 km), exibida por faixas de distância e expirada após 90 dias sem atualização.
- **Visibilidade controlada:** gênero e quem quer conhecer nunca são exibidos; orientação só é visível a conexões se permitido; foto nítida só para conexões; mensagens temporárias de voz/tempo real não persistem.
- **Clipe de voz sob demanda:** buffer circular de 60 s apenas na RAM do navegador; envio único somente em denúncia com consentimento explícito em até 10 min; guarda em `bytea` restrito à moderação (sem URL pública) por até 30 dias após resolução.
- **Abuso infantil (CSAM):** suspeita identificada por denúncia ou pela revisão humana, com fluxo manual isolado (`caso_abuso_infantil`) na categoria `abuso`, com suspensão imediata, auditoria de visualização (`MATERIAL_VISTO`) e descarte obrigatório após registro de protocolo em órgão competente. A análise automática das fotos (AWS Rekognition) sinaliza nudez e violência, não abuso infantil, e ainda não há comparação com listas de material conhecido: o `CSAM Scanning Tool` do Cloudflare só varre conteúdo em cache, e as imagens saem com `Cache-Control: private`. Contratar um serviço de comparação de hashes é condição para abrir o cadastro.
- **Controle de acesso e retenção:** cookies `HttpOnly`, allowlist administrativa (`duora.admin.emails`) com sessão máxima de 12 h, trilha `acao_admin` imutável (append-only), `logServerErrorDetail=false`, zero PII/segredos em logs, expiração diária automatizada às 03:30 (São Paulo) conferida por testes de contrato.

## 5. Risco residual e papel do Encarregado

Com as salvaguardas aplicadas (descarte imediato de imagens biométricas, minimização de retenção, isolamento de evidências e trilha imutável), o **risco residual** é classificado como **baixo a moderado** e compatível com os direitos dos titulares. Permanece apenas a janela técnica residual em backups e WAL do banco até sua rotação natural, informada na Política de Privacidade.

O **Encarregado pelo Tratamento de Dados Pessoais** atua no atendimento a titulares (`/encarregado`), na revisão de contestações da verificação de idade, na validação periódica deste RIPD após mudanças relevantes e na comunicação com a ANPD em eventuais incidentes (art. 41 da LGPD).
