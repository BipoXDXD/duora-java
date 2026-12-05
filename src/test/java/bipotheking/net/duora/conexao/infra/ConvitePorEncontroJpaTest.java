package bipotheking.net.duora.conexao.infra;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conexao.ConviteNaConversa;
import bipotheking.net.duora.conexao.dominio.RepositorioDeMensagensDaConexao;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Executa o SQL de produção com histórico extenso e registra EXPLAIN ANALYZE/BUFFERS real. */
class ConvitePorEncontroJpaTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private Sessoes sessoes;
  @Autowired private ConviteNaConversa convites;
  @Autowired private RepositorioDeMensagensDaConexao mensagens;
  @Autowired private EntityManager entityManager;
  @Autowired private TransactionTemplate transacao;
  @Autowired private JsonMapper json;

  @Test
  void consultaVinculadaLimitaUmaMensagemEValidaPlanoReal() {
    var ana = contas.criar("Ana", LocalDate.of(1990, 5, 10));
    var bia = contas.criar("Bia", LocalDate.of(1990, 5, 10));
    var par = ParDeContas.de(ana.id(), bia.id());
    UUID conexao = UUID.randomUUID();
    jdbc.sql("insert into conexao(id,conta_menor,conta_maior,criada_em) values(:id,:a,:b,:em)")
        .param("id", conexao)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
    var sessao =
        sessoes
            .validar(ana.cookie().substring("duora_sessao=".length()), OrigemDeTeste.LOCAL)
            .orElseThrow();
    var convite = convites.criar(conexao, sessao, "terraco", "e2-plano-0001");
    UUID encontro = UUID.fromString(convite.encontroId().orElseThrow());
    transacao.executeWithoutResult(_ ->
        entityManager
            .createNativeQuery(
                """
                insert into mensagem_conexao(id,conexao_id,autor,tipo,texto,criada_em)
                select md5(cast(:conexao as text)||':'||n)::uuid,:conexao,:autor,'TEXTO','fixture de plano',:em
                from generate_series(1,1000) n
                """)
            .setParameter("conexao", conexao)
            .setParameter("autor", bia.id().valor())
            .setParameter("em", relogio.instant())
            .executeUpdate());
    assertThat(
            mensagens
                .porEncontroAutorizada(conexao, encontro.toString(), bia.id())
                .orElseThrow()
                .id())
        .isEqualTo(convite.id());
    String plano =
        Objects.requireNonNull(
            transacao.execute(_ ->
                entityManager
                    .unwrap(Session.class)
                    .createNativeQuery(
                        "explain(analyze,buffers,format json) "
                            + RepositorioDeMensagensDaConexaoJpa.SQL_POR_ENCONTRO,
                        String.class)
                    .setParameter("conexao", conexao)
                    .setParameter("participante", bia.id().valor())
                    .setParameter("encontro", encontro)
                    .getSingleResult()));
    assertThat(json.readTree(plano).get(0).get("Plan").get("Actual Rows").asLong()).isOne();
    assertThat(json.readTree(plano).get(0).has("Execution Time")).isTrue();
    System.out.println("E2_EXPLAIN_CONVITE=" + plano);
  }
}
