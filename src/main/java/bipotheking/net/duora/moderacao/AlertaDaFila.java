package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.notificacao.Outbox;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Avalia periodicamente pendências críticas (P0/CSAM novos e itens vencidos) e enfileira alerta
 * agregado na {@link Outbox} com deduplicação por janela de 15 minutos UTC em {@code alerta_fila}.
 */
@Component
public class AlertaDaFila {

  static final String MOTIVO_URGENTE = "URGENTE";
  static final String MOTIVO_VENCIDA = "VENCIDA";
  private static final Duration JANELA_SILENCIO_VENCIDA = Duration.ofHours(6);

  private final RepositorioDeResumoDaFila repositorio;
  private final ResumoDaFila resumoDaFila;
  private final DestinatariosDeAlertaDeModeracao destinatarios;
  private final Outbox outbox;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  AlertaDaFila(
      RepositorioDeResumoDaFila repositorio,
      ResumoDaFila resumoDaFila,
      DestinatariosDeAlertaDeModeracao destinatarios,
      Outbox outbox,
      TransactionTemplate transacao,
      Clock relogio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.resumoDaFila = Objects.requireNonNull(resumoDaFila, "resumoDaFila");
    this.destinatarios = Objects.requireNonNull(destinatarios, "destinatarios");
    this.outbox = Objects.requireNonNull(outbox, "outbox");
    this.transacao = Objects.requireNonNull(transacao, "transacao");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  public void verificar() {
    if (destinatarios.emails().isEmpty()) {
      return;
    }
    transacao.executeWithoutResult(_ -> verificarNaTransacao());
  }

  private void verificarNaTransacao() {
    Instant agora = relogio.instant();
    EstadoDaFila resumo = resumoDaFila.agora();
    Optional<Instant> ultimoUrgente = repositorio.ultimoAlerta(MOTIVO_URGENTE);
    boolean dispararUrgente = repositorio.existeUrgenteCriadaApos(ultimoUrgente);

    Optional<Instant> ultimoVencida = repositorio.ultimoAlerta(MOTIVO_VENCIDA);
    Instant corteSilencio = agora.minus(JANELA_SILENCIO_VENCIDA);
    boolean dispararVencida =
        resumo.vencidas() > 0
            && (ultimoVencida.isEmpty() || !ultimoVencida.get().isAfter(corteSilencio));

    if (!dispararUrgente && !dispararVencida) {
      return;
    }

    Instant janela = janelaUtc(agora);
    boolean inseriu = false;
    if (dispararUrgente && repositorio.registrarAlerta(janela, MOTIVO_URGENTE, agora)) {
      inseriu = true;
    }
    if (dispararVencida && repositorio.registrarAlerta(janela, MOTIVO_VENCIDA, agora)) {
      inseriu = true;
    }
    if (inseriu) {
      int urgentes = resumo.p0Pendentes() + resumo.casosAbertos();
      outbox.registrar(
          EmailDeAlertaDaFila.TIPO,
          "alerta-fila:" + janela,
          new EmailDeAlertaDaFila.Carga(urgentes, resumo.vencidas()));
    }
  }

  static Instant janelaUtc(Instant agora) {
    OffsetDateTime utc = agora.atOffset(ZoneOffset.UTC);
    int minuto = utc.getMinute() - (utc.getMinute() % 15);
    return utc.withMinute(minuto).withSecond(0).withNano(0).toInstant();
  }

  @Component
  @ConditionalOnProperty(
      name = "duora.agendamentos.habilitados",
      havingValue = "true",
      matchIfMissing = true)
  static class Agendamento {

    private final AlertaDaFila alerta;

    Agendamento(AlertaDaFila alerta) {
      this.alerta = Objects.requireNonNull(alerta, "alerta");
    }

    @Scheduled(cron = "${duora.moderacao.alerta.cron}", zone = "UTC")
    void executar() {
      alerta.verificar();
    }
  }
}
