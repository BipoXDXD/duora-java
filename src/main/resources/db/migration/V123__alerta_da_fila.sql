-- V123: deduplicacao e controle de janela dos alertas de SLA da fila de moderacao.
create table alerta_fila (
    janela     timestamptz not null,
    motivo     text        not null check (motivo in ('URGENTE', 'VENCIDA')),
    enviado_em timestamptz not null,
    primary key (janela, motivo)
);
