-- V141: feedback opcional pos-encontro com expiracao de comentario livre em 90 dias.
create table feedback_encontro (
    encontro_id uuid        not null references encontro(id) on delete cascade,
    conta_id    uuid        not null references conta(id),
    resposta    text        not null check (resposta in ('SIM', 'TALVEZ', 'NAO')),
    comentario  text        check (char_length(comentario) <= 500),
    criado_em   timestamptz not null,
    primary key (encontro_id, conta_id)
);

create index feedback_encontro_criado_em_idx
    on feedback_encontro (criado_em);

create index feedback_encontro_com_comentario_idx
    on feedback_encontro (criado_em)
    where comentario is not null;
