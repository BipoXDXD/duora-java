package bipotheking.net.duora.e2e.piloto;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Ensaio da {@link RodadaDeAgentesIT} contra um servidor deste teste, com a fila rodando sozinha: a
 * rodada só vale de verdade no ambiente alvo, e aqui a CI percebe se ela ficou para trás do app ou
 * se deixou conta de teste no banco. A capacidade de 11 faz a rodada baixá-la e devolvê-la.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "duora.sessao.cookie-seguro=false",
      "duora.agendamentos.habilitados=true",
      "duora.encontros.maximo-simultaneos=11",
      "duora.admin.emails=" + RodadaContraServidorLocalIT.EMAIL_DO_ADMIN,
      "duora.teste.habilitado=true",
      "duora.teste.segredo=" + RodadaContraServidorLocalIT.SEGREDO
    })
class RodadaContraServidorLocalIT {

  static final String SEGREDO = "segredo-local-so-para-o-ensaio-da-rodada";
  static final String EMAIL_DO_ADMIN = "mod-rodada@real.example";
  private static final String URL = "duora.url";
  private static final String SEGREDO_DA_RODADA = "duora.teste.segredo";
  private static final String COOKIE_DO_ADMIN = "duora.piloto.admin.cookie";

  private static @Nullable String cookieDoAdmin;

  @Value("${local.server.port}")
  private int porta;

  @Autowired private JdbcClient jdbc;
  @Autowired private ContasDeTeste contas;

  private final RodadaDeAgentesIT rodada = new RodadaDeAgentesIT();

  @BeforeEach
  void apontarParaOServidorLocal() {
    voltarACapacidadeDaPropriedade();
    if (cookieDoAdmin == null) {
      cookieDoAdmin = contas.criarAdmin(EMAIL_DO_ADMIN, "Moderador").cookie();
    }
    System.setProperty(URL, "http://127.0.0.1:" + porta);
    System.setProperty(SEGREDO_DA_RODADA, SEGREDO);
    System.setProperty(COOKIE_DO_ADMIN, cookieDoAdmin);
    RodadaDeAgentesIT.iniciarRelatorio();
    rodada.preparar();
  }

  /** A limpeza da rodada falha sozinha se não conseguir excluir; o banco confirma que excluiu. */
  @AfterEach
  void limparSemDeixarConta() throws IOException {
    try {
      rodada.limparContas();
      RodadaDeAgentesIT.gravarRelatorio();
    } finally {
      System.clearProperty(URL);
      System.clearProperty(SEGREDO_DA_RODADA);
      System.clearProperty(COOKIE_DO_ADMIN);
      voltarACapacidadeDaPropriedade();
    }
    assertThat(contasDaRodadaVivas()).isZero();
  }

  @Test
  void paresCompativeis() throws InterruptedException {
    rodada.paresCompativeisSaoPareadosEIncompativeisNao();
  }

  @Test
  void excedente() {
    rodada.excedenteEsperaComPosicao();
  }

  @Test
  void jornadaCompleta() {
    rodada.jornadaCompletaComFeedback();
  }

  @Test
  void sairEBloquear() throws InterruptedException {
    rodada.sairEBloquearValemNaHora();
  }

  @Test
  void conversaDepoisDaConexao() {
    rodada.conversaDepoisDaConexao();
  }

  @Test
  @Disabled(
      "Defeito conhecido: a exclusão apaga o e-mail, único sinal de conta de teste, e a conta"
          + " excluída volta a contar nas métricas")
  void metricasReais() {
    rodada.metricasReaisNaoMudam();
  }

  /** O banco é um só para toda a JVM: a linha gravada pela rodada valeria nos outros testes. */
  private void voltarACapacidadeDaPropriedade() {
    jdbc.sql("delete from configuracao_piloto").update();
  }

  private long contasDaRodadaVivas() {
    return jdbc.sql(
            """
            select count(*) from conta
             where email like 'piloto-%@teste.duora.invalid' and estado <> 'EXCLUIDA'
            """)
        .query(Long.class)
        .single();
  }
}
