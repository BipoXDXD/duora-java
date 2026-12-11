package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.voz.ConfiguracaoTurn;
import bipotheking.net.duora.voz.CoturnRestAdapter;
import bipotheking.net.duora.voz.CredenciaisTurn;
import bipotheking.net.duora.voz.IceServers;
import java.util.Objects;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** Escolhe quem emite as credenciais TURN pelo {@code duora.turn.provedor}. */
@Configuration(proxyBeanMethods = false)
class TurnConfig {

  @Bean
  CredenciaisTurn credenciaisTurn(
      ConfiguracaoTurn configuracao, ObjectProvider<RestClient.Builder> builder) {
    return switch (configuracao.provedor()) {
      case NENHUM -> (_, _, _) -> IceServers.SEM_SERVIDORES;
      case COTURN -> new CoturnRestAdapter(configuracao);
      case CLOUDFLARE ->
          CredenciaisCloudflare.comTimeouts(
              builder.getObject(), Objects.requireNonNull(configuracao.cloudflare()));
    };
  }
}
