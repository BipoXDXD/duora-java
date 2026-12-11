package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.ComAudioSimulado;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.e2e.VozPagina.EstatisticasDeVoz;
import com.microsoft.playwright.options.AriaRole;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * Jornadas reais de voz WebRTC em navegador completo com captura voluntária, silêncio local,
 * permissão negada recuperável, gesto de autoplay, acessibilidade e corte cruzado.
 */
@ComAudioSimulado
@Import(ConexoesDeTeste.class)
class VozIT extends ContaE2eBase {

  @Autowired private ConexoesDeTeste conexoes;

  @Test
  void microfoneDesligadoTresSegundosDepoisEnergiaCresceSilencioLocalECorteCruzado(
      Participantes participantes) throws InterruptedException {
    var cenario = conexoes.criar();
    TerracoPagina tabAna =
        Contas.comConta(participantes.novo(VozPagina.sondas(false, false)), cenario.ana(), raiz());
    participantes.permitirMicrofone(tabAna);
    TerracoPagina tabBia =
        Contas.comConta(participantes.novo(VozPagina.sondas(false, false)), cenario.bia(), raiz());
    participantes.permitirMicrofone(tabBia);

    ConexoesPagina conversaAna =
        new ConexoesPagina(tabAna).abrirConversa(raiz(), cenario.conexao());
    ConexoesPagina listaBia = new ConexoesPagina(tabBia).abrirLista(raiz());
    VozPagina vozAna = new VozPagina(tabAna);
    VozPagina vozBia = new VozPagina(tabBia);

    vozAna.botao("Ligar por voz").click();
    assertThat(vozAna.status("Chamando Bia…")).isVisible();
    assertThat(vozBia.chamadaRecebida()).isVisible();
    assertSemViolacoes(tabBia.page(), "voz: banner de chamada recebida");

    vozBia
        .chamadaRecebida()
        .getByRole(
            AriaRole.BUTTON,
            new com.microsoft.playwright.Locator.GetByRoleOptions()
                .setName("Abrir conversa")
                .setExact(true))
        .click();
    assertThat(vozBia.status("Chamada de voz de Ana.")).isVisible();
    assertSemViolacoes(tabBia.page(), "voz: chamada tocando");

    vozBia.botao("Aceitar").click();
    assertThat(vozAna.botao("Ligar microfone")).isVisible();
    assertThat(vozBia.botao("Ligar microfone")).isVisible();
    assertThat(vozAna.status("Seu microfone está desligado.")).isVisible();
    assertThat(vozBia.status("Seu microfone está desligado.")).isVisible();

    // Microfone começa desligado e permanece sem transmissão por 3 segundos.
    Thread.sleep(3_000);
    assertThat(vozAna.botao("Ligar microfone")).hasAttribute("aria-pressed", "false");
    assertThat(vozAna.botao("Desligar microfone")).hasCount(0);
    if (!"webkit".equals(Navegador.NOME)) {
      EstatisticasDeVoz semMic = vozBia.estatisticas(Duration.ofMillis(400));
      assertThat(semMic.segunda().totalAudioEnergy())
          .as("sem microfone ligado não há energia remota")
          .isLessThanOrEqualTo(0.0001);

      // Ligar microfone na Ana -> energia de áudio remota na Bia cresce em até 10 s.
      vozAna.aguardarTransporte();
      vozAna.botao("Ligar microfone").click();
      assertThat(vozAna.botao("Desligar microfone")).isVisible();
      assertThat(vozAna.botao("Desligar microfone")).hasAttribute("aria-pressed", "true");

      AtomicReference<EstatisticasDeVoz> comAudio = new AtomicReference<>();
      await()
          .atMost(Duration.ofSeconds(20))
          .pollInterval(Duration.ofMillis(400))
          .untilAsserted(() -> {
            EstatisticasDeVoz stats = vozBia.estatisticas(Duration.ofMillis(900));
            assertThat(stats.segunda().packetsReceived())
                .isGreaterThan(stats.primeira().packetsReceived());
            assertThat(stats.segunda().bytesReceived())
                .isGreaterThan(stats.primeira().bytesReceived());
            assertThat(stats.segunda().totalAudioEnergy())
                .isGreaterThan(stats.primeira().totalAudioEnergy());
            comAudio.set(stats);
          });
      assertThat(comAudio.get().segunda().totalAudioEnergy()).isGreaterThan(0.0);

      // Silêncio local na Bia não altera o microfone da Ana.
      vozBia.botao("Silenciar Ana").click();
      assertThat(vozBia.botao("Ouvir Ana")).hasAttribute("aria-pressed", "true");
      assertThat(vozBia.audioLocalSilenciado()).isTrue();
      assertThat(vozAna.botao("Desligar microfone")).isVisible();
      vozBia.botao("Ouvir Ana").click();
      assertThat(vozBia.audioLocalSilenciado()).isFalse();

      // Navegação por teclado e varredura axe com a chamada ativa.
      vozAna.botao("Desligar microfone").focus();
      vozAna.botao("Desligar microfone").press("Enter");
      assertThat(vozAna.botao("Ligar microfone")).isVisible();
      assertSemViolacoes(tabAna.page(), "voz: painel ativo");
    }

    // Corte cruzado: bloquear conexão encerra a chamada e fecha o transporte na outra ponta.
    conversaAna.botao("Bloquear").click();
    conversaAna.botao("Confirmar bloqueio").click();
    assertThat(listaBia.indisponivel()).isVisible();
    assertThat(vozBia.secaoVoz()).hasCount(0);
    await()
        .atMost(Duration.ofSeconds(5))
        .untilAsserted(() -> assertThat(vozBia.todasConexoesFechadas()).isTrue());
  }

