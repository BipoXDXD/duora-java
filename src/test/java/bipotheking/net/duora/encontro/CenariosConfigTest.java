package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.game.Decisao;
import bipotheking.net.duora.game.DefinicaoDeAbertura;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Fase;
import bipotheking.net.duora.game.Regras;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class CenariosConfigTest {

  private final ApplicationContextRunner contexto =
      new ApplicationContextRunner().withUserConfiguration(CenariosConfig.class);

  @Test
  void maximoDaAberturaVemDaPropriedade() {
    contexto
        .withPropertyValues("duora.cenarios.abertura.maximo=PT3S")
        .run(ctx -> {
          assertThat(
                  ctx.getBean("terraco", Cenario.class).abertura().map(DefinicaoDeAbertura::maximo))
              .contains(Duration.ofSeconds(3));
          assertThat(
                  ctx.getBean("praia", Cenario.class).abertura().map(DefinicaoDeAbertura::maximo))
              .contains(Duration.ofSeconds(3));
        });
  }

  @Test
  void praiaETerracoObedecemMaximoZeroDaAbertura() {
    contexto
        .withPropertyValues("duora.cenarios.abertura.maximo=PT0S")
        .run(ctx -> {
          Cenario praia = ctx.getBean("praia", Cenario.class);
          Cenario terraco = ctx.getBean("terraco", Cenario.class);
          assertThat(praia.abertura().map(DefinicaoDeAbertura::maximo)).contains(Duration.ZERO);
          assertThat(terraco.abertura().map(DefinicaoDeAbertura::maximo)).contains(Duration.ZERO);

          Estado entrado =
              ((Decisao.Aceita) Regras.parceiroEntrou(praia, Estado.inicial(), Instant.EPOCH))
                  .estado();
          Estado avancado = Regras.avancarAbertura(praia, entrado, Instant.EPOCH);
          assertThat(((Fase.Montando) avancado.fase()).aberturaAtiva()).isFalse();
        });
  }

  @Test
  void catalogoMantemTerracoEPraiaSorteaveisNaOrdemConfigurada() {
    contexto
        .withPropertyValues("duora.cenarios.sorteaveis=terraco,praia")
        .run(ctx -> {
          CatalogoDeCenarios catalogo = ctx.getBean(CatalogoDeCenarios.class);
          assertThat(catalogo.todos()).extracting(Cenario::id).containsExactly("terraco", "praia");
          assertThat(catalogo.sorteaveis())
              .extracting(Cenario::id)
              .containsExactly("terraco", "praia");
        });
  }

  @Test
  void semAPropriedadeOsCenariosFicamComOMaximoPadrao() {
    contexto.run(ctx -> {
      assertThat(ctx.getBean("terraco", Cenario.class).abertura().map(DefinicaoDeAbertura::maximo))
          .contains(Duration.ofSeconds(90));
      assertThat(ctx.getBean("praia", Cenario.class).abertura().map(DefinicaoDeAbertura::maximo))
          .contains(Duration.ofSeconds(90));
    });
  }
}
