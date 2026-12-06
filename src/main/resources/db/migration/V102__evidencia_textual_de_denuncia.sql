-- Evidência restrita tem vida própria: apagar a fonte ou a conta não apaga o snapshot.
alter table denuncia add column resolvida_em timestamptz;
alter table denuncia add constraint denuncia_resolvida_coerente
    check (resolvida_em is null or situacao in ('CONFIRMADA', 'DESCARTADA'));

-- Resoluções legadas sem data conhecida continuam nulas; não se inventa prazo retroativo.
create index denuncia_resolvida_em on denuncia (resolvida_em, id)
    where resolvida_em is not null and situacao in ('CONFIRMADA', 'DESCARTADA');

create table evidencia_mensagem_conexao (
    denuncia_id uuid primary key references denuncia(id) on delete restrict,
    conexao_id  uuid        not null,
    mensagem_id uuid        not null,
    seq         bigint      not null check (seq > 0),
    tipo        text        not null check (tipo in ('TEXTO', 'CONVITE')),
    texto       text,
    encontro_id uuid,
    criada_em   timestamptz not null,
    check ((tipo = 'TEXTO' and texto is not null
                and char_length(texto) between 1 and 1000 and encontro_id is null)
        or (tipo = 'CONVITE' and texto is null))
);
