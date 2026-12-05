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
  @MockitoSpyBean private RepositorioDeContas repositorioDeContas;

  @AfterEach
  void restaurarRepositorio() {
    reset(repositorioDeContas);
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
    assertThat(conexoes.desfazer(desfeita, ana.id())).isTrue();
    List<Map<String, Object>> daBia = preferenciasDa(bia.id());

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
    enviarERetornar(conexao, ana, "mensagem-antes-exclusao", "Olá");
    List<Map<String, Object>> antes = preferenciasDa(ana.id());
    List<Map<String, Object>> daBia = preferenciasDa(bia.id());
    List<Map<String, Object>> eventosAntes = eventos();
    CountDownLatch chegouAoCas = new CountDownLatch(1);
    CountDownLatch prosseguir = new CountDownLatch(1);
    doAnswer(
            chamada -> {
              assertThat(preferenciasDa(ana.id()))
                  .as("o gancho limpou as preferências dentro da exclusão real")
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
    assertThat(contar("mensagem_conexao")).isOne();
    assertThat(
            jdbc.sql("select desfeita_em is null from conexao where id = :id")
                .param("id", conexao)
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(eventos()).isEqualTo(eventosAntes);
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

  private List<Map<String, Object>> preferenciasDa(ContaId conta) {
    return jdbc.sql(
            "select conexao_id,oculta_em,avisos,lembrete_em,versao from preferencia_conversa where conta_id = :conta order by conexao_id")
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
