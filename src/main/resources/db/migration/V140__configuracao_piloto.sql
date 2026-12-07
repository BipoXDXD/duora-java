-- V140: configuracao viva do piloto (abertura de cadastro e capacidade simultanea maxima).
create table configuracao_piloto (
    id                 smallint    primary key check (id = 1),
    cadastro_aberto    boolean     not null,
    maximo_simultaneos int         not null check (maximo_simultaneos between 1 and 50),
    alterada_em        timestamptz not null,
    alterada_por       uuid        references conta(id)
);
