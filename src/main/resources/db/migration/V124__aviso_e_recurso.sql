-- V124: pedido unico de recurso contra banimento (token com hash SHA-256).
create table recurso (
    id              uuid        primary key,
    conta_id        uuid        not null unique references banimento(conta_id),
    token_hash      bytea       not null unique,
    token_expira_em timestamptz not null,
    texto           text        check (char_length(texto) between 1 and 1000),
    enviado_em      timestamptz,
    decisao         text        check (decisao in ('MANTIDA', 'REVERTIDA')),
    decidido_em     timestamptz,
    decidido_por    uuid        references conta(id),
    check ((decisao is null) = (decidido_em is null))
);

create index recurso_pendente_idx
    on recurso (enviado_em, id)
    where enviado_em is not null and decisao is null;
