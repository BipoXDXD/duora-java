package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.voz.CodigoVoz;
import bipotheking.net.duora.voz.ConfiguracaoTurn;
import bipotheking.net.duora.voz.CredenciaisTurn;
import bipotheking.net.duora.voz.IceServers;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Credenciais do Cloudflare Realtime TURN. Falha fechada: sem um servidor TURN com usuário e
 * credencial, a voz está fora do ar. Uma tentativa só, e o log nunca leva token nem credencial.
 */
final class CredenciaisCloudflare implements CredenciaisTurn {

  private static final Logger LOG = LoggerFactory.getLogger(CredenciaisCloudflare.class);

  private static final String URL =
      "https://rtc.live.cloudflare.com/v1/turn/keys/{chaveId}/credentials/generate-ice-servers";

  /** Cobre uma conversa longa; quem passar disso renova ao reconectar. */
  private static final long TTL_SEGUNDOS = Duration.ofHours(4).toSeconds();

  private static final Duration TIMEOUT_DE_CONEXAO = Duration.ofSeconds(3);
  private static final Duration TIMEOUT_DE_LEITURA = Duration.ofSeconds(5);

  private final RestClient cliente;
  private final String chaveId;
  private final String token;

  /** Usa o builder como veio: os testes o ligam a um {@code MockRestServiceServer}. */
  CredenciaisCloudflare(RestClient.Builder builder, ConfiguracaoTurn.Cloudflare configuracao) {
    this.cliente = builder.build();
    this.chaveId = Objects.requireNonNull(configuracao.chaveId(), "chaveId");
    this.token = Objects.requireNonNull(configuracao.token(), "token");
  }

  /** A instância de produção: fábrica HTTP com conexão de 3 s e leitura de 5 s. */
  static CredenciaisCloudflare comTimeouts(
      RestClient.Builder builder, ConfiguracaoTurn.Cloudflare configuracao) {
    HttpClientSettings timeouts =
        HttpClientSettings.defaults()
            .withConnectTimeout(TIMEOUT_DE_CONEXAO)
            .withReadTimeout(TIMEOUT_DE_LEITURA);
    return new CredenciaisCloudflare(
        builder.requestFactory(ClientHttpRequestFactoryBuilder.jdk().build(timeouts)),
        configuracao);
  }

  /** O prazo é contado pelo Cloudflare; chamada, nonce e instante não saem daqui. */
  @Override
  public IceServers gerar(UUID chamadaId, UUID nonce, Instant agora) {
    Resposta resposta;
    try {
      resposta =
          cliente
              .post()
              .uri(URL, chaveId)
              .headers(cabecalhos -> cabecalhos.setBearerAuth(token))
              .contentType(MediaType.APPLICATION_JSON)
              .body(Map.of("ttl", TTL_SEGUNDOS))
              .retrieve()
              .body(Resposta.class);
    } catch (RestClientResponseException e) {
      throw foraDoAr("status " + e.getStatusCode().value());
    } catch (RestClientException e) {
      throw foraDoAr(e.getMostSpecificCause().getClass().getSimpleName());
    }
    return servidorTurn(resposta).orElseThrow(() -> foraDoAr("resposta sem servidor TURN"));
  }

  private static Optional<IceServers> servidorTurn(@Nullable Resposta resposta) {
    if (resposta == null || resposta.iceServers() == null) {
      return Optional.empty();
    }
    return resposta.iceServers().stream()
        .filter(Objects::nonNull)
        .flatMap(servidor -> servidor.comoTurn().stream())
        .findFirst();
  }

  private static ErroDeNegocio foraDoAr(String motivo) {
    LOG.warn("Cloudflare TURN não emitiu credencial ({}): voz fora do ar", motivo);
    return CodigoVoz.VOZ_FORA_DO_AR.erro();
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Resposta(@Nullable List<@Nullable ServidorIce> iceServers) {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  record ServidorIce(
      @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
          @Nullable List<@Nullable String> urls,
      @Nullable String username,
      @Nullable String credential) {

    Optional<IceServers> comoTurn() {
      if (urls == null
          || username == null
          || username.isBlank()
          || credential == null
          || credential.isBlank()) {
        return Optional.empty();
      }
      List<String> turn =
          urls.stream()
              .filter(Objects::nonNull)
              .filter(url -> url.startsWith("turn:") || url.startsWith("turns:"))
              .toList();
      return turn.isEmpty()
          ? Optional.empty()
          : Optional.of(new IceServers(turn, username, credential, TTL_SEGUNDOS));
    }

    @Override
    public String toString() {
      return "ServidorIce[urls=" + (urls == null ? 0 : urls.size()) + ", credencial=***]";
    }
  }
}
