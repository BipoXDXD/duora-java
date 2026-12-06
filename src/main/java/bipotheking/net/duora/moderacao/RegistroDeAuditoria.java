package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Linha de auditoria administrativa para exibição no painel. */
public record RegistroDeAuditoria(
    long seq,
    String adminApelido,
    TipoDeAcao tipo,
    Optional<String> alvoApelido,
    Optional<String> referencia,
    Optional<String> nota,
    Instant criadaEm) {

  public RegistroDeAuditoria {
    Objects.requireNonNull(adminApelido, "adminApelido");
    Objects.requireNonNull(tipo, "tipo");
    Objects.requireNonNull(alvoApelido, "alvoApelido");
    Objects.requireNonNull(referencia, "referencia");
    Objects.requireNonNull(nota, "nota");
    Objects.requireNonNull(criadaEm, "criadaEm");
  }
}
