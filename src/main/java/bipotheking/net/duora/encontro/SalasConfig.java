package bipotheking.net.duora.encontro;

import bipotheking.net.duora.sala.ConfigDoPareamento;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class SalasConfig {

  @Bean
  TempoDasSalas tempoDasSalas(RepositorioDeSalas repositorio) {
    return repositorio::agora;
  }

  @Bean
  LimitesSala limitesSala(ConfigDoPareamento pareamento) {
    LimitesSala padrao = LimitesSala.PADRAO;
    return new LimitesSala(
        padrao.maximoSalas(),
        padrao.maximoTotal(),
        padrao.inatividade(),
        padrao.lapide(),
        padrao.presenca(),
        pareamento.prazoParaEntrar());
  }

  @Bean
  LimitesDoEncontro limitesDoEncontro() {
    return LimitesDoEncontro.PADRAO;
  }
}
