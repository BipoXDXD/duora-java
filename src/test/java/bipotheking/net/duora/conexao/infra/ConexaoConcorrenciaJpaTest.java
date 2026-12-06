package bipotheking.net.duora.conexao.infra;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ConexaoConcorrenciaJpaTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private RepositorioDeConexoes repositorio;
  @Autowired private EntityManager entidades;
  @Autowired private TransactionTemplate transacao;
  @Autowired private PlatformTransactionManager gerente;

  @Test
  void alteracaoGerenciadaNaoReverteRevogacaoNativa() throws Exception {
    ContaId ana = contas.criarAtiva().id();
    UUID id = inserir(ana, contas.criarAtiva().id());
    CountDownLatch carregou = new CountDownLatch(1);
    CountDownLatch revogou = new CountDownLatch(1);
    AtomicInteger primeiraConexao = new AtomicInteger();
    try (var executor = Executors.newSingleThreadExecutor()) {
      var antiga =
          executor.submit(() -> {
            try {
              transacao.executeWithoutResult(_ -> {
                ConexaoEntity entidade = entidades.find(ConexaoEntity.class, id);
                int pidJpa =
                    ((Number)
                            entidades
                                .createNativeQuery("select pg_backend_pid()")
                                .getSingleResult())
                        .intValue();
                primeiraConexao.set(pidJpa);
                assertThat(jdbc.sql("select pg_backend_pid()").query(Integer.class).single())
                    .isEqualTo(pidJpa);
                carregou.countDown();
                aguardar(revogou);
                ReflectionTestUtils.setField(entidade, "desfeitaEm", INICIO.plusSeconds(60));
                entidades.flush();
              });
              return null;
            } catch (RuntimeException erro) {
              return erro;
            }
          });
      try {
        assertThat(carregou.await(10, TimeUnit.SECONDS)).isTrue();
        transacao.executeWithoutResult(_ -> {
          assertThat(jdbc.sql("select pg_backend_pid()").query(Integer.class).single())
              .isNotEqualTo(primeiraConexao.get());
          assertThat(repositorio.desfazer(id, ana, INICIO)).isTrue();
        });
      } finally {
        revogou.countDown();
      }
      assertThat(antiga.get(10, TimeUnit.SECONDS))
          .isInstanceOfAny(OptimisticLockException.class, OptimisticLockingFailureException.class);
    }
    assertThat(instante(id)).isEqualTo(INICIO);
    assertThat(versao(id)).isEqualTo(1);
    assertThat(repositorio.ativaPorId(id, ana)).isEmpty();
  }

  @Test
  void bulkIncrementaVersao() {
    ContaId ana = contas.criarAtiva().id();
    UUID primeira = inserir(ana, contas.criarAtiva().id());
    UUID segunda = inserir(ana, contas.criarAtiva().id());
    transacao.executeWithoutResult(_ -> {
      assertThat(repositorio.desfazer(primeira, ana, INICIO)).isTrue();
      assertThat(repositorio.desfazerTodasDaConta(ana, INICIO)).isEqualTo(1);
      assertThat(repositorio.desfazerTodasDaConta(ana, INICIO.plusSeconds(1))).isZero();
    });
    assertThat(versao(primeira)).isEqualTo(1);
    assertThat(versao(segunda)).isEqualTo(1);
    assertThat(instante(primeira)).isEqualTo(INICIO);
    assertThat(instante(segunda)).isEqualTo(INICIO);
    assertThat(gerente).isInstanceOf(JpaTransactionManager.class);
  }

  private UUID inserir(ContaId a, ContaId b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a, b);
    jdbc.sql(
            """
            insert into conexao (id, conta_menor, conta_maior, criada_em)
            values (:id, :menor, :maior, :agora)
            """)
        .param("id", id)
        .param("menor", par.menor().valor())
        .param("maior", par.maior().valor())
        .param("agora", java.time.OffsetDateTime.ofInstant(INICIO, java.time.ZoneOffset.UTC))
        .update();
    return id;
  }

  private long versao(UUID id) {
    return jdbc.sql("select versao from conexao where id = :id")
        .param("id", id)
        .query(Long.class)
        .single();
  }

  private Instant instante(UUID id) {
    return jdbc.sql("select desfeita_em from conexao where id = :id")
        .param("id", id)
        .query(java.time.OffsetDateTime.class)
        .single()
        .toInstant();
  }

  private static void aguardar(CountDownLatch barreira) {
    try {
      assertThat(barreira.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException erro) {
      Thread.currentThread().interrupt();
      throw new AssertionError(erro);
    }
  }
}
