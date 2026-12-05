-- Preferências pertencem somente à pessoa; ausência conserva visível/avisos ligados.
create table preferencia_conversa (
    conexao_id  uuid        not null references conexao(id) on delete cascade,
    conta_id    uuid        not null references conta(id) on delete cascade,
    oculta_em   timestamptz,
    avisos      boolean     not null default true,
    lembrete_em timestamptz,
    versao      bigint      not null default 0,
    primary key (conexao_id, conta_id)
);

create index preferencia_conversa_ocultas
    on preferencia_conversa (conta_id, conexao_id)
    where oculta_em is not null;
