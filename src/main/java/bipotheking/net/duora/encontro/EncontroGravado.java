package bipotheking.net.duora.encontro;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Metadados da linha V80 mais seu retrato; versao é o contador SQL, não Estado.versao. */
public record EncontroGravado(
    String id,
    RepositorioDeEncontros.Origem origem,
    String cenarioId,
    Optional<String> conviteResumo,
    Optional<String> conviteValor,
    long versao,
    RetratoGravado retrato,
    Instant abertoEm,
    Optional<Instant> terminaEm,
    Optional<Instant> encerradoEm,
    Optional<String> motivo) {
  public EncontroGravado {
    Objects.requireNonNull(id);
    Objects.requireNonNull(origem);
    Objects.requireNonNull(cenarioId);
    Objects.requireNonNull(conviteResumo);
    Objects.requireNonNull(conviteValor);
    Objects.requireNonNull(retrato);
    Objects.requireNonNull(abertoEm);
    Objects.requireNonNull(terminaEm);
    Objects.requireNonNull(encerradoEm);
    Objects.requireNonNull(motivo);
  }

  public EncontroGravado(
      String id,
      RepositorioDeEncontros.Origem origem,
      String cenarioId,
      Optional<String> conviteResumo,
      long versao,
      RetratoGravado retrato,
      Instant abertoEm,
      Optional<Instant> terminaEm,
      Optional<Instant> encerradoEm,
      Optional<String> motivo) {
    this(
        id,
        origem,
        cenarioId,
        conviteResumo,
        Optional.empty(),
        versao,
        retrato,
        abertoEm,
        terminaEm,
        encerradoEm,
        motivo);
  }

  @Override
  public String toString() {
    return "EncontroGravado[versao=" + versao + "]";
  }
}
