-- V122: registro formal de banimento e ampliacao de motivo em email_bloqueado.
create table banimento (
    conta_id     uuid        primary key references conta(id),
    motivo       text        not null check (motivo in ('DENUNCIA_CONFIRMADA', 'FOTO_SENSIVEL')),
    denuncia_id  uuid        references denuncia(id),
    admin        uuid        not null references conta(id),
    banida_em    timestamptz not null,
    revertido_em timestamptz
);

create index banimento_banida_em_idx on banimento (banida_em);

alter table email_bloqueado drop constraint if exists email_bloqueado_motivo_check;
alter table email_bloqueado
    add constraint email_bloqueado_motivo_check check (motivo in ('MENOR', 'BANIMENTO'));
