package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.voz.ConfiguracaoTurn;
import bipotheking.net.duora.voz.ConfiguracaoTurn.Cloudflare;
import bipotheking.net.duora.voz.ConfiguracaoTurn.Provedor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.boot.test.util.TestPropertyValues.Type;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Lê o {@code application-prod.properties} empacotado, sem subir a aplicação. */
class ConfiguracaoDeProdTest {

  private static final String SEGREDOS_MONTADOS = "/run/segredos/";

  private static final Pattern MARCADOR = Pattern.compile("\\$\\{([^}]*)}");

  @TempDir private Path temporarios;

  @Test
  void segredosSemPadrao() throws IOException {
    List<String> marcadores =
        carregar().values().stream()
            .map(String::valueOf)
            .flatMap(valor -> MARCADOR.matcher(valor).results())
            .map(MatchResult::group)
            .toList();

    assertThat(marcadores).isNotEmpty().noneMatch(marcador -> marcador.contains(":"));
  }

  @Test
  void composeDesligado() throws IOException {
    assertThat(carregar().getProperty("spring.docker.compose.enabled")).isEqualTo("false");
  }

  @Test
  void logEmEcs() throws IOException {
    assertThat(carregar().getProperty("logging.structured.format.console")).isEqualTo("ecs");
  }

  @Test
  void emailPeloResendComAChaveDoAmbiente() throws IOException {
    Properties prod = carregar();

    assertThat(prod.getProperty("duora.email.provedor")).isEqualTo("resend");
    assertThat(prod.getProperty("duora.email.resend.chave")).isEqualTo("${RESEND_API_KEY}");
  }

  @Test
  void producaoExigeRelay() throws IOException {
    assertThat(carregar().getProperty("duora.turn.somente-relay")).isEqualTo("true");
  }

  @Test
  void segredosMontadosVencemOAmbiente() throws IOException {
    Path segredos = Files.createDirectory(temporarios.resolve("segredos"));
    Files.writeString(segredos.resolve("duora.turnstile.chave-do-site"), "site-do-arquivo\n");
    Files.writeString(segredos.resolve("duora.turnstile.segredo"), "segredo-do-arquivo\n");
    Files.writeString(segredos.resolve("duora.turn.provedor"), "cloudflare\n");
    Files.writeString(segredos.resolve("duora.turn.cloudflare.chave-id"), "chave-do-arquivo\n");
    Files.writeString(segredos.resolve("duora.turn.cloudflare.token"), "token-do-arquivo\n");

    producaoCom(segredos)
        .run(contexto -> {
          Environment ambiente = contexto.getEnvironment();
          assertThat(ambiente.getProperty("duora.turnstile.chave-do-site"))
              .isEqualTo("site-do-arquivo");
          assertThat(ambiente.getProperty("duora.turnstile.segredo"))
              .isEqualTo("segredo-do-arquivo");
          ConfiguracaoTurn turn = contexto.getBean(ConfiguracaoTurn.class);
          assertThat(turn.provedor()).isEqualTo(Provedor.CLOUDFLARE);
          assertThat(turn.cloudflare())
              .isEqualTo(new Cloudflare("chave-do-arquivo", "token-do-arquivo"));
          assertThat(turn.somenteRelay()).isTrue();
        });
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void semSegredosMontadosValeOAmbienteEAVozFicaForaDoAr(boolean diretorioExiste)
      throws IOException {
    Path segredos = temporarios.resolve("segredos");
    if (diretorioExiste) {
      Files.createDirectory(segredos);
    }

    producaoCom(segredos)
        .run(contexto -> {
          Environment ambiente = contexto.getEnvironment();
          assertThat(ambiente.getProperty("duora.turnstile.chave-do-site"))
              .isEqualTo("site-do-ambiente");
          assertThat(ambiente.getProperty("duora.turnstile.segredo"))
              .isEqualTo("segredo-do-ambiente");
          ConfiguracaoTurn turn = contexto.getBean(ConfiguracaoTurn.class);
          assertThat(turn.provedor()).isEqualTo(Provedor.NENHUM);
          assertThat(turn.vozDisponivel()).isFalse();
        });
  }

  /**
   * Carrega os dois arquivos empacotados com o perfil {@code prod}, trocando só o diretório montado
   * do contêiner, que a máquina de teste não pode criar, por um temporário.
   */
  private ApplicationContextRunner producaoCom(Path segredos) throws IOException {
    Path configuracao = Files.createDirectory(temporarios.resolve("configuracao"));
    String prod = ler("/application-prod.properties");
    assertThat(prod).contains(SEGREDOS_MONTADOS);
    Files.writeString(
        configuracao.resolve("application-prod.properties"),
        prod.replace(SEGREDOS_MONTADOS, segredos + "/"));
    Files.writeString(
        configuracao.resolve("application.properties"), ler("/application.properties"));

    return new ApplicationContextRunner()
        .withInitializer(contexto ->
            TestPropertyValues.of(
                    "TURNSTILE_SITE_KEY=site-do-ambiente",
                    "TURNSTILE_SECRET=segredo-do-ambiente",
                    "DUORA_TURN_SEGREDOS_DIR=" + temporarios.resolve("sem-segredos-locais") + "/")
                .applyTo(contexto.getEnvironment(), Type.SYSTEM_ENVIRONMENT))
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withPropertyValues(
            "spring.config.location=" + configuracao.toUri(), "spring.profiles.active=prod")
        .withUserConfiguration(PropriedadesTurn.class);
  }

  private static String ler(String recurso) throws IOException {
    try (InputStream entrada = ConfiguracaoDeProdTest.class.getResourceAsStream(recurso)) {
      assertThat(entrada).as(recurso + " no classpath").isNotNull();
      return new String(entrada.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static Properties carregar() throws IOException {
    try (InputStream entrada =
        ConfiguracaoDeProdTest.class.getResourceAsStream("/application-prod.properties")) {
      assertThat(entrada).as("application-prod.properties no classpath").isNotNull();
      Properties propriedades = new Properties();
      propriedades.load(entrada);
      return propriedades;
    }
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(ConfiguracaoTurn.class)
  static class PropriedadesTurn {}
}
