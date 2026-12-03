-- V82: imagens enviadas no chat do encontro, ocultacoes por conta e FK das mensagens.
create table imagem_encontro (
    id uuid primary key,
    encontro_id uuid not null references encontro(id) on delete cascade,
    autor uuid not null references conta(id),
    largura int not null check (largura > 0),
    altura int not null check (altura > 0),
    criada_em timestamptz not null,
    versao bigint not null default 0
);

create index imagem_encontro_encontro on imagem_encontro (encontro_id);
create index imagem_encontro_autor on imagem_encontro (autor);

create table imagem_oculta (
    imagem_id uuid not null references imagem_encontro(id) on delete cascade,
    conta_id uuid not null references conta(id),
    primary key (imagem_id, conta_id)
);

create index imagem_oculta_conta on imagem_oculta (conta_id);

alter table mensagem_encontro
    add constraint mensagem_encontro_imagem_fk
        foreign key (imagem_id) references imagem_encontro(id) on delete cascade;
