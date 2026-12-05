package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.conta.dominio.RepositorioDeContas;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

class ExclusaoDeMetadadosDaConversaTest extends CenarioDeChatDaConexao {

  @Autowired private Conexoes conexoes;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private CoordenacaoDeAvisos avisos;
  @MockitoSpyBean private RepositorioDeContas repositorioDeContas;

  @AfterEach
  void restaurarRepositorio() {
    reset(repositorioDeContas);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void excluirAntesEDepoisDoClaimNaoRessuscitaETerceiroIndependentePermanece(boolean reivindicar)
      throws Exception {
    var ana = contas.criarAtiva();
    var bia = contas.criarAtiva();
    var cara = contas.criarAtiva();
    UUID afetada = conectar(ana, bia);
    UUID independente = conectar(bia, cara);
    enviarERetornar(afetada, bia, "aviso-excluir-0001", "Oi");
    enviarERetornar(independente, bia, "aviso-excluir-0002", "Oi");
    jdbc.sql(
            "update aviso_conversa_intencao set criada_em = clock_timestamp(),limite_em = clock_timestamp()+interval '1 hour'")
        .update();
    UUID id =
        jdbc.sql("select id from aviso_conversa_intencao where destino = :destino")
            .param("destino", ana.id().valor())
            .query(UUID.class)
            .single();
    var reserva =
        reivindicar
            ? avisos.reivindicar(id).reserva()
            : java.util.Optional.<CoordenacaoDeAvisos.ReservaDeAviso>empty();
    exclusao.excluir(ana.id(), true);
    assertThat(estadoDaConta(ana.id())).isEqualTo("EXCLUIDA");
    assertThat(avisos.reivindicar(id).situacao())
        .isEqualTo(CoordenacaoDeAvisos.SituacaoDoClaim.TERMINAL);
    if (reserva.isPresent())
      assertThat(
              avisos.concluirTentativa(
                  id,
                  reserva.get().token(),
                  UUID.randomUUID(),
                  CoordenacaoDeAvisos.ResultadoDaTentativa.ENTREGUE))
          .isFalse();
    assertThat(
            jdbc.sql("select count(*) from aviso_conversa_intencao where destino = :destino")
                .param("destino", ana.id().valor())
                .query(Long.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql("select count(*) from outbox where titular = :titular and carga is not null")
                .param("titular", "push:" + ana.id().valor())
                .query(Long.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql(
                    "select count(*) from aviso_conversa_intencao where destino = :destino and conexao_id = :conexao")
                .param("destino", cara.id().valor())
                .param("conexao", independente)
                .query(Long.class)
                .single())
        .isOne();
    assertThat(
            jdbc.sql("select count(*) from outbox where titular = :titular and carga is not null")
                .param("titular", "push:" + cara.id().valor())
                .query(Long.class)
                .single())
        .isOne();
  }

  @Test
  void excluirLapideRemovePreferenciasPropriasInclusiveDeConexaoDesfeita() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste cara = contas.criarAtiva();
    UUID ativa = conectar(ana, bia);
    UUID desfeita = conectar(ana, cara);
    UUID independente = conectar(bia, contas.criarAtiva());
    preferir(ativa, ana);
    preferir(desfeita, ana);
    preferir(ativa, bia);
    preferir(independente, bia);
    long seqAtiva = enviarERetornar(ativa, bia, "lida-ativa-01", "Oi").get("seq").asLong();
    long seqDesfeita = enviarERetornar(desfeita, cara, "lida-desf-01", "Oi").get("seq").asLong();
    long seqIndep = enviarERetornar(independente, bia, "lida-indep-01", "Oi").get("seq").asLong();
    marcarLeitura(ativa, ana, seqAtiva);
    marcarLeitura(desfeita, ana, seqDesfeita);
    marcarLeitura(ativa, bia, seqAtiva);
    marcarLeitura(independente, bia, seqIndep);
    assertThat(conexoes.desfazer(desfeita, ana.id())).isTrue();
    List<Map<String, Object>> daBia = preferenciasDa(bia.id());
    List<Map<String, Object>> leiturasBia = leiturasDa(bia.id());
    assertThat(leiturasDa(ana.id())).hasSize(2);

    mvc.perform(
            post("/api/conta/exclusao")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmo\":true}"))
        .andExpect(status().isNoContent());

    assertThat(estadoDaConta(ana.id())).isEqualTo("EXCLUIDA");
    assertThat(
            jdbc.sql("select count(*) from conta where id = :id")
                .param("id", ana.id().valor())
                .query(Long.class)
                .single())
        .as("a lápide existe; nenhuma FK por DELETE físico realizou esta limpeza")
        .isOne();
    assertThat(preferenciasDa(ana.id())).isEmpty();
    assertThat(preferenciasDa(bia.id())).isEqualTo(daBia);
    assertThat(leiturasDa(ana.id())).isEmpty();
    assertThat(leiturasDa(bia.id())).isEqualTo(leiturasBia);
    assertThat(
            jdbc.sql("select desfeita_em is null from conexao where id = :id")
                .param("id", independente)
                .query(Boolean.class)
                .single())
        .isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"SUSPENSA", "BANIDA"})
  void excluirLapideRemovePreferenciasERollbackAsRestaura(String estadoConcorrente)
      throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    preferir(conexao, ana);
    preferir(conexao, bia);
    long seqMensagem =
        enviarERetornar(conexao, ana, "mensagem-antes-exclusao", "Olá").get("seq").asLong();
    marcarLeitura(conexao, ana, seqMensagem);
    marcarLeitura(conexao, bia, seqMensagem);
    List<Map<String, Object>> antes = preferenciasDa(ana.id());
    List<Map<String, Object>> daBia = preferenciasDa(bia.id());
    List<Map<String, Object>> leiturasAntes = leiturasDa(ana.id());
    List<Map<String, Object>> leiturasBia = leiturasDa(bia.id());
    List<Map<String, Object>> eventosAntes = eventos();
    var avisosAntes =
        jdbc.sql("select * from aviso_conversa_intencao order by id").query().listOfRows();
    var outboxAntes = jdbc.sql("select * from outbox order by id").query().listOfRows();
    CountDownLatch chegouAoCas = new CountDownLatch(1);
    CountDownLatch prosseguir = new CountDownLatch(1);
    doAnswer(
            chamada -> {
              assertThat(preferenciasDa(ana.id()))
                  .as("o gancho limpou as preferências dentro da exclusão real")
                  .isEmpty();
              assertThat(leiturasDa(ana.id()))
                  .as("o gancho limpou os marcos de leitura dentro da exclusão real")
                  .isEmpty();
              assertThat(estadoDaConta(ana.id()))
                  .as("a conta não vira lápide antes do CAS final")
                  .isEqualTo("ATIVA");
              chegouAoCas.countDown();
              aguardar(prosseguir);
              return chamada.callRealMethod();
            })
        .when(repositorioDeContas)
        .excluir(eq(ana.id()), any(Instant.class));

    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var excluindo = executor.submit(() -> exclusao.excluir(ana.id(), true));
      try {
        aguardar(chegouAoCas);
        assertThat(
                jdbc.sql("update conta set estado = :estado where id = :id")
                    .param("estado", estadoConcorrente)
                    .param("id", ana.id().valor())
                    .update())
            .isOne();
        prosseguir.countDown();
        assertThatThrownBy(() -> excluindo.get(20, TimeUnit.SECONDS))
            .hasRootCauseInstanceOf(ErroDeNegocio.class);
      } finally {
        prosseguir.countDown();
      }
    }

    assertThat(estadoDaConta(ana.id())).isEqualTo(estadoConcorrente);
    assertThat(preferenciasDa(ana.id())).isEqualTo(antes);
    assertThat(preferenciasDa(bia.id())).isEqualTo(daBia);
    assertThat(leiturasDa(ana.id())).isEqualTo(leiturasAntes);
    assertThat(leiturasDa(bia.id())).isEqualTo(leiturasBia);
    assertThat(contar("mensagem_conexao")).isOne();
    assertThat(
            jdbc.sql("select desfeita_em is null from conexao where id = :id")
                .param("id", conexao)
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(eventos()).isEqualTo(eventosAntes);
    assertThat(jdbc.sql("select * from aviso_conversa_intencao order by id").query().listOfRows())
        .isEqualTo(avisosAntes);
    assertThat(jdbc.sql("select * from outbox order by id").query().listOfRows())
        .isEqualTo(outboxAntes);
  }

  private void preferir(UUID conexao, ContaDeTeste conta) throws Exception {
    mvc.perform(
            post("/api/conexoes/{id}/ocultar", conexao)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(conta)))
        .andExpect(status().isNoContent());
    mvc.perform(
            put("/api/conexoes/{id}/avisos", conexao)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(conta))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ativos\":false}"))
        .andExpect(status().isNoContent());
  }

  private void marcarLeitura(UUID conexao, ContaDeTeste conta, long ate) throws Exception {
    mvc.perform(
            post("/api/conexoes/{id}/lidas", conexao)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(conta))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("ate", ate))))
        .andExpect(status().isNoContent());
  }

  private List<Map<String, Object>> preferenciasDa(ContaId conta) {
    return jdbc.sql(
            "select conexao_id,oculta_em,avisos,lembrete_em,versao from preferencia_conversa where conta_id = :conta order by conexao_id")
        .param("conta", conta.valor())
        .query()
        .listOfRows();
  }

  private List<Map<String, Object>> leiturasDa(ContaId conta) {
    return jdbc.sql(
            "select conexao_id,ultima_lida_seq,atualizada_em,versao from leitura_conexao where conta_id = :conta order by conexao_id")
        .param("conta", conta.valor())
        .query()
        .listOfRows();
  }

  private String estadoDaConta(ContaId conta) {
    return jdbc.sql("select estado from conta where id = :id")
        .param("id", conta.valor())
        .query(String.class)
        .single();
  }

  private List<Map<String, Object>> eventos() {
    return jdbc.sql("select conta_id,nome,dados::text from evento_conta order by seq")
        .query()
        .listOfRows();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", conta.cookie().substring("duora_sessao=".length()));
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
