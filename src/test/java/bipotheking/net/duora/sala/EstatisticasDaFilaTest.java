package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class EstatisticasDaFilaTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1994, 8, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private EstatisticasDaFila estatisticas;

  @Test
  void agoraContaApenasAguardandoVagaReaisEMaisAntiga() {
    assertThat(estatisticas.agora())
        .isEqualTo(new EsperaAtualDaFila(0, java.util.Optional.empty()));

    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criarReal("Carol", NASCIMENTO);
    ContaDeTeste teste = contas.criar("Teste", NASCIMENTO);

    Instant tMaisAntiga = INICIO.minus(Duration.ofMinutes(10));
    inserirNaFila(ana, tMaisAntiga, false, null);
    inserirNaFila(bia, INICIO.minus(Duration.ofMinutes(2)), false, null);
    // Já pareada: não conta como aguardando vaga
    inserirNaFila(carol, INICIO.minus(Duration.ofMinutes(20)), false, "enc-1");
    // Conta de teste: ignorada
    inserirNaFila(teste, INICIO.minus(Duration.ofMinutes(30)), true, null);

    EsperaAtualDaFila agora = estatisticas.agora();
    assertThat(agora.aguardandoVaga()).isEqualTo(2);
    assertThat(agora.esperaMaisLongaDesde()).contains(tMaisAntiga);
  }

  @Test
  void esperaMaximaPorVagaSegundosRespeitaLimitesDoDia() {
    LocalDate dia = INICIO.atZone(IntervaloDeDia.FUSO).toLocalDate();
    IntervaloDeDia intervalo = IntervaloDeDia.de(dia);

    assertThat(estatisticas.esperaMaximaPorVagaSegundos(intervalo)).isZero();

    inserirEsperaConcluida(intervalo.inicio().minusSeconds(90), intervalo.inicio(), true);
    inserirEsperaConcluida(
        intervalo.fim().minusSeconds(1).minusSeconds(245), intervalo.fim().minusSeconds(1), false);
    // Fora do intervalo (saiu_em == fim)
    inserirEsperaConcluida(intervalo.fim().minusSeconds(999), intervalo.fim(), true);

    assertThat(estatisticas.esperaMaximaPorVagaSegundos(intervalo)).isEqualTo(245L);
  }

  private void inserirNaFila(
      ContaDeTeste conta, Instant entrouEm, boolean deTeste, String encontroId) {
    jdbc.sql(
            """
            insert into fila_espera (conta_id, entrou_em, de_teste, encontro_id, cenario_id, pareado_em)
            values (:conta, :entrou, :teste, :enc, :cen, :par)
            """)
        .param("conta", conta.id().valor())
        .param("entrou", utc(entrouEm))
        .param("teste", deTeste)
        .param("enc", encontroId)
        .param("cen", encontroId == null ? null : "terraco")
        .param("par", encontroId == null ? null : utc(entrouEm))
        .update();
  }

  private void inserirEsperaConcluida(Instant entrouEm, Instant saiuEm, boolean pareada) {
    jdbc.sql(
            """
            insert into espera_concluida (id, entrou_em, saiu_em, pareada)
            values (:id, :entrou, :saiu, :pareada)
            """)
        .param("id", UUID.randomUUID())
        .param("entrou", utc(entrouEm))
        .param("saiu", utc(saiuEm))
        .param("pareada", pareada)
        .update();
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }
}
