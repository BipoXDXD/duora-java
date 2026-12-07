package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Cenarios.ANA;
import static bipotheking.net.duora.e2e.Cenarios.BRUNO;
import static bipotheking.net.duora.e2e.Cenarios.entrarEmPar;
import static bipotheking.net.duora.e2e.Cenarios.raiz;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.CADEIRA;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C1;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.TELESCOPIO;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.RequestOptions;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Carregamento do motor 3D sob demanda: chunk {@code motor-3d-*.js}, canvas pronto com {@code
 * devicePixelRatio <= 2}, modelos {@code .glb} (HTTP 200) e miniaturas WebP estáticas no {@code
 * terraco} e na {@code praia}, sem nenhum pedido de sprites 2D legados ({@code -900/-1800/-2700}).
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(NavegadorExtension.class)
class ImagensIT {

  private static final double ESPERA_MS = 15_000;
  private static final Pattern CHUNK_MOTOR_3D = Pattern.compile(".*/app/motor-3d-[^/]+\\.js$");
  private static final Pattern SPRITE_2D_LEGADO = Pattern.compile(".*-(?:900|1800|2700)\\.webp$");

  @Value("${local.server.port}")
  private int porta;

  @Test
  void terracoCarregaMotor3DLazyEDprLimitadoA2(Participantes participantes) {
    TerracoPagina ana = participantes.novo(tela(390, 844, 3));
    List<String> pedidos = new CopyOnWriteArrayList<>();
    ana.page().onRequest(pedido -> pedidos.add(pedido.url()));

    ana.abrir(raiz(porta));
    esperarCenaPronta(ana.page());

    assertTrue(
        pedidos.stream().anyMatch(url -> CHUNK_MOTOR_3D.matcher(url).matches()),
        "chunk motor-3d-*.js não foi carregado sob demanda: " + pedidos);
    assertEquals(
        List.of(),
        pedidos.stream().filter(url -> SPRITE_2D_LEGADO.matcher(url).matches()).toList(),
        "sprites 2D legados não devem ser baixados");
    assertDprLimitado(ana.page());
  }

  @Test
  void colocacaoNoTerracoBaixaGlbEUsoDeMiniaturaSemSprites2D(Participantes participantes) {
    TerracoPagina ana = participantes.novo(tela(1440, 900, 2));
    List<String> pedidos = new CopyOnWriteArrayList<>();
    List<Integer> statusGlb = new CopyOnWriteArrayList<>();
    ana.page().onRequest(pedido -> pedidos.add(pedido.url()));
    ana.page()
        .onResponse(resposta -> {
          if (resposta.url().endsWith("/assets/cenarios/terraco/modelos/telescopio.glb")) {
            statusGlb.add(resposta.status());
          }
        });
    entrarEmPar(ana, participantes.novo(), raiz(porta));
    esperarCenaPronta(ana.page());

    ana.colocar(TELESCOPIO, C1, ANA);

    assertThat(ana.pecaNoTerraco(TELESCOPIO, ANA, C1)).isVisible();
    ana.page()
        .waitForCondition(
            () -> !statusGlb.isEmpty(), new Page.WaitForConditionOptions().setTimeout(ESPERA_MS));
    assertTrue(statusGlb.contains(200), "telescopio.glb deve responder HTTP 200: " + statusGlb);
    esperarMiniatura(
        ana.page(), "telescopio", "/assets/cenarios/terraco/miniaturas/telescopio.webp");
    assertEquals(
        List.of(),
        pedidos.stream().filter(url -> SPRITE_2D_LEGADO.matcher(url).matches()).toList(),
        "sprites 2D legados não devem ser baixados");
  }

