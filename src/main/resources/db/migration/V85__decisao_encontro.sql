-- V85: janela de 24h e respostas privadas apos o termino do encontro.
create table janela_decisao (
    encontro_id uuid        primary key references encontro(id) on delete cascade,
    aberta_em   timestamptz not null,
    prazo       timestamptz not null,
    concluida   boolean     not null default false,
    versao      bigint      not null default 0
);

create index janela_decisao_pendente
    on janela_decisao (prazo)
    where not concluida;

create table decisao_encontro (
    encontro_id   uuid        not null references encontro(id) on delete cascade,
    conta_id      uuid        not null references conta(id),
    resposta      text        not null check (resposta in ('SIM', 'NAO', 'OUTRO_ENCONTRO')),
    automatica    boolean     not null default false,
    respondida_em timestamptz not null,
    versao        bigint      not null default 0,
    primary key (encontro_id, conta_id)
);

create index decisao_encontro_conta on decisao_encontro (conta_id);
