package bipotheking.net.duora.encontro;

import java.time.Clock;
import java.time.Instant;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** Adapter somente de teste: mantém os relógios controláveis das suítes anteriores. */
@Component
@Primary
final class TempoDasSalasDeTeste implements TempoDasSalas {
  private final Clock relogio;

  TempoDasSalasDeTeste(Clock relogio) {
    this.relogio = relogio;
  }

  @Override
  public Instant agora() {
    return relogio.instant();
  }
}
