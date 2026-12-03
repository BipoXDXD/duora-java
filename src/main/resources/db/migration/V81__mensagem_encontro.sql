-- V81: mensagens do chat do encontro (texto e imagem) com sequencia monotonica para paginacao.
create table mensagem_encontro (
    id uuid primary key,
    seq bigint generated always as identity unique,
    encontro_id uuid not null references encontro(id) on delete cascade,
    autor uuid not null references conta(id),
    tipo text not null check (tipo in ('TEXTO', 'IMAGEM')),
    texto text check (char_length(texto) between 1 and 500),
    imagem_id uuid,
    sinalizada boolean not null default false,
    criada_em timestamptz not null,
    versao bigint not null default 0,
    check ((tipo = 'TEXTO') = (texto is not null)),
    check ((tipo = 'IMAGEM') = (imagem_id is not null))
);

create index mensagem_encontro_encontro_seq on mensagem_encontro (encontro_id, seq);
create index mensagem_encontro_autor on mensagem_encontro (autor);
create index encontro_encerrado_em on encontro (encerrado_em) where encerrado_em is not null;
