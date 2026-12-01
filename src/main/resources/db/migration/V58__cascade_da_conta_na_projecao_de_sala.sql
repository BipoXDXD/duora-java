-- Rede de segurança para DELETE físico; a exclusão pública segue lógica, pelos seus ganchos.
alter table sala_conta_ativa
    drop constraint sala_conta_ativa_conta_id_fkey,
    add constraint sala_conta_ativa_conta_id_fkey
        foreign key (conta_id) references conta(id) on delete cascade;
