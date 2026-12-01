package bipotheking.net.duora.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import com.interaso.webpush.VapidKeys;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** {@code /api/push}: chave pública, inscrição e remoção do navegador da sessão. */
class PushApiTest extends BancoDeTeste {

  static final String P256DH = base64(65);
  static final String AUTH = base64(16);

  @Autowired private ContasDeTeste contas;

  @Test
  void chavePublicaComPushDesligadoRecebe404PushIndisponivel() throws Exception {
    ContaDeTeste lia = contas.criarAtiva();

    mvc.perform(get("/api/push/chave-publica").cookie(cookieDe(lia)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("PUSH_INDISPONIVEL"));
  }

  @Test
  void inscreverComPushDesligadoRecebe404ENadaGrava() throws Exception {
    ContaDeTeste lia = contas.criarAtiva();

    inscrever(lia, endpoint("a"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("PUSH_INDISPONIVEL"));

    assertThat(endpointsDa(lia.id())).isEmpty();
  }

  @Test
  void removerComPushDesligadoContinuaIdempotente() throws Exception {
    ContaDeTeste lia = contas.criarAtiva();

    remover(lia, endpoint("ausente")).andExpect(status().isNoContent());
    remover(lia, endpoint("ausente")).andExpect(status().isNoContent());

    assertThat(endpointsDa(lia.id())).isEmpty();
  }

  @Test
  void semSessaoRecebe401() throws Exception {
    mvc.perform(
            put("/api/push/inscricao")
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo(endpoint("a"), P256DH, AUTH)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
  }

  @Test
  void semXDuoraNoPutRecebe403() throws Exception {
    ContaDeTeste lia = contas.criarAtiva();

    mvc.perform(
            put("/api/push/inscricao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo(endpoint("a"), P256DH, AUTH))
                .cookie(cookieDe(lia)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ORIGEM_RECUSADA"));

    assertThat(endpointsDa(lia.id())).isEmpty();
  }

  /**
   * Com o push ligado, num contexto próprio: o par VAPID é gerado na hora, nunca uma chave de
   * verdade.
   */
  @Nested
  class ComPushLigado {

    private static final VapidKeys VAPID = VapidKeys.generate();

    @Autowired private MockMvc mvcLigado;
    @Autowired private ContasDeTeste contasLigado;
    @Autowired private bipotheking.net.duora.web.RelogioDeTeste relogioLigado;

    @DynamicPropertySource
    static void ligarPush(DynamicPropertyRegistry propriedades) {
      propriedades.add("duora.push.habilitado", () -> "true");
      propriedades.add("duora.push.chave-publica", () -> chavePublica());
      propriedades.add("duora.push.chave-privada", () -> chavePrivada());
    }

    @Test
    void chavePublicaComPushLigado() throws Exception {
      ContaDeTeste lia = contasLigado.criarAtiva();

      mvcLigado
          .perform(get("/api/push/chave-publica").cookie(cookieDe(lia)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.chave").value(chavePublica()));
    }

    @Test
    void inscreverGrava204() throws Exception {
      ContaDeTeste lia = contasLigado.criarAtiva();

      inscrever(lia, endpoint("a")).andExpect(status().isNoContent());

      assertThat(endpointsDa(lia.id())).containsExactly(endpoint("a"));
    }

    @Test
    void mesmoEndpointNaoDuplicaERenova() throws Exception {
      ContaDeTeste lia = contasLigado.criarAtiva();
      inscrever(lia, endpoint("a")).andExpect(status().isNoContent());
      relogioLigado.avancar(Duration.ofDays(1));

      inscrever(lia, endpoint("a")).andExpect(status().isNoContent());

      assertThat(endpointsDa(lia.id())).containsExactly(endpoint("a"));
      assertThat(atualizadaEm(endpoint("a"))).isEqualTo(INICIO.plus(Duration.ofDays(1)));
    }

    @Test
    void endpointDeOutraContaPassaParaEsta() throws Exception {
      ContaDeTeste lia = contasLigado.criarAtiva();
      ContaDeTeste rui = contasLigado.criarAtiva();
      inscrever(lia, endpoint("a")).andExpect(status().isNoContent());

      inscrever(rui, endpoint("a")).andExpect(status().isNoContent());

      assertThat(endpointsDa(lia.id())).isEmpty();
      assertThat(endpointsDa(rui.id())).containsExactly(endpoint("a"));
    }

    @ParameterizedTest
    @CsvSource({
      "http://fcm.googleapis.com/fcm/send/a",
      "https://exemplo.com/push",
      "https://127.0.0.1/push",
      "https://fcm.googleapis.com:8443/fcm/send/a"
    })
    void endpointProibidoRecebe422ENadaGrava(String endpoint) throws Exception {
      ContaDeTeste lia = contasLigado.criarAtiva();

      inscrever(lia, endpoint)
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.codigo").value("INSCRICAO_INVALIDA"));

      assertThat(endpointsDa(lia.id())).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"64, 16", "66, 16", "65, 15", "65, 17"})
    void chavesForaDoTamanhoRecebem422(int bytesDoP256dh, int bytesDoAuth) throws Exception {
      ContaDeTeste lia = contasLigado.criarAtiva();

      inscrever(lia, endpoint("a"), base64(bytesDoP256dh), base64(bytesDoAuth))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.codigo").value("INSCRICAO_INVALIDA"));

      assertThat(endpointsDa(lia.id())).isEmpty();
    }

    @Test
    void sextaApagaAMaisAntiga() throws Exception {
      ContaDeTeste lia = contasLigado.criarAtiva();
      for (String sufixo : List.of("1", "2", "3", "4", "5", "6")) {
        inscrever(lia, endpoint(sufixo)).andExpect(status().isNoContent());
        relogioLigado.avancar(Duration.ofMinutes(1));
      }

      assertThat(endpointsDa(lia.id()))
          .containsExactlyInAnyOrder(
              endpoint("2"), endpoint("3"), endpoint("4"), endpoint("5"), endpoint("6"));
    }

    @Test
    void removerSoApagaADaConta() throws Exception {
      ContaDeTeste lia = contasLigado.criarAtiva();
      ContaDeTeste rui = contasLigado.criarAtiva();
      inscrever(lia, endpoint("a")).andExpect(status().isNoContent());
      inscrever(rui, endpoint("b")).andExpect(status().isNoContent());

      remover(lia, endpoint("b")).andExpect(status().isNoContent());
      remover(lia, endpoint("a")).andExpect(status().isNoContent());

      assertThat(endpointsDa(lia.id())).isEmpty();
      assertThat(endpointsDa(rui.id())).containsExactly(endpoint("b"));
    }

    private ResultActions inscrever(ContaDeTeste conta, String endpoint) throws Exception {
      return inscrever(conta, endpoint, P256DH, AUTH);
    }

    private ResultActions inscrever(ContaDeTeste conta, String endpoint, String p256dh, String auth)
        throws Exception {
      return mvcLigado.perform(
          put("/api/push/inscricao")
              .header(MesmaOrigem.CABECALHO, "1")
              .contentType(MediaType.APPLICATION_JSON)
              .content(corpo(endpoint, p256dh, auth))
              .cookie(cookieDe(conta)));
    }

    private ResultActions remover(ContaDeTeste conta, String endpoint) throws Exception {
      return mvcLigado.perform(
          delete("/api/push/inscricao")
              .header(MesmaOrigem.CABECALHO, "1")
              .contentType(MediaType.APPLICATION_JSON)
              .content("{\"endpoint\":\"" + endpoint + "\"}")
              .cookie(cookieDe(conta)));
    }

    private static String chavePublica() {
      return Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(VAPID.getApplicationServerKey());
    }

    /** O escalar da chave privada em 32 bytes, como o Coolify recebe. */
    private static String chavePrivada() {
      byte[] bruto = VAPID.getPrivateKey().getS().toByteArray();
      byte[] escalar = new byte[32];
      int copiar = Math.min(bruto.length, 32);
      System.arraycopy(bruto, bruto.length - copiar, escalar, 32 - copiar, copiar);
      return Base64.getUrlEncoder().withoutPadding().encodeToString(escalar);
    }
  }

  private ResultActions inscrever(ContaDeTeste conta, String endpoint) throws Exception {
    return inscrever(conta, endpoint, P256DH, AUTH);
  }

  private ResultActions inscrever(ContaDeTeste conta, String endpoint, String p256dh, String auth)
      throws Exception {
    return mvc.perform(
        put("/api/push/inscricao")
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(corpo(endpoint, p256dh, auth))
            .cookie(cookieDe(conta)));
  }

  private ResultActions remover(ContaDeTeste conta, String endpoint) throws Exception {
    return mvc.perform(
        delete("/api/push/inscricao")
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"endpoint\":\"" + endpoint + "\"}")
            .cookie(cookieDe(conta)));
  }

  private List<String> endpointsDa(ContaId conta) {
    return jdbc.sql("select endpoint from push_inscricao where conta_id = :conta")
        .param("conta", conta.valor())
        .query(String.class)
        .list();
  }

  private Instant atualizadaEm(String endpoint) {
    return jdbc.sql("select atualizada_em from push_inscricao where endpoint = :endpoint")
        .param("endpoint", endpoint)
        .query(OffsetDateTime.class)
        .single()
        .toInstant();
  }

  static String endpoint(String sufixo) {
    return "https://fcm.googleapis.com/fcm/send/" + sufixo;
  }

  private static String corpo(String endpoint, String p256dh, String auth) {
    return """
    {"endpoint":"%s","chaves":{"p256dh":"%s","auth":"%s"}}
    """
        .formatted(endpoint, p256dh, auth);
  }

  /** Base64url sem padding de {@code bytes} bytes quaisquer. */
  static String base64(int bytes) {
    byte[] valor = new byte[bytes];
    Arrays.fill(valor, (byte) 7);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(valor);
  }

  private static Cookie cookieDe(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
