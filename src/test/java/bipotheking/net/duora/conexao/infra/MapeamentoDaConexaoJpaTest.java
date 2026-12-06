package bipotheking.net.duora.conexao.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class MapeamentoDaConexaoJpaTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private EntityManager entityManager;
  @Autowired private TransactionTemplate transacao;

  @Test
  void textoConviteHistoricoESeqSaoMapeadosSemGrafo() {
    exigirTabela();
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());
    UUID texto = UUID.randomUUID();
    UUID convite = UUID.randomUUID();
    transacao.executeWithoutResult(status -> {
      inserir(texto, conexao, ana, "TEXTO", "😀".repeat(1000));
      inserir(convite, conexao, ana, "CONVITE", null);
      entityManager.flush();
      entityManager.clear();
      Object[] linha =
          (Object[])
              entityManager
                  .createQuery(
                      "select m.id, m.conexaoId, m.seq, m.autor, m.tipo, m.texto, m.encontroId, m.criadaEm from MensagemConexaoEntity m where m.id = :id")
                  .setParameter("id", convite)
                  .getSingleResult();
      assertThat(linha[0]).isEqualTo(convite);
      assertThat(linha[1]).isEqualTo(conexao);
      assertThat(((Number) linha[2]).longValue()).isPositive();
      assertThat(linha[3]).isEqualTo(ana.id().valor());
      assertThat(linha[4].toString()).isEqualTo("CONVITE");
      assertThat(linha[5]).isNull();
      assertThat(linha[6]).isNull();
      assertThat(linha[7]).isEqualTo(INICIO);
    });
    assertThat(
            jdbc.sql("select count(distinct seq) from mensagem_conexao where conexao_id = :id")
                .param("id", conexao)
                .query(Long.class)
                .single())
        .isEqualTo(2);
  }

  @Test
  void bancoRejeitaTextoVazioLongoECombinacaoInvalida() {
    exigirTabela();
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());
    for (String texto : new String[] {"", "😀".repeat(1001), null}) {
      assertThatThrownBy(() ->
              transacao.executeWithoutResult(
                  status -> inserir(UUID.randomUUID(), conexao, ana, "TEXTO", texto)))
          .hasStackTraceContaining("check constraint");
    }
    assertThatThrownBy(() ->
            transacao.executeWithoutResult(
                status -> inserir(UUID.randomUUID(), conexao, ana, "CONVITE", "nao")))
        .hasStackTraceContaining("check constraint");
    assertThat(jdbc.sql("select count(*) from mensagem_conexao").query(Long.class).single())
        .isZero();
  }

  @Test
  void fksImpedemApagarAutorOuConexaoComMensagem() {
    exigirTabela();
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());
    transacao.executeWithoutResult(
        status -> inserir(UUID.randomUUID(), conexao, ana, "TEXTO", "retida"));
    assertThatThrownBy(() ->
            transacao.executeWithoutResult(status ->
                entityManager
                    .createNativeQuery("delete from conexao where id = :id")
                    .setParameter("id", conexao)
                    .executeUpdate()))
        .hasStackTraceContaining("foreign key constraint");
    assertThat(
            jdbc.sql(
                    "select confdeltype::text from pg_constraint where conrelid = 'mensagem_conexao'::regclass and contype = 'f'")
                .query(String.class)
                .list())
        .containsExactlyInAnyOrder("r", "r", "n");
  }

  private void inserir(UUID id, UUID conexao, ContaDeTeste autor, String tipo, String texto) {
    entityManager
        .createNativeQuery(
            """
            insert into mensagem_conexao (id, conexao_id, autor, tipo, texto, criada_em)
            values (:id, :conexao, :autor, :tipo, :texto, :agora)
            """)
        .setParameter("id", id)
        .setParameter("conexao", conexao)
        .setParameter("autor", autor.id().valor())
        .setParameter("tipo", tipo)
        .setParameter("texto", texto)
        .setParameter("agora", Instant.from(INICIO))
        .executeUpdate();
  }

  private UUID conectar(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a.id(), b.id());
    jdbc.sql(
            "insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id, :menor, :maior, :agora)")
        .param("id", id)
        .param("menor", par.menor().valor())
        .param("maior", par.maior().valor())
        .param("agora", OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC))
        .update();
    return id;
  }

  private void exigirTabela() {
    assertThat(
            jdbc.sql(
                    "select exists(select 1 from pg_tables where schemaname = 'public' and tablename = 'mensagem_conexao')")
                .query(Boolean.class)
                .single())
        .as("V100 instala mensagem_conexao")
        .isTrue();
  }
}
