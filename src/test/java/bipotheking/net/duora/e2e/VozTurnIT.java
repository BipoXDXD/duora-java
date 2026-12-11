package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.ComAudioSimulado;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.e2e.VozPagina.EstatisticasDeVoz;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Chamada contra servidor {@code coturn/coturn:4.19.2-r0} real com {@code somente-relay} vindo do
 * servidor, sem forçar a política na página: valida par selecionado {@code relay}, energia/bytes
 * crescentes e que nenhum sinal recebido leva o endereço da outra pessoa.
 */
@ComAudioSimulado
@Import(ConexoesDeTeste.class)
class VozTurnIT extends ContaE2eBase {

  private static final Object LOCK = new Object();
  private static final Predicate<String> RELAY_SEM_ORIGEM =
      candidato -> candidato.contains(" typ relay raddr 0.0.0.0 rport 0");

  private static volatile @Nullable CoturnRelayLocal coturn;

  @Autowired private ConexoesDeTeste conexoes;
  @Autowired private JsonMapper json;

  @DynamicPropertySource
  static void registrarTurn(DynamicPropertyRegistry registry) throws Exception {
    CoturnRelayLocal ativo = garantirCoturn();
    registry.add("duora.turn.provedor", () -> "coturn");
    registry.add("duora.turn.somente-relay", () -> true);
    registry.add("duora.turn.urls", () -> "turn:127.0.0.1:3478?transport=udp");
    registry.add("duora.turn.segredo", ativo::segredo);
  }

  @AfterAll
  static void encerrarCoturn() {
    synchronized (LOCK) {
      if (coturn != null) {
        coturn.close();
        coturn = null;
      }
    }
  }

  private static CoturnRelayLocal garantirCoturn() throws Exception {
    synchronized (LOCK) {
      if (coturn == null) {
        coturn = new CoturnRelayLocal();
      }
      return coturn;
    }
  }

  @Test
  void chamadaWebRtcPassaPorRelayRealComCredenciaisNoStore(Participantes participantes) {
    var cenario = conexoes.criar();
    List<String> cabecalhosCredenciais = new CopyOnWriteArrayList<>();
    List<String> corposCredenciais = new CopyOnWriteArrayList<>();

    TerracoPagina tabAna =
        Contas.comConta(participantes.novo(VozPagina.sondas(false, false)), cenario.ana(), raiz());
    participantes.permitirMicrofone(tabAna);
    TerracoPagina tabBia =
        Contas.comConta(participantes.novo(VozPagina.sondas(false, false)), cenario.bia(), raiz());
    participantes.permitirMicrofone(tabBia);

    tabAna
        .page()
        .onResponse(resposta -> {
          if (resposta.url().endsWith("/credenciais")) {
            cabecalhosCredenciais.add(resposta.headerValue(HttpHeaders.CACHE_CONTROL));
            corposCredenciais.add(resposta.text());
          }
        });

    new ConexoesPagina(tabAna).abrirConversa(raiz(), cenario.conexao());
    new ConexoesPagina(tabBia).abrirConversa(raiz(), cenario.conexao());
    VozPagina vozAna = new VozPagina(tabAna);
    VozPagina vozBia = new VozPagina(tabBia);

    vozAna.botao("Ligar por voz").click();
    assertThat(vozBia.botao("Aceitar")).isVisible();
    vozBia.botao("Aceitar").click();
    assertThat(vozAna.botao("Ligar microfone")).isVisible();
    assertThat(vozBia.botao("Ligar microfone")).isVisible();
    vozAna.aguardarTransporte();
    vozBia.aguardarTransporte();

    vozAna.botao("Ligar microfone").click();
    vozBia.botao("Ligar microfone").click();
    assertThat(vozAna.botao("Desligar microfone")).isVisible();
    assertThat(vozBia.botao("Desligar microfone")).isVisible();

    assertThat(cabecalhosCredenciais).isNotEmpty().allMatch("no-store"::equals);
    assertThat(corposCredenciais)
        .isNotEmpty()
        .allMatch(c -> c.contains("turn:127.0.0.1:3478"))
        .allMatch(c -> c.contains("\"somenteRelay\":true"));

    AtomicReference<EstatisticasDeVoz> statsBia = new AtomicReference<>();
    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(400))
        .untilAsserted(() -> {
          EstatisticasDeVoz atual = vozBia.estatisticas(Duration.ofMillis(900));
          assertThat(atual.localType()).isEqualTo("relay");
          assertThat(atual.remoteType()).isEqualTo("relay");
          assertThat(atual.segunda().packetsReceived())
              .isGreaterThan(atual.primeira().packetsReceived());
          assertThat(atual.segunda().bytesReceived())
              .isGreaterThan(atual.primeira().bytesReceived());
          assertThat(atual.segunda().totalAudioEnergy())
              .isGreaterThan(atual.primeira().totalAudioEnergy());
          statsBia.set(atual);
        });
    assertThat(statsBia.get().selectedPairId()).isNotBlank();

    await()
        .atMost(Duration.ofSeconds(10))
        .pollInterval(Duration.ofMillis(400))
        .untilAsserted(() -> {
          EstatisticasDeVoz atual = vozAna.estatisticas(Duration.ofMillis(900));
          assertThat(atual.localType()).isEqualTo("relay");
          assertThat(atual.remoteType()).isEqualTo("relay");
          assertThat(atual.segunda().packetsReceived())
              .isGreaterThan(atual.primeira().packetsReceived());
          assertThat(atual.segunda().bytesReceived())
              .isGreaterThan(atual.primeira().bytesReceived());
        });

    assertThat(candidatosRecebidos(vozAna)).isNotEmpty().allMatch(RELAY_SEM_ORIGEM);
    assertThat(candidatosRecebidos(vozBia)).isNotEmpty().allMatch(RELAY_SEM_ORIGEM);

    vozAna.botao("Encerrar").click();
  }

  /** Os candidatos que o servidor entregou à página, soltos ou dentro do SDP. */
  private List<String> candidatosRecebidos(VozPagina voz) {
    List<String> candidatos = new ArrayList<>();
    for (String sinal : voz.sinaisRecebidos()) {
      JsonNode corpo = json.readTree(sinal);
      candidatos.add(corpo.path("candidato").path("candidate").asString(""));
      corpo
          .path("descricao")
          .path("sdp")
          .asString("")
          .lines()
          .filter(linha -> linha.startsWith("a=candidate:"))
          .forEach(candidatos::add);
    }
    candidatos.removeIf(String::isEmpty);
    return candidatos;
  }
}
