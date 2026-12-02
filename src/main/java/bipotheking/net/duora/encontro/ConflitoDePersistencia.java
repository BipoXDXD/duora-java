package bipotheking.net.duora.encontro;

import java.io.Serial;

/**
 * O UPDATE não encontrou a versão SQL lida; a aplicação futura deve reler antes de responder409.
 */
public final class ConflitoDePersistencia extends RuntimeException {
  @Serial private static final long serialVersionUID = 1L;

  public ConflitoDePersistencia() {
    super("O encontro mudou desde a leitura.");
  }
}
