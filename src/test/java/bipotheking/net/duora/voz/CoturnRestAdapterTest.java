package bipotheking.net.duora.voz;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class CoturnRestAdapterTest {
  private static final Instant AGORA = Instant.parse("2026-12-05T00:00:00.987654321Z");
  private static final UUID CHAMADA = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
  private static final UUID NONCE = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
  private static final String USERNAME = "1796429400:123e4567-e89b-12d3-a456-426614174000";
  private static final List<String> URLS =
      List.of("turn:127.0.0.1:3478?transport=udp", "turn:127.0.0.1:3478?transport=tcp");

  @Test
  void ttlTem600SegundosSemConsultarRelogioDaJvm() {
    IceServers resposta = adapter(segredo()).gerar(CHAMADA, NONCE, AGORA);
    assertEquals(600, resposta.ttlSegundos());
    assertTrue(
        USERNAME.equals(resposta.username()), "Username fora do contrato de instante recebido");
    assertEquals(URLS, resposta.urls());
  }

  @Test
  void hmacConfereComMacJavaIndependente() throws Exception {
    String segredo = segredo();
    IceServers resposta = adapter(segredo).gerar(CHAMADA, NONCE, AGORA);
    Mac oraculo = Mac.getInstance("HmacSHA1");
    oraculo.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
    byte[] esperado =
        Base64.getEncoder().encode(oraculo.doFinal(USERNAME.getBytes(StandardCharsets.UTF_8)));
    assertTrue(
        MessageDigest.isEqual(esperado, resposta.credential().getBytes(StandardCharsets.US_ASCII)),
        "Credencial diverge do oráculo independente");
  }

  @Test
  void usernameECredencialNaoIdentificamAChamada() {
    CredenciaisTurn adapter = adapter(segredo());
    IceServers a = adapter.gerar(CHAMADA, NONCE, AGORA);
    IceServers b =
        adapter.gerar(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"), NONCE, AGORA);
    assertTrue(a.username().equals(b.username()), "Username dependeu da identidade da chamada");
    assertTrue(
        a.credential().equals(b.credential()), "Credencial dependeu da identidade da chamada");
  }

  @Test
  void nonceNovoGeraOutraCredencial() {
    CredenciaisTurn adapter = adapter(segredo());
    IceServers a = adapter.gerar(CHAMADA, NONCE, AGORA);
    IceServers b = adapter.gerar(CHAMADA, UUID.randomUUID(), AGORA);
    assertFalse(a.username().equals(b.username()), "Nonce novo não mudou o username");
    assertFalse(a.credential().equals(b.credential()), "Nonce novo não mudou a credencial");
  }

  @Test
  void habilitadoComSegredoDe31CaracteresFalhaSemRevelarValor() {
    String curto = segredo().substring(0, 31);
    RuntimeException falha =
        assertThrows(RuntimeException.class, () -> new ConfiguracaoTurn(true, URLS, curto));
    assertFalse(String.valueOf(falha.getMessage()).contains(curto), "Diagnóstico revelou segredo");
  }

  @Test
  void desabilitadoNaoExigeSegredo() {
    ConfiguracaoTurn configuracao =
        assertDoesNotThrow(() -> new ConfiguracaoTurn(false, List.of(), null));
    assertFalse(configuracao.habilitado());
    contexto().run(c -> assertFalse(c.getBean(ConfiguracaoTurn.class).habilitado()));
  }

  @Test
  void configuracaoHabilitadaSemSegredoFalhaNoBinding() {
    contexto()
        .withPropertyValues("duora.turn.habilitado=true", "duora.turn.urls=" + URLS.getFirst())
        .run(c -> assertTrue(c.getStartupFailure() != null, "Boot aceitou TURN sem segredo"));
  }

  @Test
  void desabilitadoNaoEmiteCredencial() {
    CredenciaisTurn adapter = new CoturnRestAdapter(new ConfiguracaoTurn(false, List.of(), null));
    assertThrows(IllegalStateException.class, () -> adapter.gerar(CHAMADA, NONCE, AGORA));
  }

  @Test
  void configuracaoNaoRevelaSegredo() {
    String segredo = segredo();
    ConfiguracaoTurn config = new ConfiguracaoTurn(true, URLS, segredo);
    assertFalse(config.toString().contains(segredo), "Configuração revelou segredo");
  }

  @Test
  void dtoNaoRevelaUsuarioECredencial() {
    IceServers resposta = new IceServers(URLS, segredo(), segredo(), 600);
    assertFalse(resposta.toString().contains(resposta.credential()), "DTO revelou credencial");
    assertFalse(resposta.toString().contains(resposta.username()), "DTO revelou username");
  }

  @Test
  void segredoDe32CaracteresPermiteHabilitar() {
    assertDoesNotThrow(() -> new ConfiguracaoTurn(true, URLS, segredo().substring(0, 32)));
  }

  private static CoturnRestAdapter adapter(String segredo) {
    return new CoturnRestAdapter(new ConfiguracaoTurn(true, URLS, segredo));
  }

  private static ApplicationContextRunner contexto() {
    return new ApplicationContextRunner().withUserConfiguration(PropriedadesTurn.class);
  }

  private static String segredo() {
    byte[] bytes = new byte[32];
    new SecureRandom().nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(ConfiguracaoTurn.class)
  static class PropriedadesTurn {}
}
