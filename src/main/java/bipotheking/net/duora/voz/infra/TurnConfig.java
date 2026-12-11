package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.voz.CodigoVoz;
import bipotheking.net.duora.voz.ConfiguracaoTurn;
import bipotheking.net.duora.voz.CoturnRestAdapter;
import bipotheking.net.duora.voz.CredenciaisTurn;
import bipotheking.net.duora.voz.IceServers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Escolhe quem emite as credenciais TURN pelo {@code duora.turn.provedor}. */
@Configuration(proxyBeanMethods = false)
class TurnConfig {

  @Bean
  CredenciaisTurn credenciaisTurn(ConfiguracaoTurn configuracao) {
    return switch (configuracao.provedor()) {
      case NENHUM -> (_, _, _) -> IceServers.SEM_SERVIDORES;
      case COTURN -> new CoturnRestAdapter(configuracao);
      case CLOUDFLARE ->
          (_, _, _) -> {
            throw CodigoVoz.VOZ_FORA_DO_AR.erro();
          };
    };
  }
}
