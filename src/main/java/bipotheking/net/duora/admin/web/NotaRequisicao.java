package bipotheking.net.duora.admin.web;

import org.jspecify.annotations.Nullable;

/** Corpo opcional com nota interna de auditoria administrativa. */
record NotaRequisicao(@Nullable String nota) {

  static @Nullable String de(@Nullable NotaRequisicao corpo) {
    return corpo == null ? null : corpo.nota();
  }
}
