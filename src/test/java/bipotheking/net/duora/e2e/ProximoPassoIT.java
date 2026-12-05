package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(ConexoesDeTeste.class)
class ProximoPassoIT extends ContaE2eBase {
  @Autowired private ConexoesDeTeste conexoes;
  private final List<Executable> saidas = new ArrayList<>();

  @Test
  void agoraNaoSobreviveARecargaSomenteNesteAparelho(Participantes participantes) {
    var c = conexoes.criar();
    var ana =
        new ConversaEstendidaPagina(Contas.comConta(participantes.novo(), c.ana(), raiz()))
            .abrir(raiz(), c.conexao());
    var bia =
        new ConversaEstendidaPagina(Contas.comConta(participantes.novo(), c.bia(), raiz()))
            .abrir(raiz(), c.conexao());
    ana.nucleo().botao("Agora não").click();
    assertThat(ana.nucleo().campo()).isFocused();
    ana.page().reload();
    assertThat(ana.convidar()).hasCount(0);
    assertThat(bia.convidar()).isVisible();
  }

  @AfterEach
  void encerrarSomenteEncontrosProprios() throws Throwable {
    LimpezaDeJornada.executar(saidas);
  }

  @Test
  void conviteRealAceitoPedeAssentoAntesDeAbrirOCenario(Participantes participantes) {
    var c = conexoes.criar();
    var terracoAna = Contas.comConta(participantes.novo(), c.ana(), raiz());
    var terracoBia = Contas.comConta(participantes.novo(), c.bia(), raiz());
    saidas.add(() -> new EncontroDaContaPagina(terracoAna).encerrar(raiz()));
    saidas.add(() -> new EncontroDaContaPagina(terracoBia).encerrar(raiz()));
    var ana = new ConversaEstendidaPagina(terracoAna).abrir(raiz(), c.conexao());
    var bia = new ConversaEstendidaPagina(terracoBia).abrir(raiz(), c.conexao());
    List<String> pedidos = new ArrayList<>();
    bia.page()
        .onRequest(p -> {
          String path = URI.create(p.url()).getPath();
          if (p.method().equals("POST")) pedidos.add(path);
        });

    ana.convidar().click();
    assertThat(ana.nucleo().mensagens()).containsText("Convite enviado.");
    bia.entrarNoConvite().click();
    assertThat(bia.page()).hasURL(raiz() + "encontro");
    assertThat(terracoBia.itemDoInventario(TerracoPagina.Peca.BANCO)).isVisible();
    String aceitar =
        pedidos.stream()
            .filter(p -> p.matches("/api/conexoes/[^/]+/convites/[^/]+/aceitar"))
            .findFirst()
            .orElseThrow();
    String assento =
        pedidos.stream()
            .filter(p -> p.matches("/api/encontros/[^/]+/assento"))
            .findFirst()
            .orElseThrow();
    assertThat(pedidos.indexOf(aceitar)).isLessThan(pedidos.indexOf(assento));
    assertThat(bia.page().url()).doesNotContain("convite=", "token=", "#");
  }

  @Test
  void respostaPerdidaDepoisDoCommitReutilizaIntencaoSemDuplicarConvite(
      Participantes participantes) {
    var c = conexoes.criar();
    var terraco = Contas.comConta(participantes.novo(), c.ana(), raiz());
    saidas.add(() -> new EncontroDaContaPagina(terraco).encerrar(raiz()));
    var ana = new ConversaEstendidaPagina(terraco).abrir(raiz(), c.conexao());
    AtomicBoolean perderUmaResposta = new AtomicBoolean(true);
    List<String> chaves = new ArrayList<>();
    ana.page()
        .route(
            "**/api/conexoes/" + c.conexao() + "/convites",
            rota -> {
              if (!rota.request().method().equals("POST")) {
                rota.fallback();
                return;
              }
              chaves.add(rota.request().headers().get("idempotency-key"));
              if (perderUmaResposta.getAndSet(false)) {
                var resposta = rota.fetch();
                try {
                  assertThat(resposta.status()).isEqualTo(201);
                } finally {
                  resposta.dispose();
                }
                rota.abort();
              } else rota.resume();
            });
    ana.convidar().click();
    assertThat(
            ana.page()
                .getByRole(com.microsoft.playwright.options.AriaRole.ALERT)
                .filter(
                    new com.microsoft.playwright.Locator.FilterOptions()
                        .setHasText("Não foi possível")))
        .isVisible();
    ana.convidar().click();
    assertThat(ana.nucleo().mensagens()).containsText("Convite enviado.");
    assertThat(ana.nucleo().mensagens().getByText("Convite enviado.")).hasCount(1);
    assertThat(chaves).hasSize(2);
    assertThat(chaves.get(0)).isNotBlank().isEqualTo(chaves.get(1));
  }
}
