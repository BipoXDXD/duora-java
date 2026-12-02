-- V84: denuncias internas com resolucao de contexto no servidor e unicidade por contexto.
create table denuncia (
    id            uuid        primary key,
    origem        text        not null default 'PESSOA'
                              check (origem in ('PESSOA', 'TRIAGEM')),
    denunciante   uuid        references conta(id),
    denunciado    uuid        not null references conta(id),
    motivo        text        not null check (motivo in
                      ('PARECE_MENOR', 'IMAGEM_SENSIVEL', 'ASSEDIO', 'SPAM_OU_GOLPE', 'OUTRO')),
    detalhe       text        check (char_length(detalhe) <= 500),
    contexto_tipo text        not null check (contexto_tipo in
                      ('ENCONTRO', 'MENSAGEM_ENCONTRO', 'IMAGEM_ENCONTRO', 'CONEXAO', 'MENSAGEM_CONEXAO')),
    contexto_ref  text        not null,
    situacao      text        not null default 'PENDENTE'
                              check (situacao in ('PENDENTE', 'CONFIRMADA', 'DESCARTADA')),
    criada_em     timestamptz not null,
    versao        bigint      not null default 0,
    check ((origem = 'PESSOA') = (denunciante is not null)),
    unique (denunciante, contexto_tipo, contexto_ref)
);

create unique index denuncia_triagem_unica
    on denuncia (contexto_tipo, contexto_ref)
    where origem = 'TRIAGEM';
create index denuncia_denunciado on denuncia (denunciado);
create index denuncia_situacao on denuncia (situacao);
