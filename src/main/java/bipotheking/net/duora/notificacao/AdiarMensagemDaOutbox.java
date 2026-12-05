package bipotheking.net.duora.notificacao;

import java.time.Instant;
import java.util.Objects;

/** Espera coordenada não é falha do provedor e não consome a cota de tentativas da outbox. */
public final class AdiarMensagemDaOutbox extends RuntimeException {
  private static final long serialVersionUID = 1L;
  private final Instant tentarApos;

  public AdiarMensagemDaOutbox(Instant tentarApos) {
    super("Aguardar permissão de despacho");
    this.tentarApos = Objects.requireNonNull(tentarApos);
  }

  public Instant tentarApos() {
    return tentarApos;
  }
}
