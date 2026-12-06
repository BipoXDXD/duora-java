package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import bipotheking.net.duora.moderacao.dominio.Severidade;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Cálculo de severidade e prazos de SLA exposto na API pública de {@code moderacao}. */
@Component
public class SlasDaFila {

  private final PrazosDeModeracao prazos;
  private final Clock relogio;

  SlasDaFila(PrazosDeModeracao prazos, Clock relogio) {
    this.prazos = Objects.requireNonNull(prazos, "prazos");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  public Instant agora() {
    return relogio.instant();
  }

  public Instant prazoDaFoto(Instant enviadaEm) {
    return prazos.prazoDaFoto(enviadaEm);
  }

  public String severidadeDenunciaPublica(String motivo) {
    return Severidade.daDenunciaPublica(motivo).name();
  }

  public Instant prazoDenunciaPublica(String motivo, Instant criadaEm) {
    return prazos.prazo(Severidade.daDenunciaPublica(motivo), criadaEm);
  }

  public boolean vencida(Instant prazo, Instant agora) {
    return prazos.vencida(prazo, agora);
  }
}
