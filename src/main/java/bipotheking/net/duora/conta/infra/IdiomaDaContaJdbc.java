package bipotheking.net.duora.conta.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.IdiomaDaConta;
import bipotheking.net.duora.nucleo.Idioma;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class IdiomaDaContaJdbc implements IdiomaDaConta {

  private final JdbcClient jdbc;

  IdiomaDaContaJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public Idioma de(ContaId conta) {
    return jdbc.sql("select idioma from conta where id = :id")
        .param("id", conta.valor())
        .query(String.class)
        .optional()
        .flatMap(Idioma::deCodigo)
        .orElse(Idioma.PT);
  }
}
