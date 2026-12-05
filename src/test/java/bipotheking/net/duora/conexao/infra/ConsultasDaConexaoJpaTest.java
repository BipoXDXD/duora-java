package bipotheking.net.duora.conexao.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class ConsultasDaConexaoJpaTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private EntityManagerFactory entidades;
  @Autowired private JsonMapper json;
  @Autowired private EntityManager sessao;
  @Autowired private TransactionTemplate transacao;
  @MockitoSpyBean private JdbcClient jdbcEspia;

  @ParameterizedTest
  @ValueSource(ints = {1, 20, 100})
  void listaSemNMaisUm(int quantidade) throws Exception {
    ContaDeTeste ana = contas.criar("Ana", LocalDate.of(1990, 5, 10));
    for (int i = 0; i < quantidade; i++) {
      ContaDeTeste par = contas.criar("Pessoa " + i, LocalDate.of(1990, 5, 10));
      ParDeContas ordenado = ParDeContas.de(ana.id(), par.id());
      jdbc.sql(
              "insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id,:a,:b,:em)")
          .param("id", UUID.randomUUID())
          .param("a", ordenado.menor().valor())
          .param("b", ordenado.maior().valor())
          .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
          .update();
    }
    jdbc.sql(
            """
            insert into mensagem_conexao (id,conexao_id,autor,tipo,texto,criada_em)
            select md5(c.id::text||':'||n)::uuid,c.id,
              case when c.conta_menor=:conta then c.conta_maior else c.conta_menor end,
              'TEXTO','mensagem-'||n,:em
            from conexao c cross join generate_series(1,250) n
            """)
        .param("conta", ana.id().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
    Statistics estatisticas = entidades.unwrap(SessionFactory.class).getStatistics();
    boolean habilitadas = estatisticas.isStatisticsEnabled();
    estatisticas.setStatisticsEnabled(true);
    estatisticas.clear();
    clearInvocations(jdbcEspia);
    try {
      String resposta =
          mvc.perform(get("/api/conexoes").cookie(cookie(ana)))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsString();

      assertThat(json.readTree(resposta).size()).isEqualTo(quantidade);
      assertThat(json.readTree(resposta).get(0).get("naoLidas").asInt()).isEqualTo(250);
      assertThat(estatisticas.getPrepareStatementCount()).as("SQLs JPA de dados").isEqualTo(1);
      assertThat(estatisticas.getEntityLoadCount()).as("nenhuma entidade serializada").isZero();
      assertThat(estatisticas.getCollectionFetchCount()).as("nenhuma coleção lazy").isZero();
      assertThat(
              mockingDetails(jdbcEspia).getInvocations().stream()
                  .filter(chamada -> chamada.getMethod().getName().equals("sql"))
                  .map(chamada -> chamada.getArgument(0, String.class))
                  .filter(sql ->
                      sql.matches(
                          "(?is).*\\b(from|join)\\s+(perfil|foto|conexao|mensagem_conexao|leitura_conexao)\\b.*")))
          .as("nenhuma consulta JDBC por parceiro além do read model JPA")
          .isEmpty();
      if (quantidade == 100) {
        String plano =
            Objects.requireNonNull(
                transacao.execute(_ ->
                    sessao
                        .unwrap(Session.class)
                        .createNativeQuery(
                            "explain (analyze,buffers,format json) "
                                + ConsultasDaConexaoJpa.SQL_LISTAR,
                            String.class)
                        .setParameter("conta", ana.id().valor())
                        .getSingleResult()));
        assertThat(json.readTree(plano).get(0).get("Plan").get("Actual Rows").asLong())
            .isEqualTo(100);
        System.out.println("N3_EXPLAIN_LISTA_E_CONTADORES=" + plano);
        UUID conexao = UUID.fromString(json.readTree(resposta).get(0).get("id").asString());
        for (String sql :
            java.util.List.of(
                RepositorioDeMensagensDaConexaoJpa.SQL_ULTIMAS,
                RepositorioDeMensagensDaConexaoJpa.SQL_ANTES,
                RepositorioDeMensagensDaConexaoJpa.SQL_DEPOIS)) {
          boolean depois = sql.equals(RepositorioDeMensagensDaConexaoJpa.SQL_DEPOIS);
          int limite = depois ? 100 : 30;
          String pagina =
              Objects.requireNonNull(
                  transacao.execute(_ -> {
                    var consulta =
                        sessao
                            .unwrap(Session.class)
                            .createNativeQuery(
                                "explain (analyze,buffers,format json) " + sql, String.class)
                            .setParameter("conexao", conexao)
                            .setParameter("participante", ana.id().valor())
                            .setParameter("limite", limite);
                    if (!sql.equals(RepositorioDeMensagensDaConexaoJpa.SQL_ULTIMAS)) {
                      consulta.setParameter("cursor", depois ? 0L : Long.MAX_VALUE);
                    }
                    return consulta.getSingleResult();
                  }));
          assertThat(json.readTree(pagina).get(0).get("Plan").get("Actual Rows").asLong())
              .isEqualTo(limite);
          System.out.println("N3_EXPLAIN_HISTORICO=" + pagina);
        }
      }
    } finally {
      estatisticas.setStatisticsEnabled(habilitadas);
    }
  }

  @Test
  void historicoUsaUmSqlPorPaginaInclusiveSemMensagens() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", LocalDate.of(1990, 5, 10));
    ContaDeTeste bia = contas.criar("Bia", LocalDate.of(1990, 5, 10));
    ParDeContas par = ParDeContas.de(ana.id(), bia.id());
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id,:a,:b,:em)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
    Statistics estatisticas = entidades.unwrap(SessionFactory.class).getStatistics();
    boolean habilitadas = estatisticas.isStatisticsEnabled();
    estatisticas.setStatisticsEnabled(true);
    try {
      for (String consulta : java.util.List.of("", "?antes=30", "?depois=0")) {
        estatisticas.clear();
        mvc.perform(get("/api/conexoes/" + id + "/mensagens" + consulta).cookie(cookie(ana)))
            .andExpect(status().isOk());
        assertThat(estatisticas.getPrepareStatementCount())
            .as("um SQL de dados por página")
            .isEqualTo(1);
        assertThat(estatisticas.getEntityLoadCount())
            .as("nenhuma entidade usada na resposta")
            .isZero();
        assertThat(estatisticas.getCollectionFetchCount()).isZero();
      }
    } finally {
      estatisticas.setStatisticsEnabled(habilitadas);
    }
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
