-- Marco individual monotônico, independente da retenção das mensagens já lidas.
create table leitura_conexao (
    conexao_id     uuid        not null references conexao(id) on delete restrict,
    conta_id       uuid        not null references conta(id) on delete restrict,
    ultima_lida_seq bigint     not null check (ultima_lida_seq >= 0),
    atualizada_em  timestamptz not null,
    versao         bigint      not null default 0,
    primary key (conexao_id, conta_id)
);
