-- V125: casos manuais de abuso infantil / CSAM com preservacao isolada e descarte pos-protocolo.
create table caso_abuso_infantil (
    id                   uuid        primary key,
    imagem_id            uuid        not null,
    origem               text        not null check (origem in ('CLOUDFLARE', 'ADMIN', 'DENUNCIA')),
    conta_suspeita       uuid        references conta(id),
    denuncia_id          uuid        references denuncia(id),
    categoria_armazem    text        not null default 'abuso' check (categoria_armazem ~ '^[a-z]+$'),
    protocolo            text        check (char_length(protocolo) between 1 and 120),
    reportado_em         timestamptz,
    reportado_por        uuid        references conta(id),
    material_apagado_em  timestamptz,
    material_apagado_por uuid        references conta(id),
    criado_em            timestamptz not null,
    criado_por           uuid        not null references conta(id),
    check ((protocolo is null) = (reportado_em is null)),
    check (material_apagado_em is null or reportado_em is not null)
);

create index caso_abuso_aberto_idx
    on caso_abuso_infantil (criado_em, id)
    where reportado_em is null or material_apagado_em is null;