  @Test
  void recusaPermissaoNegadaRecuperavelEAutoplayBloqueado(Participantes participantes) {
    var cenario = conexoes.criar();
    boolean webkit = "webkit".equals(Navegador.NOME);

    TerracoPagina tabAna =
        Contas.comConta(
            participantes.novo(VozPagina.sondas(false, false, !webkit)), cenario.ana(), raiz());
    TerracoPagina tabBia =
        Contas.comConta(participantes.novo(VozPagina.sondas(false, true)), cenario.bia(), raiz());
    participantes.permitirMicrofone(tabBia);

    new ConexoesPagina(tabAna).abrirConversa(raiz(), cenario.conexao());
    new ConexoesPagina(tabBia).abrirConversa(raiz(), cenario.conexao());
    VozPagina vozAna = new VozPagina(tabAna);
    VozPagina vozBia = new VozPagina(tabBia);

    // 1) Recusa limpa devolve estado inicial dos dois lados.
    vozAna.botao("Ligar por voz").click();
    assertThat(vozBia.botao("Recusar")).isVisible();
    vozBia.botao("Recusar").click();
    assertThat(vozAna.botao("Ligar por voz")).isVisible();
    assertThat(vozBia.botao("Ligar por voz")).isVisible();

    // 2) Aceitar + autoplay bloqueado mostra "Ouvir áudio" e clique recupera reprodução.
    vozAna.botao("Ligar por voz").click();
    assertThat(vozBia.botao("Aceitar")).isVisible();
    vozBia.botao("Aceitar").click();
    assertThat(vozBia.botao("Ligar microfone")).isVisible();
    assertThat(vozBia.botao("Ouvir áudio")).isVisible();
    assertSemViolacoes(tabBia.page(), "voz: gesto para ouvir áudio");
    vozBia.botao("Ouvir áudio").click();
    assertThat(vozBia.botao("Ouvir áudio")).hasCount(0);

    // 3) Permissão negada mantém escuta e permite tentar novamente ao liberar (Chromium/Firefox).
    // Sem microfone liberado e sem relay, o WebKit não chega a conectar.
    if (!webkit) {
      vozAna.aguardarTransporte();
      vozAna.botao("Ligar microfone").click();
      assertThat(vozAna.status("O navegador não liberou o microfone. Você continua ouvindo."))
          .isVisible();
      assertThat(vozAna.botao("Ligar microfone")).isVisible();
      assertThat(vozAna.botao("Encerrar")).isVisible();

      participantes.permitirMicrofone(tabAna);
      vozAna.botao("Ligar microfone").click();
      assertThat(vozAna.botao("Desligar microfone")).isVisible();
    }

    vozAna.botao("Encerrar").click();
    assertThat(vozBia.botao("Ligar por voz")).isVisible();
  }
}
