package bipotheking.net.duora.moderacao;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Página keyset da trilha de auditoria administrativa ordenada por {@code seq} decrescente. */
public record PaginaDeAuditoria(List<RegistroDeAuditoria> itens, Optional<Long> proximaAntesDe) {

  public PaginaDeAuditoria {
    Objects.requireNonNull(itens, "itens");
    itens = List.copyOf(itens);
    Objects.requireNonNull(proximaAntesDe, "proximaAntesDe");
  }
}
