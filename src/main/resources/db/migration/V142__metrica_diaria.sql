-- V142: metricas diarias consolidadas internamente pelo piloto (sem telemetria externa).
create table metrica_diaria (
    dia          date        not null,
    nome         text        not null check (nome ~ '^[a-z][a-z0-9_]*$'),
    valor        bigint      not null check (valor >= 0),
    calculada_em timestamptz not null,
    primary key (dia, nome)
);
