-- Inscrições de Web Push (Etapa 4, E5): uma linha por navegador que ativou os avisos, até 5 por
-- conta. O endpoint é único: o mesmo navegador numa conta nova passa para ela. A linha sai quando a
-- pessoa desativa os avisos, quando o serviço de push diz que ela expirou ou 180 dias depois da
-- última renovação (atualizada_em); a exclusão da conta apaga pelo gancho (a conta vira lápide e o
-- cascade não dispara).
create table push_inscricao (
    id uuid primary key,
    conta_id uuid not null references conta (id) on delete cascade,
    endpoint text not null unique check (length(endpoint) <= 1024),
    p256dh text not null check (length(p256dh) <= 128),
    auth text not null check (length(auth) <= 64),
    criada_em timestamptz not null,
    atualizada_em timestamptz not null,
    ultimo_aviso_em timestamptz
);

-- As inscrições da conta (aviso, limite de 5, exclusão).
create index push_inscricao_conta on push_inscricao (conta_id);

-- A retenção: as paradas há mais de 180 dias.
create index push_inscricao_atualizada on push_inscricao (atualizada_em);
