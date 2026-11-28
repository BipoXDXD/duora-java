package bipotheking.net.duora.sala;

import bipotheking.net.duora.sala.dominio.Movimento;
import bipotheking.net.duora.sala.dominio.MovimentoDaFila;
import bipotheking.net.duora.sala.dominio.RepositorioDeEsperas;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * O movimento da fila, igual para todas as contas: calculado no máximo uma vez a cada 5 minutos por
 * instância, pelo {@link Clock}. O front também guarda a resposta por 5 minutos.
 */
@Service
public class Liquidez {

  static final Duration VALIDADE = Duration.ofMinutes(5);

  private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

  private final RepositorioDeEsperas esperas;
  private final Clock relogio;

  private @Nullable Calculado guardado;

  Liquidez(RepositorioDeEsperas esperas, Clock relogio) {
    this.esperas = esperas;
    this.relogio = relogio;
  }

  private record Calculado(Instant em, Movimento movimento) {}

  /** O movimento guardado, ou um novo se o guardado tem 5 minutos ou mais. */
  public synchronized Movimento agora() {
    Instant agora = relogio.instant();
    Calculado atual = guardado;
    if (atual != null && agora.isBefore(atual.em().plus(VALIDADE))) {
      return atual.movimento();
    }
    Instant desde = agora.minus(MovimentoDaFila.JANELA_DOS_PICOS);
    Movimento movimento = MovimentoDaFila.calcular(esperas.desde(desde), agora, FUSO);
    guardado = new Calculado(agora, movimento);
    return movimento;
  }

  /** Esquece o movimento guardado (o relógio dos testes volta no tempo entre um teste e outro). */
  synchronized void esquecer() {
    guardado = null;
  }
}
