package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.ComAudioSimulado;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.e2e.VozPagina.EstatisticasDeVoz;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Força política {@code relay} contra servidor {@code coturn/coturn:4.19.2-r0} real com credencial
 * emitida por {@code /api/voz/chamadas/{id}/credenciais} e valida par selecionado {@code relay} e
 * energia/bytes crescentes.
 */
@ComAudioSimulado
@Import(ConexoesDeTeste.class)
class VozTurnIT extends ContaE2eBase {

  private static final Object LOCK = new Object();
  private static volatile @Nullable CoturnRelayLocal coturn;

  @Autowired private ConexoesDeTeste conexoes;

  @DynamicPropertySource
  static void registrarTurn(DynamicPropertyRegistry registry) throws Exception {
    CoturnRelayLocal ativo = garantirCoturn();
    registry.add("duora.turn.provedor", () -> "coturn");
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
        Contas.comConta(participantes.novo(VozPagina.sondas(true, false)), cenario.ana(), raiz());
    participantes.permitirMicrofone(tabAna);
    TerracoPagina tabBia =
        Contas.comConta(participantes.novo(VozPagina.sondas(true, false)), cenario.bia(), raiz());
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
    assertThat(corposCredenciais).isNotEmpty().allMatch(c -> c.contains("turn:127.0.0.1:3478"));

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

    vozAna.botao("Encerrar").click();
  }
}
