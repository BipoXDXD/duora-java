package bipotheking.net.duora.room;

import org.springframework.stereotype.Component;

/**
 * Acesso dos testes de fora da {@code room} ao registro de salas em memória, que o contexto divide
 * entre os testes: quem conta encontros ativos chama {@link #esquecerTodas} antes de cada teste.
 */
@Component
public class SalasDeTeste {

  private final Salas salas;

  SalasDeTeste(Salas salas) {
    this.salas = salas;
  }

  public void esquecerTodas() {
    salas.esquecerTodas();
  }
}
