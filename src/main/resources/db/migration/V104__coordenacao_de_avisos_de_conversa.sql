-- Um dono JPA; outbox continua com seu dono JDBC na mesma transação.
create table aviso_conversa_intencao (
    id uuid primary key,
    destino uuid not null references conta(id) on delete cascade,
    conexao_id uuid references conexao(id) on delete cascade,
    mensagem_id uuid references mensagem_conexao(id) on delete cascade,
    chamada_id uuid,
    tipo text not null check (tipo in ('MENSAGEM','LEMBRETE','CHAMADA')),
    criada_em timestamptz not null,
    limite_em timestamptz not null,
    estado text not null default 'PENDENTE'
        check (estado in ('PENDENTE','RESERVADO','ENVIADO','DESCARTADO')),
    claim_token uuid,
    claim_ate timestamptz,
    tentativa_id uuid,
    tentativa_resultado text check (tentativa_resultado in ('ENTREGUE','FALHOU','INCERTO')),
    tentativa_autorizada_em timestamptz,
    tentativa_valida_ate timestamptz,
    terminal_em timestamptz,
    versao bigint not null default 0,
    check (limite_em > criada_em),
    check ((estado = 'RESERVADO') = (claim_token is not null and claim_ate is not null)),
    check ((claim_token is null) = (claim_ate is null)),
    check ((estado in ('ENVIADO','DESCARTADO')) = (terminal_em is not null)),
    check ((tentativa_id is null) = (tentativa_resultado is null)),
    check ((tentativa_id is null) = (tentativa_autorizada_em is null)),
    check ((tentativa_id is null) = (tentativa_valida_ate is null)),
    check (tentativa_valida_ate <= tentativa_autorizada_em + interval '5 seconds'),
    check (tentativa_valida_ate <= limite_em),
    check ((tipo = 'MENSAGEM' and conexao_id is not null and mensagem_id is not null and chamada_id is null)
        or (tipo = 'LEMBRETE' and conexao_id is null and mensagem_id is null and chamada_id is null)
        or (tipo = 'CHAMADA' and conexao_id is not null and mensagem_id is null and chamada_id is not null))
);
create unique index aviso_conversa_mensagem on aviso_conversa_intencao(destino,conexao_id,mensagem_id)
    where tipo = 'MENSAGEM';
create unique index aviso_conversa_chamada on aviso_conversa_intencao(destino,chamada_id)
    where tipo = 'CHAMADA';
create index aviso_conversa_fila on aviso_conversa_intencao(estado,limite_em,claim_ate);
create index aviso_conversa_terminal on aviso_conversa_intencao(terminal_em,id)
    where terminal_em is not null;

create table aviso_conversa_cadencia (
    destino uuid not null references conta(id) on delete cascade,
    conexao_id uuid not null references conexao(id) on delete cascade,
    ultima_autorizacao_em timestamptz not null,
    proxima_permitida_em timestamptz not null,
    versao bigint not null default 0,
    primary key (destino,conexao_id),
    check (proxima_permitida_em >= ultima_autorizacao_em + interval '10 minutes')
);
create table lembrete_conversa_dia (
    destino uuid not null references conta(id) on delete cascade,
    dia date not null,
    intencao_id uuid references aviso_conversa_intencao(id) on delete set null,
    primary key (destino,dia)
);
create table lembrete_conversa_cobertura (
    destino uuid not null references conta(id) on delete cascade,
    pendencia_id text not null,
    conexao_id uuid references conexao(id) on delete set null,
    intencao_id uuid references aviso_conversa_intencao(id) on delete set null,
    autorizada_em timestamptz,
    versao bigint not null default 0,
    primary key (destino,pendencia_id)
);
create index lembrete_conversa_por_intencao on lembrete_conversa_cobertura(intencao_id,conexao_id);
create index mensagem_conexao_pendencia on mensagem_conexao(conexao_id,autor,seq desc);
