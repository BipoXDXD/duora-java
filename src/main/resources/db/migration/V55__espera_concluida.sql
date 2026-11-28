-- Esperas concluídas na fila (Etapa 4, P9): só os dois instantes e se o par chegou ao encontro,
-- sem a conta, para a espera típica e os horários com mais gente. Conta de teste não grava. Sai
-- 15 dias depois de saiu_em (RetencaoDeEsperas). Tabela nova e vazia: criar os índices não trava
-- nada.
create table espera_concluida (
    id uuid primary key,
    entrou_em timestamptz not null,
    saiu_em timestamptz not null,
    pareada boolean not null,
    check (saiu_em >= entrou_em)
);

-- A leitura do movimento e a retenção, ambas por saiu_em.
create index espera_concluida_saiu_em on espera_concluida (saiu_em);

-- Os horários de pico contam as entradas.
create index espera_concluida_entrou_em on espera_concluida (entrou_em);
