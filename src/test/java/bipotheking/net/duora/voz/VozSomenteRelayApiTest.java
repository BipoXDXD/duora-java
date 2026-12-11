package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Como em produção: exige relay e há provedor, aqui um falso no lugar do serviço externo. */
@TestPropertySource(
    properties = {
      "duora.turn.somente-relay=true",
      "duora.turn.provedor=cloudflare",
      "duora.turn.cloudflare.chave-id=chave-de-teste",
      "duora.turn.cloudflare.token=token-de-teste"
    })
@Import(VozSomenteRelayApiTest.CredenciaisFalsas.class)
@ExtendWith(OutputCaptureExtension.class)
class VozSomenteRelayApiTest extends VozApiBase {

  @Autowired private CredenciaisFalsas credenciais;

  @BeforeEach
  void religar() {
    credenciais.foraDoAr = false;
    credenciais.geradaEmTransacao = null;
  }

  @Test
  void respostaDizSomenteRelay() throws Exception {
    pedirCredenciais(chamadaAtiva())
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.somenteRelay").value(true))
        .andExpect(jsonPath("$.ttlSegundos").value(14_400))
        .andExpect(jsonPath("$.iceServers.length()").value(1))
        .andExpect(jsonPath("$.iceServers[0].urls[0]").value("turns:relay.invalid:443"))
        .andExpect(jsonPath("$.iceServers[0].username").value("usuario-CANARY"))
        .andExpect(jsonPath("$.iceServers[0].credential").value("credencial-CANARY"));
  }

  @Test
  void credencialSaiForaDaTransacao() throws Exception {
    pedirCredenciais(chamadaAtiva()).andExpect(status().isOk());

    assertThat(credenciais.geradaEmTransacao).isFalse();
  }

  @Test
  void provedorForaDoArDevolve503EMantemAChamada() throws Exception {
    Ligacao ligacao = chamadaAtiva();
    credenciais.foraDoAr = true;

    pedirCredenciais(ligacao)
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.codigo").value("VOZ_FORA_DO_AR"));

    mvc.perform(
            get("/api/voz/chamadas/{id}", ligacao.chamada())
                .cookie(cookie(ligacao.ana()))
                .param("clienteId", ligacao.clienteAna().toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.estado").value("ATIVA"));
    credenciais.foraDoAr = false;
    pedirCredenciais(ligacao).andExpect(status().isOk());
  }

  @Test
  void logDaRespostaNaoMostraCredencial(CapturedOutput saida) throws Exception {
    Ligacao ligacao = chamadaAtiva();
    LoggingSystem log = LoggingSystem.get(getClass().getClassLoader());
    log.setLogLevel("org.springframework.web", LogLevel.TRACE);
    try {
      pedirCredenciais(ligacao).andExpect(status().isOk());
    } finally {
      log.setLogLevel("org.springframework.web", null);
    }

    assertThat(saida.getAll())
        .contains("RespostaCredenciaisJson")
        .doesNotContain("usuario-CANARY", "credencial-CANARY");
  }

  @Test
  void candidatoHostTemOMesmoSucessoENaoEPublicado() throws Exception {
    Ligacao ligacao = chamadaAtiva();
    espia.esquecer();
    long cotaAntes = sinaisNaCota();

    sinalizar(
            ligacao,
            Map.of(
                "candidato", Map.of("candidate", "candidate:1 1 udp 1 203.0.113.7 50000 typ host")))
        .andExpect(status().isNoContent());

    assertThat(espia.efemeros()).isEmpty();
    assertThat(sinaisNaCota()).isEqualTo(cotaAntes + 1);
  }

  @Test
  void candidatoRelayChegaSemAOrigem() throws Exception {
    Ligacao ligacao = chamadaAtiva();
    espia.esquecer();

    sinalizar(
            ligacao,
            Map.of(
                "candidato",
                Map.of(
                    "candidate",
                    "candidate:3 1 udp 1 198.51.100.9 41000 typ relay raddr 203.0.113.7 rport 50000")))
        .andExpect(status().isNoContent());

    assertThat(publicado())
        .contains("198.51.100.9 41000 typ relay raddr 0.0.0.0 rport 0")
        .doesNotContain("203.0.113.7", "50000");
  }

  @Test
  void descricaoChegaSemOEnderecoDeQuemFala() throws Exception {
    Ligacao ligacao = chamadaAtiva();
    espia.esquecer();
    String sdp =
        SDP_AUDIO
            + "c=IN IP4 203.0.113.7\r\n"
            + "a=candidate:1 1 udp 1 203.0.113.7 50000 typ host\r\n"
            + "a=sendrecv\r\n";

    sinalizar(ligacao, Map.of("descricao", Map.of("type", "offer", "sdp", sdp)))
        .andExpect(status().isNoContent());

    assertThat(publicado()).contains("a=sendrecv").doesNotContain("203.0.113.7");
  }

  private ResultActions sinalizar(Ligacao ligacao, Map<String, Object> sinal) throws Exception {
    Map<String, Object> corpo = new HashMap<>(sinal);
    corpo.put("clienteId", ligacao.clienteAna());
    corpo.put("negociacao", ligacao.negociacao());
    return postar(ligacao.ana(), "/api/voz/chamadas/" + ligacao.chamada() + "/sinal", corpo);
  }

  private String publicado() {
    assertThat(espia.efemeros()).hasSize(1);
    return json.writeValueAsString(espia.efemeros().getFirst().evento().dados());
  }

  private long sinaisNaCota() {
    return jdbc.sql("select count(*) from voz_consumo_taxa where regra = 'VOZ_SINAL'")
        .query(Long.class)
        .single();
  }

  private ResultActions pedirCredenciais(Ligacao ligacao) throws Exception {
    return postar(
        ligacao.ana(),
        "/api/voz/chamadas/" + ligacao.chamada() + "/credenciais",
        Map.of("clienteId", ligacao.clienteAna(), "negociacao", ligacao.negociacao()));
  }

  private Ligacao chamadaAtiva() throws Exception {
    ContaDeTeste ana = ana();
    ContaDeTeste bia = bia();
    UUID clienteAna = UUID.randomUUID();
    String conexao = conectar(ana, bia).toString();
    UUID chamada =
        UUID.fromString(
            abrir(ana, "CONEXAO", conexao, clienteAna, 201).get("chamadaId").asString());
    String aceita =
        postar(
                bia,
                "/api/voz/chamadas/" + chamada + "/aceitar",
                Map.of("clienteId", UUID.randomUUID(), "negociacao", 0))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return new Ligacao(ana, clienteAna, chamada, json.readTree(aceita).get("negociacao").asLong());
  }

  private record Ligacao(ContaDeTeste ana, UUID clienteAna, UUID chamada, long negociacao) {}

  @TestConfiguration(proxyBeanMethods = false)
  @Primary
  static class CredenciaisFalsas implements CredenciaisTurn {

    volatile boolean foraDoAr;
    volatile Boolean geradaEmTransacao;

    @Override
    public IceServers gerar(UUID chamadaId, UUID nonce, Instant agora) {
      geradaEmTransacao = TransactionSynchronizationManager.isActualTransactionActive();
      if (foraDoAr) {
        throw CodigoVoz.VOZ_FORA_DO_AR.erro();
      }
      return new IceServers(
          List.of("turns:relay.invalid:443"), "usuario-CANARY", "credencial-CANARY", 14_400);
    }
  }
}
