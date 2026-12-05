-- V105: metadados mínimos das chamadas de voz 1:1. Nenhuma gravação de áudio, SDP ou ICE.
create table chamada_voz (
    id            uuid        primary key,
    contexto_tipo text        not null check (contexto_tipo in ('ENCONTRO', 'CONEXAO')),
    contexto_id   text        not null check (contexto_id <> ''),
    conta_a       uuid        not null references conta(id),
    conta_b       uuid        not null references conta(id),
    iniciador     uuid        not null references conta(id),
    estado        text        not null check (estado in ('TOCANDO', 'ATIVA', 'ENCERRADA', 'RECUSADA', 'EXPIRADA')),
    criada_em     timestamptz not null,
    toque_ate     timestamptz,
    encerrada_em  timestamptz,
    negociacao    bigint      not null default 0 check (negociacao >= 0),
    versao        bigint      not null default 0 check (versao >= 0),
    check (conta_a < conta_b),
    check (iniciador in (conta_a, conta_b)),
    check ((estado in ('TOCANDO', 'ATIVA')) = (encerrada_em is null))
);

create unique index chamada_voz_contexto_vivo
    on chamada_voz (contexto_tipo, contexto_id)
    where encerrada_em is null;

create index chamada_voz_coleta
    on chamada_voz (encerrada_em, id)
    where encerrada_em is not null;

create index chamada_voz_toque_vivo
    on chamada_voz (toque_ate)
    where estado = 'TOCANDO';
