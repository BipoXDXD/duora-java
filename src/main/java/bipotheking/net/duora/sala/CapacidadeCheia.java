package bipotheking.net.duora.sala;

import bipotheking.net.duora.nucleo.ErroDeNegocio;
import java.io.Serial;
import java.time.Duration;
import java.util.Map;

/**
 * Todos os encontros ocupam vaga: vira 503 com {@code Retry-After: 60}. O convite continua valendo
 * para a próxima tentativa.
 */
public final class CapacidadeCheia extends ErroDeNegocio {

  /** Quanto esperar antes de tentar de novo. */
  public static final Duration TENTAR_DE_NOVO_EM = Duration.ofSeconds(60);

  @Serial private static final long serialVersionUID = 1L;

  CapacidadeCheia() {
    super(
        CodigoSala.CAPACIDADE_CHEIA,
        CodigoSala.CAPACIDADE_CHEIA.mensagem(),
        Map.of(),
        TENTAR_DE_NOVO_EM);
  }
}
