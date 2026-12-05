package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.notificacao.AvisoDeConversa;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.voz.Chamadas;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import bipotheking.net.duora.voz.VisaoDaChamada;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

@Import(EncontrosDeTeste.class)
class AvisoDeConversaTest extends CenarioDeChatDaConexao {

  @Autowired private Chamadas chamadas;
  @Autowired private AvisoDeConversa avisoDeConversa;
  @Autowired private EncontrosDeTeste encontros;
  @Autowired private TransactionTemplate transacao;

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

  @Test
  void chamadaEmConexaoConfirmaIntencaoOpacaEEncontroNaoGeraPush() throws Exception {
    var ana = contas.criarAtiva();
    var bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID clienteAna = UUID.randomUUID();
    SessaoAtiva sessaoAna = sessaoDe(ana);

    VisaoDaChamada visao =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()), sessaoAna, clienteAna);

    var cargas =
        jdbc.sql("select carga::text from outbox where tipo = 'aviso-de-conversa'")
            .query(String.class)
            .list();
    assertThat(cargas).hasSize(1);
    var carga = json.readTree(cargas.getFirst());
    UUID intencaoId = UUID.fromString(carga.get("intencaoId").asString());
    assertThat(
            jdbc.sql("select titular from outbox where tipo = 'aviso-de-conversa'")
                .query(String.class)
                .single())
        .isEqualTo("push:" + bia.id().valor());
    assertThat(
            jdbc.sql("select tipo from aviso_conversa_intencao where id = :id")
                .param("id", intencaoId)
                .query(String.class)
                .single())
        .isEqualTo("CHAMADA");
    assertThat(
            jdbc.sql("select chamada_id from aviso_conversa_intencao where id = :id")
                .param("id", intencaoId)
                .query(UUID.class)
                .single())
        .isEqualTo(visao.chamadaId());

    // Encontro (sem toque) nunca origina intenção CHAMADA.
    var carla = contas.criar("Carla", LocalDate.of(1990, 5, 10));
    var dora = contas.criar("Dora", LocalDate.of(1991, 6, 11));
    String encontroId = encontros.parear(carla, dora);
    mvc.perform(
            get("/api/encontro")
                .cookie(
                    new Cookie("duora_sessao", carla.cookie().substring("duora_sessao=".length()))))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/encontro")
                .cookie(
                    new Cookie("duora_sessao", dora.cookie().substring("duora_sessao=".length()))))
        .andExpect(status().isOk());
    chamadas.abrir(
        new ContextoDeVoz(TipoDeContexto.ENCONTRO, encontroId), sessaoDe(carla), UUID.randomUUID());
    assertThat(
            jdbc.sql("select count(*) from aviso_conversa_intencao where destino in (:c, :d)")
                .param("c", carla.id().valor())
                .param("d", dora.id().valor())
                .query(Long.class)
                .single())
        .isZero();

    // Optional vazio é rejeitado na mesma TX.
    assertThatThrownBy(() ->
            transacao.executeWithoutResult(_ ->
                avisoDeConversa.chamada(
                    bia.id().valor(),
                    UUID.randomUUID(),
                    Optional.empty(),
                    Instant.now().plusSeconds(45))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private SessaoAtiva sessaoDe(bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste conta) {
    String token = conta.cookie().substring("duora_sessao=".length());
    UUID id =
        jdbc.sql("select id from sessao where token_hash = :hash")
            .param("hash", Resumos.sha256(token))
            .query(UUID.class)
            .single();
    return new SessaoAtiva(id, conta.id(), EstadoConta.ATIVA, false);
  }
}
