package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.web.RelogioDeTeste;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** Observabilidade de criação acompanha o commit e não carrega credenciais ou apelidos. */
class ObservabilidadeDasSalasTest {
  private final Logger logger = (Logger) LoggerFactory.getLogger(Encontros.class);
  private final ListAppender<ILoggingEvent> registros = new ListAppender<>();
  private final FixtureDeSalas.Ambiente ambiente =
      FixtureDeSalas.ambiente(
          new RelogioDeTeste(Instant.parse("2026-12-01T12:00:00Z")), LimitesSala.PADRAO);

  @BeforeEach
  void capturar() {
    registros.start();
    logger.addAppender(registros);
  }

  @AfterEach
  void encerrarCaptura() {
    logger.detachAppender(registros);
    registros.stop();
  }

  @Test
  void criacaoSoApareceNoLogDepoisDoCommitSemSegredos() {
    AtomicReference<Encontros.Entrada> criada = new AtomicReference<>();
    ambiente
        .transacao()
        .executeWithoutResult(status -> {
          criada.set(ambiente.salas().criar(Apelido.de("NomeReservado"), Terraco.CENARIO));
          assertThat(registros.list).isEmpty();
        });

    assertThat(registros.list).hasSize(1);
    assertThat(registros.list.getFirst().getFormattedMessage())
        .contains("criada", "ANONIMA")
        .doesNotContain("NomeReservado", criada.get().token(), criada.get().visao().convite());
  }

  @Test
  void criacaoRevertidaNaoApareceNoLog() {
    ambiente
        .transacao()
        .executeWithoutResult(status -> {
          ambiente.salas().criar(Apelido.de("NomeReservado"), Terraco.CENARIO);
          status.setRollbackOnly();
        });

    assertThat(registros.list).isEmpty();
    assertThat(ambiente.salas().total()).isZero();
  }
}
