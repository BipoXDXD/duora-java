-- V126: endurecimento de coerencia em denuncia e permissao de novo recurso apos reversao em re-banimento.
update denuncia
set resolvida_em = criada_em
where situacao <> 'PENDENTE'
  and resolvida_em is null;

alter table denuncia drop constraint if exists denuncia_resolvida_coerente;

alter table denuncia
    add constraint denuncia_resolvida_coerente
        check (
            (situacao = 'PENDENTE' and resolvida_em is null and resolvida_por is null)
            or (situacao in ('CONFIRMADA', 'DESCARTADA', 'ENCERRADA')
                and resolvida_em is not null)
        );

alter table recurso drop constraint if exists recurso_conta_id_key;

create unique index recurso_ativo_por_conta_idx
    on recurso (conta_id)
    where decisao is distinct from 'REVERTIDA';
