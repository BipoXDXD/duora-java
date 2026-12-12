package bipotheking.net.duora.push;

import static bipotheking.net.duora.push.PushApiTest.AUTH;
import static bipotheking.net.duora.push.PushApiTest.P256DH;
import static bipotheking.net.duora.push.PushApiTest.endpoint;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.push.EnvioDePushFalso.Enviado;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

/** A entrega dos avisos de push pela outbox, com o envio falso e o relógio controlado. */
@Import(EnvioDePushFalso.class)
class ProcessadorDePushTest extends BancoDeTeste {

  private static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");

  @Autowired private EnvioDePushFalso envio;
  @Autowired private AvisosDePush avisos;
  @Autowired private InscricoesDePush inscricoes;
  @Autowired private ContasDeTeste contas;
  @Autowired private DespachanteDaOutbox despachante;
  @Autowired private TransactionTemplate transacao;

  private ContaId lia;
  private UUID inscricao;

  @BeforeEach
  void preparar() {
    envio.esquecer();
    lia = contas.criarAtiva().id();
    inscricoes.inscrever(lia, endpoint("a"), P256DH, AUTH);
    inscricao = idDaInscricao();
  }

  @Test
  void entregaOTipoCompativel() {
    avisar();

    despachante.despacharAgora();

    assertThat(envio.enviados()).containsExactly(new Enviado(inscricao, TipoDePush.COMPATIVEL));
    assertThat(pendentes()).isZero();
  }

  @Test
  void avisoLevaOIdiomaDaConta() {
    avisar();
    despachante.despacharAgora();
    contas.usarIngles(lia);
    avisar();
    despachante.despacharAgora();

    assertThat(envio.idiomas()).containsExactly(Idioma.PT, Idioma.EN);
  }

  @Test
  void expiradaApagaAInscricao() {
    envio.responder(ResultadoDoEnvio.EXPIRADA);
    avisar();

    despachante.despacharAgora();

    assertThat(inscricoes.porId(inscricao)).isEmpty();
    assertThat(pendentes()).isZero();
  }

  @Test
  void falhaReagenda() {
    envio.responder(ResultadoDoEnvio.FALHOU);
    avisar();

    despachante.despacharAgora();

    assertThat(pendentes()).isEqualTo(1);
    assertThat(
            jdbc.sql("select tentativas from outbox where tipo = 'push'")
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    assertThat(
            jdbc.sql("select ultimo_erro from outbox where tipo = 'push'")
                .query(String.class)
                .single())
        .doesNotContain("https");
    assertThat(inscricoes.porId(inscricao)).isPresent();
  }

  @Test
  void inscricaoSumidaNaoEnvia() {
    avisar();
    inscricoes.remover(lia, endpoint("a"));

    despachante.despacharAgora();

    assertThat(envio.enviados()).isEmpty();
    assertThat(pendentes()).isZero();
  }

  @Test
  void avisoComMaisDe1hNaoSai() {
    avisar();
    relogio.avancar(Duration.ofHours(1).plusSeconds(1));

    despachante.despacharAgora();

    assertThat(envio.enviados()).isEmpty();
    assertThat(pendentes()).isZero();
  }

  @ParameterizedTest
  @CsvSource({"21:59, true", "22:00, false", "07:59, false", "08:00, true"})
  void avisoQueCairiaAs22hNaoSai(String hora, boolean sai) {
    relogio.ajustar(LocalDateTime.parse("2026-11-22T" + hora).atZone(BRASILIA).toInstant());
    avisar();

    despachante.despacharAgora();

    assertThat(envio.enviados()).hasSize(sai ? 1 : 0);
    assertThat(pendentes()).isZero();
  }

  private void avisar() {
    transacao.executeWithoutResult(status -> avisos.registrar(lia, TipoDePush.COMPATIVEL));
  }

  private UUID idDaInscricao() {
    return jdbc.sql("select id from push_inscricao").query(UUID.class).single();
  }

  private long pendentes() {
    return jdbc.sql("select count(*) from outbox where tipo = 'push' and carga is not null")
        .query(Long.class)
        .single();
  }
}
