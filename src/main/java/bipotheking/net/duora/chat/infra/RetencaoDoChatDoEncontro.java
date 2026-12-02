package bipotheking.net.duora.chat.infra;

import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Apaga mensagens de encontros encerrados há pelo menos 30 dias, em lotes de até 1000. */
@Component
class RetencaoDoChatDoEncontro implements PoliticaDeRetencao {

  private static final Duration PRAZO = Duration.parse("P30D");

  private final MensagemEncontroJpaRepository jpa;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  RetencaoDoChatDoEncontro(
      MensagemEncontroJpaRepository jpa, TransactionTemplate transacao, Clock relogio) {
    this.jpa = jpa;
    this.transacao = transacao;
    this.relogio = relogio;
  }

  @Override
  public String nome() {
    return "chat-do-encontro";
  }

  @Override
  public Duration prazo() {
    return PRAZO;
  }

  @Override
  public int expirar(Instant limite) {
    OffsetDateTime antesDe = OffsetDateTime.ofInstant(limite, ZoneOffset.UTC);
    return Lotes.apagarAteAcabar(() ->
        Objects.requireNonNull(transacao.execute(status -> jpa.apagarExpiradasEmLote(antesDe))));
  }

  @Override
  public long tamanho() {
    OffsetDateTime antesDe =
        OffsetDateTime.ofInstant(relogio.instant().minus(PRAZO), ZoneOffset.UTC);
    return jpa.contarExpiradas(antesDe);
  }
}
