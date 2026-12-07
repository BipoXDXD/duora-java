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
 * Consulta em banco os IDs de contas cujo e-mail pertence ao domínio {@code @teste.duora.invalid}.
 */
@Repository
class ContasDeTesteJdbc implements ContasDeTesteDoAmbiente {

  private static final int TAMANHO_SUFIXO = DOMINIO_DE_TESTE.length();

  private final JdbcClient jdbc;

  ContasDeTesteJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public Set<ContaId> contasDeTeste() {
    return jdbc
        .sql("select id from conta where email is not null and right(email, :tam) = :sufixo")
        .param("tam", TAMANHO_SUFIXO)
        .param("sufixo", DOMINIO_DE_TESTE)
        .query((rs, _) -> new ContaId(rs.getObject("id", UUID.class)))
        .list()
        .stream()
        .collect(Collectors.toUnmodifiableSet());
  }
}
