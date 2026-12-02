package bipotheking.net.duora.e2e;

import java.util.List;
import org.junit.jupiter.api.function.Executable;

/** Etapas de limpeza de recursos próprios, sem substituir a falha original do callback. */
final class LimpezaDeJornada {
  private LimpezaDeJornada() {}

  static void executar(List<? extends Executable> etapas) throws Throwable {
    Throwable primeira = null;
    for (Executable etapa : etapas) {
      try {
        etapa.execute();
      } catch (Throwable falha) {
        if (primeira == null) primeira = falha;
        else if (falha != primeira) primeira.addSuppressed(falha);
      }
    }
    if (primeira != null) throw primeira;
  }
}
