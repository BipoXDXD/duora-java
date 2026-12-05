-- Mensagens imutaveis: a conexao travada serializa seq ate o commit.
create table mensagem_conexao (
    id          uuid        primary key,
    seq         bigint      generated always as identity not null,
    conexao_id  uuid        not null references conexao(id) on delete restrict,
    autor       uuid        not null references conta(id) on delete restrict,
    tipo        text        not null,
    texto       text,
    encontro_id uuid        references encontro(id) on delete set null,
    criada_em   timestamptz not null,
    admitida_em timestamptz not null default clock_timestamp(),
    check (
        (tipo = 'TEXTO' and texto is not null
            and char_length(texto) between 1 and 1000 and encontro_id is null)
        or (tipo = 'CONVITE' and texto is null)
    )
);

create unique index mensagem_conexao_conexao_seq on mensagem_conexao(conexao_id, seq);
create index mensagem_conexao_autor on mensagem_conexao(autor);
create index mensagem_conexao_autor_admitida on mensagem_conexao(autor, admitida_em);
create index conexao_desfeita_retencao on conexao(desfeita_em, id)
    where desfeita_em is not null;
