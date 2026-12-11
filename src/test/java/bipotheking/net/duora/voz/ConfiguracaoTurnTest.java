package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.voz.ConfiguracaoTurn.Cloudflare;
import bipotheking.net.duora.voz.ConfiguracaoTurn.Provedor;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class ConfiguracaoTurnTest {

  private static final String URL = "turn:127.0.0.1:3478?transport=udp";
  private static final String SEGREDO = "segredo-CANARY-com-mais-de-32-caracteres";
  private static final String CHAVE_ID = "chave-id-CANARY";
  private static final String TOKEN = "token-CANARY";

  @Test
  void semPropriedadesNaoHaProvedorNemExigenciaDeRelay() {
    contexto()
        .run(c -> {
          ConfiguracaoTurn configuracao = c.getBean(ConfiguracaoTurn.class);
          assertThat(configuracao.provedor()).isEqualTo(Provedor.NENHUM);
          assertThat(configuracao.somenteRelay()).isFalse();
        });
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {" ", "curto-CANARY-com-31-caracteres-"})
  void coturnSemSegredoDe32CaracteresNaoSobe(@Nullable String segredo) {
    ApplicationContextRunner runner =
        contexto().withPropertyValues("duora.turn.provedor=coturn", "duora.turn.urls=" + URL);

    exigirFalha(
        segredo == null ? runner : runner.withPropertyValues("duora.turn.segredo=" + segredo),
        "duora.turn.segredo");
  }

  @Test
  void coturnSemUrlNaoSobe() {
    exigirFalha(
        contexto()
            .withPropertyValues("duora.turn.provedor=coturn", "duora.turn.segredo=" + SEGREDO),
        "duora.turn.urls");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", " ", "com-CANARY espaco", "com-CANARY\nquebra"})
  void cloudflareSemChaveOuTokenNaoSobe(@Nullable String invalido) {
    exigirFalha(cloudflare(invalido, TOKEN), "duora.turn.cloudflare.chave-id");
    exigirFalha(cloudflare(CHAVE_ID, invalido), "duora.turn.cloudflare.token");
  }

  @Test
  void cloudflareComChaveETokenSobe() {
    cloudflare(CHAVE_ID, TOKEN)
        .run(c ->
            assertThat(c.getBean(ConfiguracaoTurn.class).cloudflare())
                .isEqualTo(new Cloudflare(CHAVE_ID, TOKEN)));
  }

  @Test
  void diagnosticoNaoMostraSegredoNemToken() {
    Cloudflare cloudflare = new Cloudflare(CHAVE_ID, TOKEN);
    ConfiguracaoTurn configuracao =
        new ConfiguracaoTurn(Provedor.CLOUDFLARE, true, List.of(URL), SEGREDO, cloudflare);

    assertThat(configuracao.toString()).contains("CLOUDFLARE").doesNotContain("CANARY");
    assertThat(cloudflare.toString()).doesNotContain("CANARY");
  }

  @ParameterizedTest
  @CsvSource({
    "NENHUM, false, true",
    "COTURN, false, true",
    "CLOUDFLARE, false, true",
    "NENHUM, true, false",
    "COTURN, true, true",
    "CLOUDFLARE, true, true"
  })
  void vozDisponivelSoSemExigirRelayOuComProvedor(
      Provedor provedor, boolean somenteRelay, boolean disponivel) {
    ConfiguracaoTurn configuracao =
        new ConfiguracaoTurn(
            provedor, somenteRelay, List.of(URL), SEGREDO, new Cloudflare(CHAVE_ID, TOKEN));

    assertThat(configuracao.vozDisponivel()).isEqualTo(disponivel);
  }

  private static ApplicationContextRunner cloudflare(
      @Nullable String chaveId, @Nullable String token) {
    ApplicationContextRunner runner =
        contexto().withPropertyValues("duora.turn.provedor=cloudflare");
    if (chaveId != null) {
      runner = runner.withPropertyValues("duora.turn.cloudflare.chave-id=" + chaveId);
    }
    if (token != null) {
      runner = runner.withPropertyValues("duora.turn.cloudflare.token=" + token);
    }
    return runner;
  }

  private static void exigirFalha(ApplicationContextRunner runner, String propriedade) {
    runner.run(c -> {
      assertThat(c).hasFailed();
      assertThat(c.getStartupFailure())
          .rootCause()
          .hasMessageContaining(propriedade)
          .hasMessageNotContaining("CANARY");
    });
  }

  private static ApplicationContextRunner contexto() {
    return new ApplicationContextRunner().withUserConfiguration(PropriedadesTurn.class);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(ConfiguracaoTurn.class)
  static class PropriedadesTurn {}
}
