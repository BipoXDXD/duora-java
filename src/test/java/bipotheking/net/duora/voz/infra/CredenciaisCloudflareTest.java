package bipotheking.net.duora.voz.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.voz.CodigoVoz;
import bipotheking.net.duora.voz.ConfiguracaoTurn.Cloudflare;
import bipotheking.net.duora.voz.IceServers;
import bipotheking.net.duora.web.ServidorHttpLento;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.support.HttpRequestWrapper;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class CredenciaisCloudflareTest {

  private static final String URL =
      "https://rtc.live.cloudflare.com/v1/turn/keys/chave-CANARY/credentials/generate-ice-servers";
  private static final String TOKEN = "token-CANARY";
  private static final Cloudflare CONFIGURACAO = new Cloudflare("chave-CANARY", TOKEN);

  private static final String RESPOSTA_REAL =
      """
      {
        "expiresAt": "2026-12-11T16:00:00Z",
        "iceServers": [
          {"urls": ["stun:stun.cloudflare.com:3478", "stun:stun.cloudflare.com:53"]},
          {
            "urls": [
              "turn:turn.cloudflare.com:3478?transport=udp",
              "turn:turn.cloudflare.com:3478?transport=tcp",
              "turn:turn.cloudflare.com:80?transport=tcp",
              "turns:turn.cloudflare.com:5349?transport=tcp",
              "turns:turn.cloudflare.com:443?transport=tcp",
              "turn:turn.cloudflare.com:443?transport=udp"
            ],
            "username": "usuario-CANARY",
            "credential": "credencial-CANARY"
          }
        ]
      }
      """;

  private final RestClient.Builder builder = comJsonEstritoDaAplicacao();
  private final MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
  private final CredenciaisCloudflare credenciais =
      new CredenciaisCloudflare(builder, CONFIGURACAO);

  @Test
  void pedeCredencialDe4HorasComOToken() {
    servidor
        .expect(requestTo(URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
        .andExpect(content().json("{\"ttl\": 14400}"))
        .andRespond(
            withStatus(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(RESPOSTA_REAL));

    assertThat(gerar().ttlSegundos()).isEqualTo(14_400);
    servidor.verify();
  }

  @Test
  void guardaSoServidoresTurnComCredencial() {
    responder(RESPOSTA_REAL);

    IceServers resposta = gerar();

    assertThat(resposta.urls())
        .hasSize(6)
        .allMatch(url -> url.startsWith("turn:") || url.startsWith("turns:"));
    assertThat(resposta.username()).isEqualTo("usuario-CANARY");
    assertThat(resposta.credential()).isEqualTo("credencial-CANARY");
  }

  @Test
  void descartaStunMisturadoNoMesmoServidor() {
    responder(
        """
        {"iceServers": [{"urls": ["stun:a:3478", "turns:a:443"], "username": "u", "credential": "c"}]}
        """);

    assertThat(gerar().urls()).containsExactly("turns:a:443");
  }

  @Test
  void aceitaUrlsComoTexto() {
    responder(
        """
        {"iceServers": [{"urls": "turn:a:3478", "username": "u", "credential": "c"}]}
        """);

    assertThat(gerar().urls()).containsExactly("turn:a:3478");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"iceServers\": null}",
        "{\"iceServers\": []}",
        "{\"iceServers\": [null]}",
        "{\"iceServers\": [{\"urls\": [\"stun:stun.cloudflare.com:3478\"]}]}",
        "{\"iceServers\": [{\"username\": \"u\", \"credential\": \"c\"}]}",
        "{\"iceServers\": [{\"urls\": [null], \"username\": \"u\", \"credential\": \"c\"}]}",
        "{\"iceServers\": [{\"urls\": [\"turn:a:3478\"], \"credential\": \"c\"}]}",
        "{\"iceServers\": [{\"urls\": [\"turn:a:3478\"], \"username\": \"u\", \"credential\": \" \"}]}"
      })
  void semServidorTurnEhFalha(String corpo) {
    responder(corpo);

    exigirForaDoAr();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "<html>", "[]", "{\"iceServers\": 7}"})
  void respostaInvalidaEhFalha(String corpo) {
    responder(corpo);

    exigirForaDoAr();
  }

  @Test
  void erro401EhFalha(CapturedOutput saida) {
    servidor.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

    exigirForaDoAr();
    assertThat(saida.getOut()).contains("WARN").contains("401");
  }

  @Test
  void erro500EhFalha() {
    servidor.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

    exigirForaDoAr();
  }

  @Test
  void tempoEsgotadoEhFalha(CapturedOutput saida) {
    servidor.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException()));

    exigirForaDoAr();
    assertThat(saida.getOut()).contains("WARN").contains("SocketTimeoutException");
  }

  @Test
  void respostaQueDemora10sViraFalhaEmMenosDe8s() {
    try (ServidorHttpLento lento = ServidorHttpLento.iniciar(Duration.ofSeconds(10))) {
      CredenciaisCloudflare comTimeouts =
          CredenciaisCloudflare.comTimeouts(desviandoPara(lento.uri()), CONFIGURACAO);

      long inicio = System.nanoTime();
      exigirForaDoAr(comTimeouts);

      assertThat(Duration.ofNanos(System.nanoTime() - inicio))
          .isBetween(Duration.ofSeconds(4), Duration.ofSeconds(8));
    }
  }

  @Test
  void logNaoMostraTokenNemCredencial(CapturedOutput saida) {
    LoggingSystem log = LoggingSystem.get(getClass().getClassLoader());
    log.setLogLevel("org.springframework.web", LogLevel.TRACE);
    try {
      servidor
          .expect(requestTo(URL))
          .andRespond(
              withStatus(HttpStatus.CREATED)
                  .contentType(MediaType.APPLICATION_JSON)
                  .body(RESPOSTA_REAL));
      servidor
          .expect(requestTo(URL))
          .andRespond(
              withStatus(HttpStatus.FORBIDDEN)
                  .contentType(MediaType.APPLICATION_JSON)
                  .body(RESPOSTA_REAL));
      servidor
          .expect(requestTo(URL))
          .andRespond(
              withStatus(HttpStatus.CREATED)
                  .contentType(MediaType.APPLICATION_JSON)
                  .body(RESPOSTA_REAL.replace("14", "x").replace("]", "")));

      gerar();
      exigirForaDoAr();
      exigirForaDoAr();
    } finally {
      log.setLogLevel("org.springframework.web", null);
    }

    assertThat(saida.getAll())
        .contains("WARN")
        .doesNotContain(TOKEN, "usuario-CANARY", "credencial-CANARY", "chave-CANARY");
  }

  @Test
  void registrosDaRespostaNaoMostramCredencial() {
    var servidorIce =
        new CredenciaisCloudflare.ServidorIce(
            List.of("turn:a:3478"), "usuario-CANARY", "credencial-CANARY");
    var resposta = new CredenciaisCloudflare.Resposta(List.of(servidorIce));

    assertThat(servidorIce.toString() + resposta).doesNotContain("CANARY");
  }

  private void responder(String corpo) {
    servidor
        .expect(requestTo(URL))
        .andRespond(
            withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(corpo));
  }

  private IceServers gerar() {
    return gerar(credenciais);
  }

  private static IceServers gerar(CredenciaisCloudflare credenciais) {
    return credenciais.gerar(
        UUID.randomUUID(), UUID.randomUUID(), Instant.parse("2026-12-11T12:00:00Z"));
  }

  private void exigirForaDoAr() {
    exigirForaDoAr(credenciais);
  }

  private static void exigirForaDoAr(CredenciaisCloudflare credenciais) {
    ErroDeNegocio erro = catchThrowableOfType(ErroDeNegocio.class, () -> gerar(credenciais));
    assertThat(erro).isNotNull();
    assertThat(erro.codigo()).isEqualTo(CodigoVoz.VOZ_FORA_DO_AR);
  }

  private static RestClient.Builder comJsonEstritoDaAplicacao() {
    JsonMapper estrito =
        JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    return RestClient.builder()
        .configureMessageConverters(conversores ->
            conversores
                .registerDefaults()
                .withJsonConverter(new JacksonJsonHttpMessageConverter(estrito)));
  }

  private static RestClient.Builder desviandoPara(URI destino) {
    return RestClient.builder()
        .requestInterceptor((pedido, corpo, execucao) ->
            execucao.execute(
                new HttpRequestWrapper(pedido) {
                  @Override
                  public URI getURI() {
                    return destino;
                  }
                },
                corpo));
  }
}
