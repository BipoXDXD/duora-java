-- Fixture fiel ao contrato da Task 3 (plano22/11). NÃO é uma migração de produção.
-- Se V80 canônico estiver no classpath, a fixture não é executada: vale só o Flyway real.
create table encontro (
    id uuid primary key,
    origem text not null check (origem in ('PUBLICO', 'PRIVADO')),
    cenario_id text not null,
    convite_resumo text unique,
    versao bigint not null,
    estado jsonb not null,
    aberto_em timestamptz not null,
    termina_em timestamptz,
    encerrado_em timestamptz,
    motivo text
);
create index encontro_termino_aberto on encontro (termina_em) where encerrado_em is null;
create table participante_encontro (
    encontro_id uuid not null references encontro(id),
    conta_id uuid not null references conta(id),
    assento char(1) not null check (assento in ('A', 'B')),
    ativo boolean not null,
    primary key (encontro_id, conta_id),
    unique (encontro_id, assento)
);
create unique index um_encontro_ativo_por_conta on participante_encontro (conta_id) where ativo;
