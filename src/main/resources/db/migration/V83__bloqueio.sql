-- V83: bloqueios entre contas; bloqueio vale nos dois sentidos e proibe auto-bloqueio.
create table bloqueio (
    quem      uuid        not null references conta(id),
    alvo      uuid        not null references conta(id),
    criado_em timestamptz not null,
    versao    bigint      not null default 0,
    primary key (quem, alvo),
    check (quem <> alvo)
);

create index bloqueio_alvo on bloqueio (alvo);
