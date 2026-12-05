package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import bipotheking.net.duora.chat.ImagensDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.GuardaAntesDeRevogarSessoes;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.conta.SuspensaoDeContas;
import bipotheking.net.duora.conta.dominio.RepositorioDeSessoes;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.moderacao.ContextoResolvido;
import bipotheking.net.duora.moderacao.EfeitoDaDenunciaRegistrada;
import bipotheking.net.duora.moderacao.EvidenciasDeMensagemConexao;
import bipotheking.net.duora.moderacao.ResolvedorDeContexto;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDenuncias;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.LimiteDeTaxa;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.UnsatisfiedDependencyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionTemplate;

/** Provas de fiação única da SPI de revogação/denúncia em contexto mínimo e no contexto real. */
class ConfiguracaoDeRevogacaoDeVozTest extends BancoDeTeste {

  @Autowired private ApplicationContext contextoReal;

  @Test
  void contextoMinimoExigeProvedorUnicoDeGuardaAntesDeRevogarSessoes() {
    new ApplicationContextRunner()
        .withUserConfiguration(ContextosMinimos.BaseDeSessoesMinima.class)
        .run(ctx -> {
          assertThat(ctx).hasFailed();
          assertThat(ctx.getStartupFailure()).isInstanceOf(UnsatisfiedDependencyException.class);
        });

    new ApplicationContextRunner()
        .withUserConfiguration(
            ContextosMinimos.BaseDeSessoesMinima.class, ContextosMinimos.ProvedorDuplicado.class)
        .run(ctx -> {
          assertThat(ctx).hasFailed();
          assertThat(ctx.getStartupFailure()).isInstanceOf(UnsatisfiedDependencyException.class);
        });

    new ApplicationContextRunner()
        .withUserConfiguration(
            ContextosMinimos.BaseDeSessoesMinima.class, ContextosMinimos.ProvedorUnico.class)
        .run(ctx -> {
          assertThat(ctx).hasNotFailed();
          assertThat(ctx).hasSingleBean(GuardaAntesDeRevogarSessoes.class);
          assertThat(ctx).hasSingleBean(Sessoes.class);
        });
  }

  @Test
  void denunciasExigeExatamenteUmEfeitoPorContexto() throws Exception {
    var ctor =
        Class.forName("bipotheking.net.duora.moderacao.Denuncias").getDeclaredConstructors()[0];
    ctor.setAccessible(true);

    // Sem efeito -> falha na criação do bean.
    assertThatThrownBy(() ->
            ctor.newInstance(
                mock(RepositorioDeDenuncias.class),
                List.<ResolvedorDeContexto>of(),
                mock(VetosDePar.class),
                mock(ImagensDoEncontro.class),
                mock(SuspensaoDeContas.class),
                mock(ObjectProvider.class),
                mock(Sessoes.class),
                mock(LimiteDeTaxa.class),
                mock(ApplicationEventPublisher.class),
                mock(GeradorDeIds.class),
                Clock.systemUTC(),
                mock(TransactionTemplate.class),
                mock(GuardasDeContas.class),
                mock(AberturaDeEncontro.class),
                mock(ObjectProvider.class),
                mock(EvidenciasDeMensagemConexao.class),
                List.<EfeitoDaDenunciaRegistrada>of(),
                mock(CanalDeEventos.class)))
        .hasCauseInstanceOf(IllegalStateException.class);

    // Efeitos duplicados para o mesmo tipo -> falha na criação do bean.
    EfeitoDaDenunciaRegistrada e1 = efeitoPara(TipoDeContextoDenuncia.CONEXAO);
    EfeitoDaDenunciaRegistrada e2 = efeitoPara(TipoDeContextoDenuncia.CONEXAO);
    assertThatThrownBy(() ->
            ctor.newInstance(
                mock(RepositorioDeDenuncias.class),
                List.<ResolvedorDeContexto>of(),
                mock(VetosDePar.class),
                mock(ImagensDoEncontro.class),
                mock(SuspensaoDeContas.class),
                mock(ObjectProvider.class),
                mock(Sessoes.class),
                mock(LimiteDeTaxa.class),
                mock(ApplicationEventPublisher.class),
                mock(GeradorDeIds.class),
                Clock.systemUTC(),
                mock(TransactionTemplate.class),
                mock(GuardasDeContas.class),
                mock(AberturaDeEncontro.class),
                mock(ObjectProvider.class),
                mock(EvidenciasDeMensagemConexao.class),
                List.of(e1, e2),
                mock(CanalDeEventos.class)))
        .hasCauseInstanceOf(IllegalStateException.class);
  }

