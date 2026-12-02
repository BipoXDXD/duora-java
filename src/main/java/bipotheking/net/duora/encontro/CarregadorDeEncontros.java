package bipotheking.net.duora.encontro;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Recarrega o estado aberto dos encontros persistidos no PostgreSQL ao subir a aplicação e encerra
 * imediatamente os que venceram durante a parada.
 */
@Component
class CarregadorDeEncontros implements ApplicationRunner {
  private static final Logger LOG = LoggerFactory.getLogger(CarregadorDeEncontros.class);

  private final Encontros encontros;

  CarregadorDeEncontros(Encontros encontros) {
    this.encontros = encontros;
  }

  @Override
  public void run(ApplicationArguments args) {
    int abertos = encontros.carregarNoBoot();
    LOG.info("Carregador de encontros: {} encontro(s) aberto(s) após verificação no boot", abertos);
  }
}
