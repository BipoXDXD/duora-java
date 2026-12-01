package bipotheking.net.duora.push.infra;

import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A inscrição de push some 180 dias depois da última renovação ({@code atualizada_em}): cada {@code
 * PUT /api/push/inscricao} do mesmo navegador renova, então a parada é de um navegador sem uso.
 */
@Component
class RetencaoDeInscricoes implements PoliticaDeRetencao {

  private static final Duration PRAZO = Duration.parse("P180D");

  private final JdbcClient jdbc;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  RetencaoDeInscricoes(JdbcClient jdbc, TransactionTemplate transacao, Clock relogio) {
    this.jdbc = jdbc;
    this.transacao = transacao;
    this.relogio = relogio;
  }

  @Override
  public String nome() {
    return "inscricoes-de-push-paradas";
  }

  @Override
  public Duration prazo() {
    return PRAZO;
  }

  @Override
  public int expirar(Instant limite) {
    OffsetDateTime antesDe = OffsetDateTime.ofInstant(limite, ZoneOffset.UTC);
    return Lotes.apagarAteAcabar(
        () -> Objects.requireNonNull(transacao.execute(status -> apagarLote(antesDe))));
  }

  private int apagarLote(OffsetDateTime antesDe) {
    return jdbc.sql(
            """
            delete from push_inscricao where id in (
                select id from push_inscricao where atualizada_em < :limite limit 1000)
            """)
        .param("limite", antesDe)
        .update();
  }

  @Override
  public long tamanho() {
    return jdbc.sql("select count(*) from push_inscricao where atualizada_em < :limite")
        .param("limite", OffsetDateTime.ofInstant(relogio.instant().minus(PRAZO), ZoneOffset.UTC))
        .query(Long.class)
        .single();
  }
}
