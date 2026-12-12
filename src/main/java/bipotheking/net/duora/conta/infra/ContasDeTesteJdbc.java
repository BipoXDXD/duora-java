package bipotheking.net.duora.conta.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTesteDoAmbiente;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Consulta em banco os IDs das contas marcadas como de teste. A marca vem da criação e fica na
 * conta excluída, que já não tem o e-mail {@code @teste.duora.invalid}.
 */
@Repository
class ContasDeTesteJdbc implements ContasDeTesteDoAmbiente {

  private final JdbcClient jdbc;

  ContasDeTesteJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public Set<ContaId> contasDeTeste() {
    return jdbc
        .sql("select id from conta where de_teste")
        .query((rs, _) -> new ContaId(rs.getObject("id", UUID.class)))
        .list()
        .stream()
        .collect(Collectors.toUnmodifiableSet());
  }
}
