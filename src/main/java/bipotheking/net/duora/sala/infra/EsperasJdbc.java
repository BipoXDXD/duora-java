package bipotheking.net.duora.sala.infra;

import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.sala.dominio.Espera;
import bipotheking.net.duora.sala.dominio.RepositorioDeEsperas;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link RepositorioDeEsperas} sobre a tabela {@code espera_concluida} (V55). */
@Component
class EsperasJdbc implements RepositorioDeEsperas {

  private final JdbcClient jdbc;
  private final GeradorDeIds ids;

  EsperasJdbc(JdbcClient jdbc, GeradorDeIds ids) {
    this.jdbc = jdbc;
    this.ids = ids;
  }

  @Override
  public void registrar(Espera espera) {
    jdbc.sql(
            """
            insert into espera_concluida (id, entrou_em, saiu_em, pareada)
            values (:id, :entrouEm, :saiuEm, :pareada)
            """)
        .param("id", ids.novo())
        .param("entrouEm", utc(espera.entrouEm()))
        .param("saiuEm", utc(espera.saiuEm()))
        .param("pareada", espera.pareada())
        .update();
  }

  @Override
  public List<Espera> desde(Instant limite) {
    return jdbc.sql(
            """
            select entrou_em, saiu_em, pareada from espera_concluida
            where saiu_em >= :limite
            """)
        .param("limite", utc(limite))
        .query((rs, linha) ->
            new Espera(
                rs.getObject("entrou_em", OffsetDateTime.class).toInstant(),
                rs.getObject("saiu_em", OffsetDateTime.class).toInstant(),
                rs.getBoolean("pareada")))
        .list();
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }
}
