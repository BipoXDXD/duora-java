package bipotheking.net.duora.notificacao;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Porta de revalidação da chamada associada a um aviso {@code CHAMADA}, usando somente tipos JDK
 * para evitar ciclos entre {@code notificacao}, {@code push} e {@code voz}.
 */
public interface AutorizacaoDeAvisoDeChamada {

  record Referencia(UUID chamadaId, UUID conexaoId, UUID destino, Instant limiteOriginal) {

    public Referencia {
      Objects.requireNonNull(chamadaId, "chamadaId");
      Objects.requireNonNull(conexaoId, "conexaoId");
      Objects.requireNonNull(destino, "destino");
      Objects.requireNonNull(limiteOriginal, "limiteOriginal");
    }
  }

  boolean permite(Referencia referencia, Instant agora);
}
