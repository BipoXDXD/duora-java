package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Cenarios.comporTerraco;
import static bipotheking.net.duora.e2e.Cenarios.entrarEmPar;
import static bipotheking.net.duora.e2e.Cenarios.raiz;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Sem WebGL2/WebGL, o palco ativa o poster estático ({@code poster-crepusculo.webp} → {@code
 * poster-noite.webp}), envia telemetria {@code fallback} para {@code /api/metricas/cena} e mantém a
 * partida 100% jogável via overlay DOM sem erros de console nem de CSP.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(NavegadorExtension.class)
class FallbackWebglIT {

  private static final String DESABILITAR_WEBGL =
      """
      (() => {
        const original = HTMLCanvasElement.prototype.getContext;
        HTMLCanvasElement.prototype.getContext = function (tipo, ...resto) {
          if (tipo === "webgl" || tipo === "webgl2" || tipo === "experimental-webgl") {
            return null;
          }
          return original.apply(this, [tipo, ...resto]);
        };
      })();
      """;

  @Value("${local.server.port}")
  private int porta;

  @Test
  void partidaJogavelViaPosterETelemetriaSemErrosQuandoWebglIndisponivel(
      Participantes participantes) {
    List<String> errosConsole = new CopyOnWriteArrayList<>();
    List<String> errosPagina = new CopyOnWriteArrayList<>();
    List<String> metricasEnviadas = new CopyOnWriteArrayList<>();
    List<Integer> statusMetricas = new CopyOnWriteArrayList<>();

    Consumer<Page> preparar =
        page -> {
          page.addInitScript(DESABILITAR_WEBGL);
          page.onConsoleMessage(msg -> {
            if ("error".equals(msg.type())) {
              errosConsole.add(msg.text());
            }
          });
          page.onPageError(errosPagina::add);
          page.onRequest(req -> {
            String path = URI.create(req.url()).getPath();
            if ("POST".equals(req.method()) && "/api/metricas/cena".equals(path)) {
              metricasEnviadas.add(req.postData());
            }
          });
          page.onResponse(resp -> {
            String path = URI.create(resp.url()).getPath();
            if ("/api/metricas/cena".equals(path)) {
              statusMetricas.add(resp.status());
            }
          });
        };

    TerracoPagina ana = participantes.novo(preparar);
    TerracoPagina bruno = participantes.novo(page -> page.addInitScript(DESABILITAR_WEBGL));

    entrarEmPar(ana, bruno, raiz(porta));

    Locator palco = ana.page().locator("#palco");
    assertThat(palco).hasAttribute("data-modo-cena", "fallback");
    assertThat(palco).hasAttribute("data-cena-pronta", "true");

    Locator poster = ana.page().locator(".poster-fallback");
    assertThat(poster).isVisible();
    esperarPoster(ana.page(), "/assets/cenarios/terraco/posters/poster-crepusculo.webp");

    ana.page().waitForCondition(() -> !statusMetricas.isEmpty());
    assertTrue(statusMetricas.contains(204), "telemetria deve retornar 204: " + statusMetricas);
    assertTrue(
        metricasEnviadas.stream()
            .anyMatch(corpo ->
                corpo != null
                    && corpo.contains("\"cenario\":\"terraco\"")
                    && corpo.contains("\"evento\":\"fallback\"")),
        "esperada telemetria fallback para terraco, veio: " + metricasEnviadas);

    // Partida completa jogável via overlay DOM
    comporTerraco(ana, bruno);
    ana.confirmar();
    bruno.botaoPronto().click();

    assertThat(ana.app()).hasAttribute("data-momento", "noite");
    assertThat(ana.tituloDoResultado()).hasText("Uma noite de manta e lanterna");
    assertThat(poster).isVisible();
    esperarPoster(ana.page(), "/assets/cenarios/terraco/posters/poster-noite.webp");

    ana.sairDoTerraco();
    assertThat(bruno.tituloEncerrado()).isVisible();

    assertEquals(List.of(), errosConsole, "nenhum erro de console ou CSP esperado");
    assertEquals(List.of(), errosPagina, "nenhum erro não tratado de página esperado");
  }

  private static void esperarPoster(Page page, String sufixo) {
    page.waitForFunction(
        """
        (sufixo) => {
          const img = document.querySelector(".poster-fallback");
          return img !== null && img.complete && img.naturalWidth > 0 && img.currentSrc.endsWith(sufixo);
        }
        """,
        sufixo);
  }
}
