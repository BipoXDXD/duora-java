package bipotheking.net.duora.push;

import static bipotheking.net.duora.push.PushApiTest.AUTH;
import static bipotheking.net.duora.push.PushApiTest.P256DH;
import static bipotheking.net.duora.push.PushApiTest.endpoint;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** O aviso de push entra na outbox na transação de quem avisa, uma mensagem por navegador. */
class AvisosDePushTest extends BancoDeTeste {

  @Autowired private AvisosDePush avisos;
  @Autowired private InscricoesDePush inscricoes;
  @Autowired private ContasDeTeste contas;
  @Autowired private TransactionTemplate transacao;
  @Autowired private JsonMapper json;

  @Test
  void registraUmaLinhaPorInscricao() {
    ContaId lia = contas.criarAtiva().id();
    ContaId rui = contas.criarAtiva().id();
    inscricoes.inscrever(lia, endpoint("a"), P256DH, AUTH);
    inscricoes.inscrever(lia, endpoint("b"), P256DH, AUTH);
    inscricoes.inscrever(rui, endpoint("c"), P256DH, AUTH);

    registrar(lia);

    assertThat(titularesNaOutbox()).containsExactly("push:" + lia, "push:" + lia);
  }

  @Test
  void cargaNaoTemTextoNemEndpoint() {
    ContaId lia = contas.criarAtiva().id();
    inscricoes.inscrever(lia, endpoint("a"), P256DH, AUTH);

    registrar(lia);

    String carga =
        jdbc.sql("select carga::text from outbox where tipo = 'push'").query(String.class).single();
    JsonNode lida = json.readTree(carga);
    assertThat(lida.propertyNames()).containsExactlyInAnyOrder("inscricaoId", "tipo", "criadoEm");
    assertThat(lida.get("tipo").asString()).isEqualTo("compativel");
    assertThat(carga).doesNotContain("https", P256DH, AUTH);
  }

  @Test
  void rollbackNaoDeixaLinhaNemMarca() {
    ContaId lia = contas.criarAtiva().id();
    inscricoes.inscrever(lia, endpoint("a"), P256DH, AUTH);

    transacao.executeWithoutResult(status -> {
      avisos.registrar(lia, TipoDePush.COMPATIVEL);
      status.setRollbackOnly();
    });

    assertThat(titularesNaOutbox()).isEmpty();
    assertThat(ultimosAvisos()).containsOnlyNulls();
  }

  @Test
  void marcaUltimoAvisoEmTodasAsInscricoes() {
    ContaId lia = contas.criarAtiva().id();
    inscricoes.inscrever(lia, endpoint("a"), P256DH, AUTH);
    inscricoes.inscrever(lia, endpoint("b"), P256DH, AUTH);
    relogio.avancar(Duration.ofMinutes(3));

    registrar(lia);

    assertThat(ultimosAvisos()).containsExactly(relogio.instant(), relogio.instant());
  }

  @Test
  void contasSemAvisoDesdeDeixaDeForaQuemFoiAvisado() {
    ContaId lia = contas.criarAtiva().id();
    ContaId rui = contas.criarAtiva().id();
    inscricoes.inscrever(lia, endpoint("a"), P256DH, AUTH);
    inscricoes.inscrever(rui, endpoint("b"), P256DH, AUTH);
    registrar(lia);
    relogio.avancar(Duration.ofMinutes(10));

    assertThat(inscricoes.contasInscritasSemAvisoDesde(relogio.instant().minusSeconds(60), 10))
        .containsExactly(rui, lia);
    assertThat(inscricoes.contasInscritasSemAvisoDesde(INICIO.minusSeconds(1), 10))
        .containsExactly(rui);
  }

  @Test
  void inscritasSemAvisoPaginamPeloCursor() {
    ContaId nunca = contas.criarAtiva().id();
    ContaId antiga = contas.criarAtiva().id();
    ContaId recente = contas.criarAtiva().id();
    inscricoes.inscrever(nunca, endpoint("a"), P256DH, AUTH);
    inscricoes.inscrever(antiga, endpoint("b"), P256DH, AUTH);
    inscricoes.inscrever(recente, endpoint("c"), P256DH, AUTH);
    registrar(antiga);
    relogio.avancar(Duration.ofMinutes(1));
    registrar(recente);
    relogio.avancar(Duration.ofMinutes(10));
    Instant desde = relogio.instant();

    List<ContaId> lidas = new ArrayList<>();
    @Nullable InscritaSemAviso cursor = null;
    for (int pagina = 0; pagina < 5; pagina++) {
      List<InscritaSemAviso> uma = inscricoes.inscritasSemAvisoDesde(desde, cursor, 1);
      if (uma.isEmpty()) {
        break;
      }
      lidas.add(uma.getFirst().conta());
      cursor = uma.getFirst();
    }

    assertThat(lidas).containsExactly(nunca, antiga, recente);
  }

  private void registrar(ContaId conta) {
    transacao.executeWithoutResult(status -> avisos.registrar(conta, TipoDePush.COMPATIVEL));
  }

  private List<String> titularesNaOutbox() {
    return jdbc.sql("select titular from outbox where tipo = 'push'").query(String.class).list();
  }

  private List<@Nullable Instant> ultimosAvisos() {
    return jdbc.sql("select ultimo_aviso_em from push_inscricao")
        .query((rs, linha) -> {
          OffsetDateTime aviso = rs.getObject("ultimo_aviso_em", OffsetDateTime.class);
          return aviso == null ? null : aviso.toInstant();
        })
        .list();
  }
}
