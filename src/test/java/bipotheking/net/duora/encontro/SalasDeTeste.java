package bipotheking.net.duora.encontro;

import org.springframework.stereotype.Component;

/**
 * Acesso dos testes de fora da {@code room} ao registro de salas em memória, que o contexto divide
 * entre os testes: quem conta encontros ativos chama {@link #esquecerTodas} antes de cada teste.
 */
@Component
public class SalasDeTeste {

  private final org.springframework.jdbc.core.simple.JdbcClient jdbc;

  SalasDeTeste(org.springframework.jdbc.core.simple.JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public void esquecerTodas() {
    jdbc.sql("delete from participante_encontro").update();
    jdbc.sql("delete from encontro").update();
    jdbc.sql("delete from sala_compartilhada").update();
  }
}
