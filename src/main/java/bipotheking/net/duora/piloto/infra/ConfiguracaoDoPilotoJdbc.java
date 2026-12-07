package bipotheking.net.duora.piloto.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.piloto.dominio.RepositorioDeConfiguracao;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Persistência JDBC da linha única de configuração viva do piloto ({@code V140}). */
@Repository
class ConfiguracaoDoPilotoJdbc implements RepositorioDeConfiguracao {

  private final JdbcClient jdbc;

  ConfiguracaoDoPilotoJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public Optional<ValoresDaConfiguracao> ler() {
    return jdbc.sql(
            """
            select cadastro_aberto, maximo_simultaneos
            from configuracao_piloto
            where id = 1
            """)
        .query((rs, _) ->
            new ValoresDaConfiguracao(
                rs.getBoolean("cadastro_aberto"), rs.getInt("maximo_simultaneos")))
        .optional();
  }

  @Override
  public void salvarCadastro(
      boolean cadastroAberto, int maximoPadrao, Instant alteradaEm, ContaId alteradaPor) {
    jdbc.sql(
            """
            insert into configuracao_piloto
              (id, cadastro_aberto, maximo_simultaneos, alterada_em, alterada_por)
            values (1, :aberto, :maximoPadrao, :em, :por)
            on conflict (id) do update
              set cadastro_aberto = excluded.cadastro_aberto,
                  alterada_em = excluded.alterada_em,
                  alterada_por = excluded.alterada_por
            """)
        .param("aberto", cadastroAberto)
        .param("maximoPadrao", maximoPadrao)
        .param("em", OffsetDateTime.ofInstant(alteradaEm, ZoneOffset.UTC))
        .param("por", alteradaPor.valor())
        .update();
  }

  @Override
  public void salvarCapacidade(
      int maximoSimultaneos,
      boolean cadastroAbertoPadrao,
      Instant alteradaEm,
      ContaId alteradaPor) {
    jdbc.sql(
            """
            insert into configuracao_piloto
              (id, cadastro_aberto, maximo_simultaneos, alterada_em, alterada_por)
            values (1, :abertoPadrao, :maximo, :em, :por)
            on conflict (id) do update
              set maximo_simultaneos = excluded.maximo_simultaneos,
                  alterada_em = excluded.alterada_em,
                  alterada_por = excluded.alterada_por
            """)
        .param("abertoPadrao", cadastroAbertoPadrao)
        .param("maximo", maximoSimultaneos)
        .param("em", OffsetDateTime.ofInstant(alteradaEm, ZoneOffset.UTC))
        .param("por", alteradaPor.valor())
        .update();
  }
}
