-- Presença e fencing entre JVMs. O token de sessão nunca entra nestas tabelas.
create table stream_conta (
    conta_id uuid primary key references conta(id) on delete cascade,
    geracao bigint not null default 0 check (geracao >= 0)
);

create table stream_sse (
    id uuid primary key,
    ordem bigint generated always as identity unique,
    instancia_id uuid not null,
    conta_id uuid not null references conta(id) on delete cascade,
    -- Sem FK para sessao: a reserva não toma key-share enquanto logout apaga a sessão.
    -- Toda presença/envio exige JOIN à sessão vigente e à conta ATIVA.
    sessao_id uuid not null,
    geracao bigint not null check (geracao >= 0),
    aberto_em timestamptz not null,
    vence_em timestamptz not null,
    termina_em timestamptz not null,
    substituido boolean not null default false,
    check (vence_em <= termina_em)
);
create index stream_sse_conta_ordem on stream_sse (conta_id, ordem);
create index stream_sse_instancia on stream_sse (instancia_id, id);
create index stream_sse_vence_em on stream_sse (vence_em);
create index stream_sse_sessao on stream_sse (sessao_id);

create table stream_efemero (
    id bigint generated always as identity primary key,
    stream_id uuid not null references stream_sse(id) on delete cascade,
    nome text not null check (nome not like 'stream.%'),
    dados jsonb not null,
    vence_em timestamptz not null
);
create index stream_efemero_stream on stream_efemero (stream_id, id);
create index stream_efemero_vence_em on stream_efemero (vence_em);
