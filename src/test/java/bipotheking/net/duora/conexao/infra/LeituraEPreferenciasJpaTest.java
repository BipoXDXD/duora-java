package bipotheking.net.duora.conexao.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.conexao.dominio.RepositorioDeLeiturasDaConexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDePreferenciasDeConversa;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class LeituraEPreferenciasJpaTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private RepositorioDePreferenciasDeConversa preferencias;
  @Autowired private RepositorioDeLeiturasDaConexao leituras;
  @Autowired private EntityManager entidades;
  @Autowired private EntityManagerFactory fabrica;
  @Autowired private TransactionTemplate transacao;

  @Test
  void defaultsSqlMantemVisivelEAvisosLigados() {
    ContaId ana = contas.criarAtiva().id();
    UUID conexao = conectar(ana, contas.criarAtiva().id());
    transacao.executeWithoutResult(_ ->
        entidades
            .createNativeQuery(
                "insert into preferencia_conversa(conexao_id,conta_id) values (:conexao,:conta)")
            .setParameter("conexao", conexao)
            .setParameter("conta", ana.valor())
            .executeUpdate());

    Map<String, Object> estado = estado(conexao, ana);
    assertThat(estado.get("oculta_em")).isNull();
    assertThat(estado.get("avisos")).isEqualTo(true);
    assertThat(estado.get("lembrete_em")).isNull();
    assertThat(estado.get("versao")).isEqualTo(0L);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void ocultarEAlterarAvisosPreservamColunasIndependentes(boolean ocultarPrimeiro)
      throws Exception {
    ContaId ana = contas.criarAtiva().id();
    UUID conexao = conectar(ana, contas.criarAtiva().id());
    CountDownLatch escreveu = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    AtomicInteger primeiroPid = new AtomicInteger();
    AtomicInteger segundoPid = new AtomicInteger();
    try (var executor = Executors.newFixedThreadPool(2)) {
      var primeira =
          executor.submit(() ->
              transacao.executeWithoutResult(_ -> {
                primeiroPid.set(pid());
                alterarColuna(conexao, ana, ocultarPrimeiro);
                escreveu.countDown();
                aguardar(liberar);
              }));
      try {
        assertThat(escreveu.await(10, TimeUnit.SECONDS)).isTrue();
        var segunda =
            executor.submit(() ->
                transacao.executeWithoutResult(_ -> {
                  segundoPid.set(pid());
                  alterarColuna(conexao, ana, !ocultarPrimeiro);
                }));
        await()
            .atMost(Duration.ofSeconds(10))
            .until(() -> segunda.isDone() || espera(segundoPid.get(), primeiroPid.get()));
        assertThat(segundoPid.get()).isNotEqualTo(primeiroPid.get());
        assertThat(espera(segundoPid.get(), primeiroPid.get()))
            .as("o segundo upsert disputa a linha ainda não commitada")
            .isTrue();
        liberar.countDown();
        primeira.get(10, TimeUnit.SECONDS);
        segunda.get(10, TimeUnit.SECONDS);
      } finally {
        liberar.countDown();
      }
    }

    try (EntityManager novo = fabrica.createEntityManager()) {
      Object[] estado =
          (Object[])
              novo.createNativeQuery(
                      "select oculta_em is not null,avisos,versao from preferencia_conversa where conexao_id = :conexao and conta_id = :conta")
                  .setParameter("conexao", conexao)
                  .setParameter("conta", ana.valor())
                  .getSingleResult();
      assertThat(estado[0]).isEqualTo(true);
      assertThat(estado[1]).isEqualTo(false);
      assertThat(((Number) estado[2]).longValue()).isEqualTo(1L);
    }
  }

  @Test
  void repeticoesNaoAlteramVersaoNemInstanteDaOcultacao() {
    ContaId ana = contas.criarAtiva().id();
    UUID conexao = conectar(ana, contas.criarAtiva().id());
    transacao.executeWithoutResult(_ -> preferencias.ocultar(conexao, ana, true, INICIO));
    transacao.executeWithoutResult(
        _ -> preferencias.ocultar(conexao, ana, true, INICIO.plusSeconds(60)));
    assertThat(estado(conexao, ana).get("versao")).isEqualTo(0L);
    assertThat(instanteDaPreferencia(conexao, ana, "oculta_em")).isEqualTo(INICIO);

    transacao.executeWithoutResult(_ -> preferencias.avisos(conexao, ana, false));
    transacao.executeWithoutResult(_ -> preferencias.avisos(conexao, ana, false));
    assertThat(estado(conexao, ana).get("versao")).isEqualTo(1L);
    transacao.executeWithoutResult(
        _ -> preferencias.ocultar(conexao, ana, false, INICIO.plusSeconds(120)));
    transacao.executeWithoutResult(
        _ -> preferencias.ocultar(conexao, ana, false, INICIO.plusSeconds(180)));

    Map<String, Object> estado = estado(conexao, ana);
    assertThat(estado.get("oculta_em")).isNull();
    assertThat(estado.get("avisos")).isEqualTo(false);
    assertThat(estado.get("versao")).isEqualTo(2L);
  }

  @Test
  void cadaUpsertPreservaLembreteEAOutraColuna() {
    ContaId ana = contas.criarAtiva().id();
    UUID conexao = conectar(ana, contas.criarAtiva().id());
    Instant lembrete = INICIO.plusSeconds(300);
    transacao.executeWithoutResult(_ ->
        entidades
            .createNativeQuery(
                "insert into preferencia_conversa(conexao_id,conta_id,lembrete_em) values (:conexao,:conta,:lembrete)")
            .setParameter("conexao", conexao)
            .setParameter("conta", ana.valor())
            .setParameter("lembrete", lembrete)
            .executeUpdate());

    transacao.executeWithoutResult(_ -> preferencias.ocultar(conexao, ana, true, INICIO));
    transacao.executeWithoutResult(_ -> preferencias.avisos(conexao, ana, false));

    Map<String, Object> estado = estado(conexao, ana);
    assertThat(estado.get("oculta_em")).isNotNull();
    assertThat(estado.get("avisos")).isEqualTo(false);
    assertThat(instanteDaPreferencia(conexao, ana, "lembrete_em")).isEqualTo(lembrete);
    assertThat(estado.get("versao")).isEqualTo(2L);
  }

  @Test
  void leituraEPreferenciasConservamEstadosIndependentes() {
    ContaId ana = contas.criarAtiva().id();
    ContaId bia = contas.criarAtiva().id();
    UUID conexao = conectar(ana, bia);
    transacao.executeWithoutResult(_ -> {
      mensagem(conexao, bia, 10);
      mensagem(conexao, bia, 20);
      preferencias.ocultar(conexao, ana, true, INICIO);
      preferencias.avisos(conexao, ana, false);
      assertThat(leituras.avancar(conexao, ana, 20, INICIO)).isTrue();
    });
    transacao.executeWithoutResult(_ -> {
      preferencias.ocultar(conexao, ana, false, INICIO.plusSeconds(60));
      preferencias.avisos(conexao, ana, true);
      assertThat(leituras.avancar(conexao, ana, 10, INICIO.plusSeconds(60))).isFalse();
    });

    Map<String, Object> leitura =
        jdbc.sql(
                "select ultima_lida_seq,atualizada_em,versao from leitura_conexao where conexao_id = :conexao and conta_id = :conta")
            .param("conexao", conexao)
            .param("conta", ana.valor())
            .query()
            .singleRow();
    assertThat(leitura.get("ultima_lida_seq")).isEqualTo(20L);
    assertThat(
            jdbc.sql(
                    "select atualizada_em from leitura_conexao where conexao_id = :conexao and conta_id = :conta")
                .param("conexao", conexao)
                .param("conta", ana.valor())
                .query(OffsetDateTime.class)
                .single()
                .toInstant())
        .isEqualTo(INICIO);
    assertThat(leitura.get("versao")).isEqualTo(0L);
    assertThat(estado(conexao, ana).get("versao")).isEqualTo(3L);
  }

  @Test
  void rollbackDeUpsertRestauraDadosEVersao() {
    ContaId ana = contas.criarAtiva().id();
    UUID conexao = conectar(ana, contas.criarAtiva().id());
    transacao.executeWithoutResult(_ -> {
      preferencias.ocultar(conexao, ana, true, INICIO);
      preferencias.avisos(conexao, ana, false);
    });
    Map<String, Object> antes = estado(conexao, ana);

    transacao.executeWithoutResult(tx -> {
      preferencias.ocultar(conexao, ana, false, INICIO.plusSeconds(60));
      preferencias.avisos(conexao, ana, true);
      tx.setRollbackOnly();
    });

    assertThat(estado(conexao, ana)).isEqualTo(antes);
  }

  private void alterarColuna(UUID conexao, ContaId conta, boolean ocultar) {
    if (ocultar) {
      preferencias.ocultar(conexao, conta, true, INICIO);
    } else {
      preferencias.avisos(conexao, conta, false);
    }
  }

  private UUID conectar(ContaId a, ContaId b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a, b);
    jdbc.sql(
            "insert into conexao(id,conta_menor,conta_maior,criada_em) values (:id,:menor,:maior,:em)")
        .param("id", id)
        .param("menor", par.menor().valor())
        .param("maior", par.maior().valor())
        .param("em", OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC))
        .update();
    return id;
  }

  private void mensagem(UUID conexao, ContaId autor, long seq) {
    entidades
        .createNativeQuery(
            """
            insert into mensagem_conexao(id,conexao_id,seq,autor,tipo,texto,criada_em)
            overriding system value values (:id,:conexao,:seq,:autor,'TEXTO','mensagem',:em)
            """)
        .setParameter("id", UUID.randomUUID())
        .setParameter("conexao", conexao)
        .setParameter("seq", seq)
        .setParameter("autor", autor.valor())
        .setParameter("em", INICIO)
        .executeUpdate();
  }

  private Map<String, Object> estado(UUID conexao, ContaId conta) {
    return jdbc.sql(
            "select oculta_em,avisos,lembrete_em,versao from preferencia_conversa where conexao_id = :conexao and conta_id = :conta")
        .param("conexao", conexao)
        .param("conta", conta.valor())
        .query()
        .singleRow();
  }

  private int pid() {
    return jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
  }

  private Instant instanteDaPreferencia(UUID conexao, ContaId conta, String coluna) {
    return jdbc.sql(
            "select "
                + coluna
                + " from preferencia_conversa where conexao_id = :conexao and conta_id = :conta")
        .param("conexao", conexao)
        .param("conta", conta.valor())
        .query(OffsetDateTime.class)
        .single()
        .toInstant();
  }

  private boolean espera(int pid, int bloqueador) {
    return jdbc.sql("select :bloqueador = any(pg_blocking_pids(:pid))")
        .param("bloqueador", bloqueador)
        .param("pid", pid)
        .query(Boolean.class)
        .single();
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
