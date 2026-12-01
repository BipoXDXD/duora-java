-- V56: estado curto compartilhado; assentos/índices usam hashes. O convite reapresentável
-- fica temporariamente em convite_valor e é removido ao consumir ou encerrar a sala.
create table sala_compartilhada (
    id                 text        primary key check (id ~ '^[a-f0-9]{16}$'),
    tipo               text        not null check (tipo in ('ANONIMA', 'PAREADA', 'PRIVADA')),
    cenario_id         text        not null,
    aberta_em          timestamptz not null,
    ultima_acao        timestamptz not null,
    ocupa_vaga_desde   timestamptz,
    resumo_convite     text        not null check (resumo_convite ~ '^[a-f0-9]{64}$'),
    convite_valor      text,
    encerrada_em       timestamptz,
    motivo             text check (motivo in ('SAIU', 'CANCELADA', 'EXPIROU', 'CONTA_EXCLUIDA')),
    versao_snapshot    smallint    not null check (versao_snapshot > 0),
    snapshot           jsonb,
    check ((encerrada_em is null and motivo is null and snapshot is not null)
        or (encerrada_em is not null and motivo is not null and snapshot is null
            and convite_valor is null)),
    check (tipo <> 'ANONIMA' or ocupa_vaga_desde is null),
    check (tipo <> 'PAREADA' or convite_valor is null)
);

create index sala_compartilhada_expiracao on sala_compartilhada (ultima_acao)
    where encerrada_em is null;
create index sala_compartilhada_lapide on sala_compartilhada (encerrada_em)
    where encerrada_em is not null;

create table sala_assento (
    sala_id       text not null references sala_compartilhada(id) on delete cascade,
    assento       text not null check (assento in ('A', 'B')),
    token_resumo  text not null unique check (token_resumo ~ '^[a-f0-9]{64}$'),
    primary key (sala_id, assento)
);

create table sala_convite (
    tipo           text not null check (tipo in ('ANONIMA', 'PRIVADA')),
    convite_resumo text not null check (convite_resumo ~ '^[a-f0-9]{64}$'),
    sala_id        text not null unique references sala_compartilhada(id) on delete cascade,
    primary key (tipo, convite_resumo)
);

create table sala_conta_ativa (
    conta_id uuid primary key references conta(id),
    sala_id  text not null references sala_compartilhada(id) on delete cascade,
    assento  text not null check (assento in ('A', 'B')),
    unique (sala_id, assento)
);
