package bipotheking.net.duora.sala.infra;

import bipotheking.net.duora.sala.dominio.TravaDoAviso;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link TravaDoAviso} por {@code pg_try_advisory_xact_lock}, com chave própria. */
@Component
class TravaDoAvisoJdbc implements TravaDoAviso {

  /** Chave da trava; diferente da do ciclo de pareamento, que roda em paralelo. */
  private static final String CHAVE = "sala:aviso-de-compativel";

  private final JdbcClient jdbc;

  TravaDoAvisoJdbc(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean travar() {
    return jdbc.sql("select pg_try_advisory_xact_lock(hashtext(:chave))")
        .param("chave", CHAVE)
        .query(Boolean.class)
        .single();
  }
}
