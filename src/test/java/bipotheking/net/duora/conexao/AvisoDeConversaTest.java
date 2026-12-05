package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class AvisoDeConversaTest extends CenarioDeChatDaConexao {

  @Test
  void mensagemConfirmaUmaIntencaoOpacaParaOOutroParticipante() throws Exception {
    var ana = contas.criarAtiva();
    var bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);

    enviarERetornar(conexao, ana, "aviso-transacional-0001", "texto privado de teste");
    enviarERetornar(conexao, ana, "aviso-transacional-0001", "texto privado de teste");

    var cargas =
        jdbc.sql("select carga::text from outbox where tipo = 'aviso-de-conversa'")
            .query(String.class)
            .list();
    assertThat(cargas).hasSize(1);
    var carga = json.readTree(cargas.getFirst());
    assertThat(carga.size()).isOne();
    assertThat(UUID.fromString(carga.get("intencaoId").asString())).isNotNull();
    assertThat(cargas.getFirst()).doesNotContain("texto privado", "autor", "apelido");
    assertThat(
            jdbc.sql("select titular from outbox where tipo = 'aviso-de-conversa'")
                .query(String.class)
                .single())
        .isEqualTo("push:" + bia.id().valor());
  }

  @Test
  void rollbackDaMensagemTambemReverteAOutbox() throws Exception {
    var ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());
    jdbc.sql(
            """
            create function e3_rejeitar_commit() returns trigger language plpgsql as $$
            begin raise exception 'e3 rollback de teste'; end $$
            """)
        .update();
    jdbc.sql(
            """
            create constraint trigger e3_rejeitar_commit after insert on mensagem_conexao
            deferrable initially deferred for each row execute function e3_rejeitar_commit()
            """)
        .update();
    try {
      enviar(conexao, ana, "aviso-rollback-0001", "texto privado de teste")
          .andExpect(status().isInternalServerError());
      assertThat(contar("mensagem_conexao")).isZero();
      assertThat(
              jdbc.sql("select count(*) from outbox where tipo = 'aviso-de-conversa'")
                  .query(Long.class)
                  .single())
          .isZero();
    } finally {
      jdbc.sql("drop trigger if exists e3_rejeitar_commit on mensagem_conexao").update();
      jdbc.sql("drop function if exists e3_rejeitar_commit()").update();
    }
  }
}
