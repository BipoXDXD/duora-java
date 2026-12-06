-- V121: trilha de auditoria administrativa imutavel (somente inclusao).
create table acao_admin (
    seq        bigint      generated always as identity primary key,
    id         uuid        not null unique,
    admin      uuid        not null references conta(id),
    tipo       text        not null check (tipo in (
                   'DENUNCIA_CONFIRMADA',
                   'DENUNCIA_DESCARTADA',
                   'FOTO_APROVADA',
                   'FOTO_RECUSADA',
                   'FOTO_RECUSADA_E_BANIDA',
                   'CONTA_BANIDA',
                   'CONTA_REATIVADA',
                   'RECURSO_MANTIDO',
                   'RECURSO_REVERTIDO',
                   'DENUNCIA_PUBLICA_RESOLVIDA',
                   'CASO_ABERTO',
                   'REPORTE_REGISTRADO',
                   'MATERIAL_APAGADO',
                   'MATERIAL_VISTO',
                   'AVISO_LEGAL_ENVIADO',
                   'CADASTRO_ALTERADO',
                   'CAPACIDADE_ALTERADA'
               )),
    alvo_conta uuid        references conta(id),
    alvo_ref   text,
    nota       text        check (char_length(nota) <= 500),
    criada_em  timestamptz not null
);

create index acao_admin_alvo_conta_idx on acao_admin (alvo_conta);

create function acao_admin_imutavel() returns trigger as $$
begin
    raise exception 'acao_admin é somente inclusão';
end;
$$ language plpgsql;

create trigger acao_admin_sem_edicao_ou_exclusao
    before update or delete on acao_admin
    for each row execute function acao_admin_imutavel();
