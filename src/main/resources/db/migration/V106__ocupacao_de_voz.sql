-- V106: exclusividade compartilhada de ocupação por conta, cotas móveis de voz e preparação de stream_sse.
create table ocupacao_voz (
    conta_id   uuid        primary key references conta(id),
    chamada_id uuid        not null references chamada_voz(id) on delete cascade,
    sessao_id  uuid,
    cliente_id uuid,
    vence_em   timestamptz not null,
    microfone  boolean     not null default false,
    versao     bigint      not null default 0 check (versao >= 0),
    check ((sessao_id is null) = (cliente_id is null)),
    check (sessao_id is not null or microfone = false)
);

create index ocupacao_voz_chamada
    on ocupacao_voz (chamada_id, conta_id);

create index ocupacao_voz_vence_em
    on ocupacao_voz (vence_em);

create table voz_consumo_taxa (
    id       uuid        primary key,
    conta_id uuid        not null references conta(id),
    regra    text        not null check (regra in ('VOZ_SINAL', 'VOZ_CREDENCIAIS')),
    em       timestamptz not null
);

create index voz_consumo_taxa_janela
    on voz_consumo_taxa (conta_id, regra, em);

create index voz_consumo_taxa_em
    on voz_consumo_taxa (em, id);

alter table stream_sse
    add column cliente_id uuid;

create index stream_sse_conta_sessao_cliente
    on stream_sse (conta_id, sessao_id, cliente_id);
