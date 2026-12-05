package bipotheking.net.duora.notificacao.infra;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.notificacao.AdiarMensagemDaOutbox;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.web.BancoDeTeste;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class AdiamentoDaOutboxTest extends BancoDeTeste {
  @Autowired private Outbox outbox;
  @Autowired private TransactionTemplate transacao;
  @Autowired private GeradorDeIds ids;
  @Autowired private JsonMapper json;

  @Test
  void esperarPermissaoNaoQueimaTentativas() {
    transacao.executeWithoutResult(s ->
        outbox.registrar(
            ProcessadorFalso.TIPO,
            "titular",
            new ProcessadorFalso.CargaFalsa("destino", "sintetico")));
    var proxima = relogio.instant().plusSeconds(600);
    var falso =
        ProcessadorFalso.comGancho(() -> {
          throw new AdiarMensagemDaOutbox(proxima);
        });
    var despacho =
        new DespachanteDaOutbox(
            jdbc,
            transacao,
            relogio,
            ids,
            List.of(falso),
            new Backoff(java.util.random.RandomGenerator.getDefault()),
            json,
            new SimpleMeterRegistry());
    for (int i = 0; i < 12; i++) {
      jdbc.sql("update outbox set proxima_tentativa_em = :agora")
          .param("agora", OffsetDateTime.ofInstant(relogio.instant(), java.time.ZoneOffset.UTC))
          .update();
      assertThat(despacho.despacharAgora()).isZero();
    }
    assertThat(jdbc.sql("select tentativas from outbox").query(Integer.class).single()).isZero();
    assertThat(
            jdbc.sql(
                    "select carga is not null and reservada_ate is null and falhou_em is null from outbox")
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(
            jdbc.sql("select proxima_tentativa_em from outbox")
                .query(OffsetDateTime.class)
                .single()
                .toInstant())
        .isEqualTo(proxima);
  }

  @Test
  void cancelamentoDuranteProcessamentoNaoRessuscitaCargaNemReserva() {
    transacao.executeWithoutResult(s ->
        outbox.registrar(
            ProcessadorFalso.TIPO,
            "titular",
            new ProcessadorFalso.CargaFalsa("destino", "sintetico")));
    var falso =
        ProcessadorFalso.comGancho(() -> {
          outbox.esquecerTitular("titular");
          throw new AdiarMensagemDaOutbox(relogio.instant().plusSeconds(30));
        });
    var despacho =
        new DespachanteDaOutbox(
            jdbc,
            transacao,
            relogio,
            ids,
            List.of(falso),
            new Backoff(java.util.random.RandomGenerator.getDefault()),
            json,
            new SimpleMeterRegistry());
    assertThat(despacho.despacharAgora()).isZero();
    assertThat(
            jdbc.sql(
                    "select carga is null and reservada_ate is null and enviada_em is null and falhou_em is not null from outbox")
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(jdbc.sql("select tentativas from outbox").query(Integer.class).single()).isZero();
  }
}