  @Test
  void praiaCarregaCena3DMotorLazyEModeloGlb(Participantes participantes) {
    TerracoPagina ana = participantes.novo(tela(390, 844, 3));
    TerracoPagina bruno = participantes.novo();
    List<String> pedidos = new CopyOnWriteArrayList<>();
    List<Integer> statusGlb = new CopyOnWriteArrayList<>();
    List<Integer> statusCena3d = new CopyOnWriteArrayList<>();
    ana.page().onRequest(pedido -> pedidos.add(pedido.url()));
    ana.page()
        .onResponse(resposta -> {
          String path = URI.create(resposta.url()).getPath();
          if ("/assets/cenarios/praia/cena/cena3d.json".equals(path)) {
            statusCena3d.add(resposta.status());
          } else if ("/assets/cenarios/praia/modelos/cadeira.glb".equals(path)) {
            statusGlb.add(resposta.status());
          }
        });

    APIResponse criada =
        ana.page()
            .context()
            .request()
            .post(
                raiz(porta) + "api/salas",
                RequestOptions.create()
                    .setHeader("X-Duora", "1")
                    .setData(Map.of("apelido", ANA, "cenario", "praia")));
    assertEquals(201, criada.status());
    criada.dispose();

    ana.abrir(raiz(porta) + "?cenario=praia");
    esperarCenaPronta(ana.page());
    assertDprLimitado(ana.page());
    assertTrue(statusCena3d.contains(200), "praia/cena/cena3d.json deve responder 200");
    assertTrue(
        pedidos.stream().anyMatch(url -> CHUNK_MOTOR_3D.matcher(url).matches()),
        "chunk motor-3d-*.js não foi carregado em ?cenario=praia");

    String convite = ana.linkDoConvite();
    bruno.abrir(convite).entrarNoTerraco(BRUNO);
    PraiaPagina praiaAna = PraiaPagina.de(ana);
    assertThat(praiaAna.itemDoInventario(CADEIRA)).isVisible();

    praiaAna.colocar(CADEIRA, C1, ANA);

    ana.page()
        .waitForCondition(
            () -> !statusGlb.isEmpty(), new Page.WaitForConditionOptions().setTimeout(ESPERA_MS));
    assertTrue(statusGlb.contains(200), "cadeira.glb deve responder HTTP 200: " + statusGlb);
    esperarMiniatura(ana.page(), "cadeira", "/assets/cenarios/praia/miniaturas/cadeira.webp");
    assertEquals(
        List.of(),
        pedidos.stream().filter(url -> SPRITE_2D_LEGADO.matcher(url).matches()).toList(),
        "sprites 2D legados não devem ser baixados na praia");
  }

  private static Browser.NewContextOptions tela(int largura, int altura, double densidade) {
    return new Browser.NewContextOptions()
        .setViewportSize(largura, altura)
        .setDeviceScaleFactor(densidade);
  }

  private static void esperarCenaPronta(Page page) {
    assertThat(page.locator("#palco"))
        .hasAttribute(
            "data-cena-pronta",
            "true",
            new com.microsoft.playwright.assertions.LocatorAssertions.HasAttributeOptions()
                .setTimeout(ESPERA_MS));
    assertThat(page.locator(".canvas-3d")).isVisible();
  }

  private static void assertDprLimitado(Page page) {
    Number razao =
        (Number)
            page.evaluate(
                """
                () => {
                  const canvas = document.querySelector(".canvas-3d");
                  if (!canvas || canvas.clientWidth <= 0 || canvas.clientHeight <= 0) {
                    return -1;
                  }
                  return canvas.width / canvas.clientWidth;
                }
                """);
    assertTrue(
        razao.doubleValue() > 0 && razao.doubleValue() <= 2.05,
        "buffer do canvas deve limitar DPR a <= 2, mas ficou em " + razao);
  }

  private static void esperarMiniatura(Page page, String peca, String sufixo) {
    page.waitForFunction(
        """
        ([peca, sufixo]) => {
          const img = document.querySelector(`.item[data-peca="${peca}"] .miniatura`);
          return img !== null && img.complete && img.naturalWidth > 0 && img.currentSrc.endsWith(sufixo);
        }
        """,
        List.of(peca, sufixo),
        new Page.WaitForFunctionOptions().setTimeout(ESPERA_MS));
  }
}
