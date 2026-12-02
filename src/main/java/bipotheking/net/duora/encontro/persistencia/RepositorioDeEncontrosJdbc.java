package bipotheking.net.duora.encontro.persistencia;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.EncontroGravado;
import bipotheking.net.duora.encontro.RepositorioDeEncontros;
import bipotheking.net.duora.encontro.RetratoGravado;
import bipotheking.net.duora.game.Assento;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Stub contratual para compilar os testes antes da janela PostgreSQL. Não é bean nem writer
 * operacional. UnsupportedOperationException significa falta de capacidade, nunca RED causal.
 */
public final class RepositorioDeEncontrosJdbc implements RepositorioDeEncontros {
  public RepositorioDeEncontrosJdbc(JdbcClient jdbc, RetratoJson codec) {
    Objects.requireNonNull(jdbc);
    Objects.requireNonNull(codec);
  }

  @Override
  public void inserir(
      String id,
      Origem origem,
      String cenarioId,
      Optional<String> conviteResumo,
      RetratoGravado retrato) {
    throw pendente();
  }

  @Override
  public void salvar(String id, long versaoLida, RetratoGravado novo) {
    throw pendente();
  }

  @Override
  public void entrar(String id, ContaId conta, Assento assento) {
    throw pendente();
  }

  @Override
  public void sairTodos(String id) {
    throw pendente();
  }

  @Override
  public List<EncontroGravado> abertos() {
    throw pendente();
  }

  private static UnsupportedOperationException pendente() {
    return new UnsupportedOperationException("Adapter JDBC da Task 3 ainda não implementado.");
  }
}
