package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.voz.dominio.RegrasDeChamada;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionTemplate;

/** Configuração JPA e políticas de retenção do módulo {@code voz}. */
@Configuration(proxyBeanMethods = false)
@EntityScan(basePackageClasses = ChamadaEntity.class)
class VozJpaConfig {

  @Bean
  PoliticaDeRetencao retencaoDeChamadasDeVoz(
      RepositorioDeChamadasJpa repositorio, HoraDaVozPostgres hora, TransactionTemplate transacao) {
    return new PoliticaDeRetencao() {
      @Override
      public String nome() {
        return "chamadas-de-voz";
      }

      @Override
      public Duration prazo() {
        return RegrasDeChamada.RETENCAO_TERMINAL;
      }

      @Override
      public int expirar(Instant limite) {
        return Lotes.apagarAteAcabar(() ->
            Objects.requireNonNull(transacao.execute(_ -> repositorio.apagarTerminais(limite))));
      }

      @Override
      public long tamanho() {
        return repositorio.contarTerminais(hora.agora().minus(prazo()));
      }
    };
  }

  @Bean
  PoliticaDeRetencao retencaoDeCotasDeVoz(
      CotasDeVozJpa cotas, HoraDaVozPostgres hora, TransactionTemplate transacao) {
    return new PoliticaDeRetencao() {
      @Override
      public String nome() {
        return "cotas-de-voz";
      }

      @Override
      public Duration prazo() {
        return RegrasDeChamada.RETENCAO_COTAS;
      }

      @Override
      public int expirar(Instant limite) {
        return Lotes.apagarAteAcabar(
            () -> Objects.requireNonNull(transacao.execute(_ -> cotas.apagarAntigos(limite))));
      }

      @Override
      public long tamanho() {
        return cotas.contarAntigos(hora.agora().minus(prazo()));
      }
    };
  }
}
