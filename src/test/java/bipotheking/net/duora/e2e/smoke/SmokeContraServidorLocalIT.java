package bipotheking.net.duora.e2e.smoke;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.e2e.CoturnRelayLocal;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Ensaio das jornadas do {@link SmokeIT} que criam contas, contra um servidor deste teste: o smoke
 * só roda de verdade em produção, e aqui a CI percebe se ele ficou para trás da tela ou se deixou
 * conta de teste no banco.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "duora.sessao.cookie-seguro=false",
      "duora.teste.habilitado=true",
      "duora.teste.segredo=" + SmokeContraServidorLocalIT.SEGREDO
    })
class SmokeContraServidorLocalIT {

  static final String SEGREDO = "segredo-local-so-para-o-ensaio-do-smoke";
  private static final String URL = "duora.url";
  private static final String SEGREDO_DO_SMOKE = "duora.teste.segredo";

  private static @Nullable CoturnRelayLocal coturn;

  @Value("${local.server.port}")
  private int porta;

  @Autowired private JdbcClient jdbc;

  private final SmokeIT smoke = new SmokeIT();

  @DynamicPropertySource
  static void registrarTurn(DynamicPropertyRegistry registro) throws Exception {
    CoturnRelayLocal ativo = new CoturnRelayLocal();
    coturn = ativo;
    registro.add("duora.turn.provedor", () -> "coturn");
    registro.add("duora.turn.somente-relay", () -> true);
    registro.add("duora.turn.urls", () -> "turn:127.0.0.1:3478?transport=udp");
    registro.add("duora.turn.segredo", ativo::segredo);
  }

  @AfterAll
  static void encerrarCoturn() {
    if (coturn != null) {
      coturn.close();
      coturn = null;
    }
  }

  @BeforeEach
  void apontarParaOServidorLocal() {
    System.setProperty(URL, "http://127.0.0.1:" + porta);
    System.setProperty(SEGREDO_DO_SMOKE, SEGREDO);
    SmokeIT.configurarTimeouts();
    smoke.preparar();
  }

  /** A limpeza do smoke falha sozinha se não conseguir excluir; o banco confirma que excluiu. */
  @AfterEach
  void limparSemDeixarConta() {
    try {
      smoke.limparContasEContextos();
    } finally {
      System.clearProperty(URL);
      System.clearProperty(SEGREDO_DO_SMOKE);
    }
    assertThat(contasDeSmokeVivas()).isZero();
  }

  @Test
  void encontroPrivado() {
    smoke.encontroPrivadoDeDuasContasDeTeste();
  }

  @Test
  void vozPeloTurn() throws Exception {
    smoke.vozPassaPeloTurnPublico();
  }

  private long contasDeSmokeVivas() {
    return jdbc.sql(
            """
            select count(*) from conta
             where email like 'smoke-%@teste.duora.invalid' and estado <> 'EXCLUIDA'
            """)
        .query(Long.class)
        .single();
  }
}
