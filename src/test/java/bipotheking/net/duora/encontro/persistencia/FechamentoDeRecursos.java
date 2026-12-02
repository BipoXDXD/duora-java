package bipotheking.net.duora.encontro.persistencia;

import java.util.Objects;

/** Fecha todos os recursos de teste e conserva a falha original com as demais suprimidas. */
final class FechamentoDeRecursos {
  private FechamentoDeRecursos() {}

  static void fechar(Runnable... recursos) {
    Throwable primeira = tentarFechar(null, recursos);
    if (primeira instanceof RuntimeException falha) throw falha;
    if (primeira instanceof Error falha) throw falha;
  }

  static void aposFalha(Throwable original, Runnable... recursos) {
    tentarFechar(Objects.requireNonNull(original), recursos);
  }

  private static Throwable tentarFechar(Throwable primeira, Runnable[] recursos) {
    for (Runnable recurso : recursos) {
      try {
        recurso.run();
      } catch (RuntimeException | Error falha) {
        if (primeira == null) primeira = falha;
        else if (falha != primeira) primeira.addSuppressed(falha);
      }
    }
    return primeira;
  }
}
