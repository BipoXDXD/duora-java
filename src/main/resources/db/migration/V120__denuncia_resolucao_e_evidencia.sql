-- V120: resolucao administrativa de denuncias, indice parcial da fila e evidencia de contexto/encontro.
-- V102 ja criou denuncia.resolvida_em e denuncia_resolvida_coerente; ampliamos aqui com resolvida_por e ENCERRADA.
alter table denuncia drop constraint if exists denuncia_situacao_check;
alter table denuncia drop constraint if exists denuncia_resolvida_coerente;

alter table denuncia add column resolvida_por uuid references conta(id);

alter table denuncia
    add constraint denuncia_situacao_check
        check (situacao in ('PENDENTE', 'CONFIRMADA', 'DESCARTADA', 'ENCERRADA'));

alter table denuncia
    add constraint denuncia_resolvida_coerente
        check (
            (situacao = 'PENDENTE' and resolvida_em is null and resolvida_por is null)
            or (situacao in ('CONFIRMADA', 'DESCARTADA', 'ENCERRADA')
                and (resolvida_em is not null or resolvida_por is null))
        );

create index denuncia_pendente_idx
    on denuncia (criada_em, id)
    include (motivo, origem, denunciado, contexto_tipo)
    where situacao = 'PENDENTE';

create table evidencia_denuncia (
    denuncia_id  uuid        primary key references denuncia(id) on delete restrict,
    disponivel   boolean     not null,
    contexto     text        not null,
    cenario      text,
    itens        jsonb       not null,
    capturada_em timestamptz not null
);
