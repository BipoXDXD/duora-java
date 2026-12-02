-- V86: conexoes mutuas apos sim dos dois no mesmo encontro.
create table conexao (
    id          uuid        primary key,
    conta_menor uuid        not null references conta(id),
    conta_maior uuid        not null references conta(id),
    encontro_id uuid        references encontro(id) on delete set null,
    criada_em   timestamptz not null,
    desfeita_em timestamptz,
    versao      bigint      not null default 0,
    check (conta_menor < conta_maior)
);

create unique index uma_conexao_ativa_por_par
    on conexao (conta_menor, conta_maior)
    where desfeita_em is null;

create index conexao_conta_maior on conexao (conta_maior);
