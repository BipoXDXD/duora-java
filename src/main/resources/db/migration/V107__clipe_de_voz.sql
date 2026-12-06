-- V107: evidência de áudio restrita vinculada à denúncia consentida, sem URL pública.
create table clipe_de_voz (
    denuncia_id      uuid        primary key references denuncia(id) on delete cascade,
    conteudo         bytea       not null,
    duracao_ms       int         not null check (duracao_ms between 1000 and 61000),
    bytes            int         not null check (bytes between 1 and 2000000),
    recebido_em      timestamptz not null,
    consentimento_em timestamptz not null,
    check (octet_length(conteudo) = bytes)
);
