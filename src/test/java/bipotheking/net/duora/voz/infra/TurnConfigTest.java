package bipotheking.net.duora.voz.infra;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.voz.ConfiguracaoTurn;
import bipotheking.net.duora.voz.CoturnRestAdapter;
import bipotheking.net.duora.voz.CredenciaisTurn;
import bipotheking.net.duora.voz.IceServers;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

class TurnConfigTest {

  private final ApplicationContextRunner contexto =
      new ApplicationContextRunner()
          .withBean(RestClient.Builder.class, RestClient::builder)
          .withUserConfiguration(PropriedadesTurn.class, TurnConfig.class);

  @Test
  void semProvedorNaoHaServidores() {
    contexto.run(c -> {
      IceServers resposta =
          c.getBean(CredenciaisTurn.class)
              .gerar(UUID.randomUUID(), UUID.randomUUID(), Instant.EPOCH);
      assertThat(resposta).isEqualTo(IceServers.SEM_SERVIDORES);
    });
  }

  @Test
  void coturnUsaOAdaptadorLocal() {
    contexto
        .withPropertyValues(
            "duora.turn.provedor=coturn",
            "duora.turn.urls=turn:127.0.0.1:3478",
            "duora.turn.segredo=" + "s".repeat(32))
        .run(c ->
            assertThat(c.getBean(CredenciaisTurn.class)).isInstanceOf(CoturnRestAdapter.class));
  }

  @Test
  void cloudflareUsaOServicoExterno() {
    contexto
        .withPropertyValues(
            "duora.turn.provedor=cloudflare",
            "duora.turn.cloudflare.chave-id=chave",
            "duora.turn.cloudflare.token=token")
        .run(c ->
            assertThat(c.getBean(CredenciaisTurn.class)).isInstanceOf(CredenciaisCloudflare.class));
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(ConfiguracaoTurn.class)
  static class PropriedadesTurn {}
}