  @Test
  void contextoRealIncluiExatamenteUmProvedorDeCadaSpiSemCiclos() {
    var guardas = contextoReal.getBeansOfType(GuardaAntesDeRevogarSessoes.class);
    assertThat(guardas).hasSize(1);
    assertThat(AopUtils.getTargetClass(guardas.values().iterator().next()).getName())
        .isEqualTo("bipotheking.net.duora.sala.GuardaDeRevogacaoDeSessoes");

    var efeitos = contextoReal.getBeansOfType(EfeitoDaDenunciaRegistrada.class);
    assertThat(efeitos).hasSize(2);
    Set<TipoDeContextoDenuncia> cobertos = EnumSet.noneOf(TipoDeContextoDenuncia.class);
    for (EfeitoDaDenunciaRegistrada efeito : efeitos.values()) {
      for (TipoDeContextoDenuncia tipo : efeito.tipos()) {
        assertThat(cobertos.add(tipo)).isTrue();
      }
    }
    assertThat(cobertos).containsExactlyInAnyOrder(TipoDeContextoDenuncia.values());

    var autorizadores = contextoReal.getBeansOfType(AutorizacaoDeVoz.class);
    assertThat(autorizadores).hasSize(2);
    assertThat(autorizadores.values().stream().map(AutorizacaoDeVoz::tipo))
        .containsExactlyInAnyOrder(TipoDeContexto.ENCONTRO, TipoDeContexto.CONEXAO);

    assertThat(contextoReal.getBeansOfType(CorteDeVoz.class)).hasSize(1);
    assertThat(contextoReal.getBeansOfType(Chamadas.class)).hasSize(1);
  }

  private static EfeitoDaDenunciaRegistrada efeitoPara(TipoDeContextoDenuncia... tipos) {
    Set<TipoDeContextoDenuncia> conjunto = Set.of(tipos);
    return new EfeitoDaDenunciaRegistrada() {
      @Override
      public Set<TipoDeContextoDenuncia> tipos() {
        return conjunto;
      }

      @Override
      public void preparar() {}

      @Override
      public void aplicar(
          UUID denunciaId,
          ContaId denunciante,
          ContextoResolvido contexto,
          Optional<UUID> conexaoId) {}
    };
  }

  private static final class ContextosMinimos {

    @Configuration(proxyBeanMethods = false)
    static class BaseDeSessoesMinima {
      @Bean
      RepositorioDeSessoes repositorioDeSessoes() {
        return mock(RepositorioDeSessoes.class);
      }

      @Bean
      Clock clock() {
        return Clock.systemUTC();
      }

      @Bean
      GeradorDeIds geradorDeIds() {
        return mock(GeradorDeIds.class);
      }

      @Bean
      RandomGenerator randomGenerator() {
        return RandomGenerator.getDefault();
      }

      @Bean
      TransactionTemplate transactionTemplate() {
        return mock(TransactionTemplate.class);
      }

      @Bean
      Sessoes sessoes(
          RepositorioDeSessoes repositorio,
          Clock relogio,
          GeradorDeIds gerador,
          RandomGenerator aleatorio,
          TransactionTemplate transacao,
          GuardaAntesDeRevogarSessoes guarda)
          throws Exception {
        Object acessos = mock(Class.forName("bipotheking.net.duora.conta.RegistroDeAcessos"));
        var ctor = Sessoes.class.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        return (Sessoes)
            ctor.newInstance(
                repositorio, relogio, gerador, aleatorio, acessos, transacao, List.of(), guarda);
      }
    }

    @Configuration(proxyBeanMethods = false)
    static class ProvedorUnico {
      @Bean
      GuardaAntesDeRevogarSessoes guarda() {
        return conta -> {};
      }
    }

    @Configuration(proxyBeanMethods = false)
    static class ProvedorDuplicado {
      @Bean
      GuardaAntesDeRevogarSessoes guarda1() {
        return conta -> {};
      }

      @Bean
      GuardaAntesDeRevogarSessoes guarda2() {
        return conta -> {};
      }
    }
  }
}
