-- V143: marca de conta de teste (@teste.duora.invalid) que sobrevive a exclusao. A exclusao apaga o
-- e-mail, e sem a marca a conta excluida voltava a contar nas metricas do piloto.
alter table conta add column de_teste boolean not null default false;

update conta set de_teste = true where email like '%@teste.duora.invalid';

comment on column conta.de_teste is
    'Conta do smoke ou da rodada de agentes; gravada na criacao e mantida na exclusao.';
