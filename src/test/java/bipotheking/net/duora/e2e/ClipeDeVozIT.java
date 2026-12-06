package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.ComAudioSimulado;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.options.AriaRole;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Fluxo E2E do clipe de denúncia em navegador real: compara consentimento desmarcado (zero upload)
 * contra consentimento marcado (upload 201 + download admin 200 audio/wav + recusa 403/401).
 */
@ComAudioSimulado
@Import(ConexoesDeTeste.class)
class ClipeDeVozIT extends ContaE2eBase {

  private static final Pattern CAMINHO_CLIPE = Pattern.compile("/api/denuncias/([^/]+)/clipe");

  @Autowired private ConexoesDeTeste conexoes;
  @Autowired private ContasDeTeste contas;
  @Autowired private JdbcClient jdbc;

  @DynamicPropertySource
  static void configurarAdmin(DynamicPropertyRegistry registry) {
    registry.add("duora.admin.emails", () -> "admin@duora-teste.com");
    registry.add("duora.admin.sessao-maxima", () -> "PT12H");
  }

  @Test
  void consentimentoDesmarcadoNaoEnviaEMarcadoAutorizaSomenteAdmin(Participantes participantes)
      throws InterruptedException {
    // 1) Consentimento desmarcado -> zero upload /clipe.
    var cenario1 = conexoes.criar();
    TerracoPagina tabAna1 =
        Contas.comConta(participantes.novo(VozPagina.sondas(false, false)), cenario1.ana(), raiz());
    participantes.permitirMicrofone(tabAna1);
    TerracoPagina tabBia1 =
        Contas.comConta(participantes.novo(VozPagina.sondas(false, false)), cenario1.bia(), raiz());
    participantes.permitirMicrofone(tabBia1);

    List<String> uploadsSemConsentimento = new CopyOnWriteArrayList<>();
    tabBia1
        .page()
        .onRequest(req -> {
          String path = URI.create(req.url()).getPath();
          if (path != null && path.endsWith("/clipe")) {
            uploadsSemConsentimento.add(path);
          }
        });

    iniciarConversaComVoz(tabAna1, tabBia1, cenario1.conexao());
    abrirDenuncia(tabBia1.page());
    tabBia1
        .page()
        .getByRole(
            AriaRole.RADIO, new Page.GetByRoleOptions().setName("Assédio ou ofensa").setExact(true))
        .check();
    Locator caixaConsentimento =
        tabBia1
            .page()
            .getByRole(
                AriaRole.CHECKBOX,
                new Page.GetByRoleOptions()
                    .setName("Enviar os últimos 60 segundos do áudio que recebi")
                    .setExact(true));
    if (!"webkit".equals(Navegador.NOME)) {
      await()
          .atMost(Duration.ofSeconds(10))
          .untilAsserted(() -> assertThat(caixaConsentimento).isVisible());
      assertThat(caixaConsentimento).not().isChecked();
    }
    tabBia1
        .page()
        .getByRole(
            AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Enviar denúncia").setExact(true))
        .click();
    assertThat(
            tabBia1
                .page()
                .getByText("Denúncia enviada.", new Page.GetByTextOptions().setExact(true)))
        .isVisible();
    assertThat(uploadsSemConsentimento).isEmpty();
    assertThat(jdbc.sql("select count(*) from clipe_de_voz").query(Long.class).single()).isZero();

    if ("webkit".equals(Navegador.NOME)) {
      return;
    }

    // 2) Consentimento marcado -> POST /api/denuncias/{id}/clipe 201 + GET admin 200 audio/wav.
    var cenario2 = conexoes.criar();
    TerracoPagina tabAna2 =
        Contas.comConta(participantes.novo(VozPagina.sondas(false, false)), cenario2.ana(), raiz());
    participantes.permitirMicrofone(tabAna2);
    TerracoPagina tabBia2 =
        Contas.comConta(participantes.novo(VozPagina.sondas(false, false)), cenario2.bia(), raiz());
    participantes.permitirMicrofone(tabBia2);

    iniciarConversaComVoz(tabAna2, tabBia2, cenario2.conexao());
    abrirDenuncia(tabBia2.page());
    tabBia2
        .page()
        .getByRole(
            AriaRole.RADIO, new Page.GetByRoleOptions().setName("Assédio ou ofensa").setExact(true))
        .check();
    Locator caixa2 =
        tabBia2
            .page()
            .getByRole(
                AriaRole.CHECKBOX,
                new Page.GetByRoleOptions()
                    .setName("Enviar os últimos 60 segundos do áudio que recebi")
                    .setExact(true));
    await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(caixa2).isVisible());
    assertSemViolacoes(tabBia2.page(), "voz: denuncia com consentimento de clipe");
    caixa2.check();
    assertThat(caixa2).isChecked();

    Response respostaClipe =
        tabBia2
            .page()
            .waitForResponse(
                resp -> {
                  String path = URI.create(resp.url()).getPath();
                  return path != null && CAMINHO_CLIPE.matcher(path).matches();
                },
                () ->
                    tabBia2
                        .page()
                        .getByRole(
                            AriaRole.BUTTON,
                            new Page.GetByRoleOptions().setName("Enviar denúncia").setExact(true))
                        .click());
    assertThat(respostaClipe.status()).isEqualTo(201);
    Matcher matcherClipe = CAMINHO_CLIPE.matcher(URI.create(respostaClipe.url()).getPath());
    assertThat(matcherClipe.matches()).isTrue();
    String denunciaId = matcherClipe.group(1);
    assertThat(denunciaId).isNotBlank();

    // Conta comum recebe 403 no download admin; anônimo recebe 401; admin recebe 200 audio/wav.
    APIResponse respostaComum =
        tabBia2
            .page()
            .context()
            .request()
            .get(raiz() + "api/admin/denuncias/" + denunciaId + "/clipe");
    assertThat(respostaComum.status()).isEqualTo(403);
    respostaComum.dispose();

    TerracoPagina anonimo = participantes.novo();
    APIResponse respostaAnonimo =
        anonimo
            .page()
            .context()
            .request()
            .get(raiz() + "api/admin/denuncias/" + denunciaId + "/clipe");
    assertThat(respostaAnonimo.status()).isEqualTo(401);
    respostaAnonimo.dispose();

    ContaDeTeste admin = contas.criarAtiva();
    jdbc.sql("update conta set email = 'admin@duora-teste.com' where id = :id")
        .param("id", admin.id().valor())
        .update();
    TerracoPagina tabAdmin = Contas.comConta(participantes.novo(), admin, raiz());
    APIResponse respostaAdmin =
        tabAdmin
            .page()
            .context()
            .request()
            .get(raiz() + "api/admin/denuncias/" + denunciaId + "/clipe");
    assertThat(respostaAdmin.status()).isEqualTo(200);
    assertThat(respostaAdmin.headers().get(HttpHeaders.CONTENT_TYPE.toLowerCase()))
        .contains("audio/wav");
    assertThat(respostaAdmin.headers().get(HttpHeaders.CACHE_CONTROL.toLowerCase()))
        .contains("no-store");
    assertThat(respostaAdmin.headers().get("x-content-type-options")).isEqualTo("nosniff");
    byte[] wav = respostaAdmin.body();
    assertThat(wav.length).isGreaterThan(44);
    assertThat(new String(wav, 0, 4, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("RIFF");
    respostaAdmin.dispose();
  }

  private void iniciarConversaComVoz(
      TerracoPagina tabAna, TerracoPagina tabBia, java.util.UUID conexao)
      throws InterruptedException {
    new ConexoesPagina(tabAna).abrirConversa(raiz(), conexao);
    new ConexoesPagina(tabBia).abrirConversa(raiz(), conexao);
    VozPagina vozAna = new VozPagina(tabAna);
    VozPagina vozBia = new VozPagina(tabBia);
    vozAna.botao("Ligar por voz").click();
    assertThat(vozBia.botao("Aceitar")).isVisible();
    vozBia.botao("Aceitar").click();
    assertThat(vozAna.botao("Ligar microfone")).isVisible();
    assertThat(vozBia.botao("Ligar microfone")).isVisible();

    if (!"webkit".equals(Navegador.NOME)) {
      vozAna.aguardarTransporte();
      vozAna.botao("Ligar microfone").click();
      assertThat(vozAna.botao("Desligar microfone")).isVisible();
      await()
          .atMost(Duration.ofSeconds(10))
          .pollInterval(Duration.ofMillis(400))
          .untilAsserted(() -> {
            var stats = vozBia.estatisticas(Duration.ofMillis(700));
            assertThat(stats.segunda().totalAudioEnergy()).isGreaterThan(0.0);
          });
      // Aguarda acumular >= 1s no buffer circular do AudioWorklet.
      Thread.sleep(1_300);
    }
  }

  private static void abrirDenuncia(Page page) {
    page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Denunciar").setExact(true))
        .click();
  }
}
