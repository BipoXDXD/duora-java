package bipotheking.net.duora.piloto.infra;

import bipotheking.net.duora.piloto.dominio.LimiaresDoCriterio;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Liga os limiares do critério de sucesso do piloto a partir das propriedades do ambiente. */
@Configuration
class PilotoConfig {

  @Bean
  LimiaresDoCriterio limiaresDoCriterio(
      @Value("${duora.piloto.criterio.semanas:4}") int semanas,
      @Value("${duora.piloto.criterio.encontros-minimos:40}") int encontrosMinimos,
      @Value("${duora.piloto.criterio.respostas-minimas:30}") int respostasMinimas,
      @Value("${duora.piloto.criterio.desejo:0.60}") double desejo,
      @Value("${duora.piloto.criterio.retorno:0.30}") double retorno,
      @Value("${duora.piloto.criterio.denuncias-maximo:0.05}") double denunciasMaximo,
      @Value("${duora.piloto.criterio.sla-minimo:0.90}") double slaMinimo) {
    return new LimiaresDoCriterio(
        semanas, encontrosMinimos, respostasMinimas, desejo, retorno, denunciasMaximo, slaMinimo);
  }
}
