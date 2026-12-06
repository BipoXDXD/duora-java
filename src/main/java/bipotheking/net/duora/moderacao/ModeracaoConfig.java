package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ModeracaoConfig {

  @Bean
  PrazosDeModeracao prazosDeModeracao(
      @Value("${duora.moderacao.sla.p0:PT12H}") Duration p0,
      @Value("${duora.moderacao.sla.p1:PT24H}") Duration p1,
      @Value("${duora.moderacao.sla.p2:PT48H}") Duration p2) {
    return new PrazosDeModeracao(p0, p1, p2);
  }
}
