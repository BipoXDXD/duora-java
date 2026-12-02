package bipotheking.net.duora.encontro.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.encontro.RepositorioDeSalas;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

/** As projeções SQL restringem credenciais e são eliminadas junto do aggregate. */
class SalasJdbcTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private AberturaDeEncontro encontros;
  @Autowired private RepositorioDeSalas repositorio;
  @Autowired private TransactionTemplate transacao;

  @Test
  void hashDeTokenEmitidoEUnicoESemValorBruto() throws Exception {
    Cookie assento = criar();
    String hash = jdbc.sql("select token_resumo from sala_assento").query(String.class).single();

    assertThat(hash).matches("[a-f0-9]{64}").isNotEqualTo(assento.getValue());
    assertThatThrownBy(() ->
            jdbc.sql(
                    """
                    insert into sala_assento (sala_id, assento, token_resumo)
                    select sala_id, 'B', token_resumo from sala_assento
                    """)
                .update())
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(jdbc.sql("select count(*) from sala_assento").query(Integer.class).single())
        .isEqualTo(1);
  }

  @Test
  void removerAggregateApagaIndicesPorCascade() throws Exception {
    Cookie assento = criar();
    jdbc.sql("delete from sala_compartilhada").update();

    for (String tabela : new String[] {"sala_assento", "sala_convite", "sala_conta_ativa"}) {
      assertThat(jdbc.sql("select count(*) from " + tabela).query(Integer.class).single()).isZero();
    }
    mvc.perform(get("/api/sala").cookie(assento)).andExpect(status().isNotFound());
  }

  /** Defesa referencial para DELETE físico; a exclusão pública lógica tem provas próprias. */
  @Test
  void removerContaFisicamenteApagaProjecaoAtivaPorCascade() {
    var conta = contas.criar("Ana", LocalDate.of(1995, 3, 4));
    var outra = contas.criar("Bia", LocalDate.of(1995, 3, 4));
    // O login da fixture cria um acesso sem cascade; esta prova isola a FK das projeções.
    jdbc.sql("delete from registro_acesso where conta_id in (:a, :b)")
        .param("a", conta.id().valor())
        .param("b", outra.id().valor())
        .update();
    var convite = encontros.abrirPrivado(conta.id(), "terraco");
    assertThat(
            jdbc.sql("select encontro_id from participante_encontro where conta_id = :conta")
                .param("conta", conta.id().valor())
                .query(UUID.class)
                .single()
                .toString())
        .isEqualTo(convite.encontroId());

    Instant agora = repositorio.agora();
    transacao.executeWithoutResult(_ ->
        repositorio.gravar(
            new RepositorioDeSalas.Registro(
                "0123456789abcdef",
                "PRIVADA",
                "terraco",
                agora,
                agora,
                null,
                "c".repeat(64),
                "convite-legado-v58",
                null,
                null,
                new RepositorioDeSalas.Conteudo(
                    Estado.inicial(),
                    Map.of(
                        Assento.A,
                        new RepositorioDeSalas.Pessoa(
                            Assento.A, "Bia", "a".repeat(64), outra.id().valor())),
                    null,
                    Set.of(),
                    Map.of()),
                Map.of())));
    assertThat(
            jdbc.sql("select sala_id from sala_conta_ativa where conta_id = :conta")
                .param("conta", outra.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("0123456789abcdef");

    assertThatCode(() ->
            jdbc.sql("delete from conta where id = :b").param("b", outra.id().valor()).update())
        .doesNotThrowAnyException();

    assertThat(
            jdbc.sql("select count(*) from sala_conta_ativa where conta_id = :conta")
                .param("conta", outra.id().valor())
                .query(Integer.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql("select count(*) from conta where id = :b")
                .param("b", outra.id().valor())
                .query(Integer.class)
                .single())
        .isZero();

    assertThatThrownBy(() ->
            jdbc.sql("delete from conta where id = :a").param("a", conta.id().valor()).update())
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(
            jdbc.sql("select count(*) from participante_encontro where conta_id = :conta")
                .param("conta", conta.id().valor())
                .query(Integer.class)
                .single())
        .isOne();
  }

  private Cookie criar() throws Exception {
    String cookie =
        mvc.perform(
                post("/api/salas")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"apelido\":\"Ana\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getHeader("Set-Cookie");
    assertThat(cookie).isNotNull();
    return new Cookie("duora_assento", cookie.split(";", 2)[0].split("=", 2)[1]);
  }
}
