package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.DuoraApplication;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeInstanciasDeTeste;
import bipotheking.net.duora.web.RelogioDeTeste;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ReinicioDoEncontroTest {
  private static final Instant INICIO = Instant.parse("2026-12-01T12:00:00Z");
  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  private static BancoDeInstanciasDeTeste banco;
  private static final List<String> esquemas = new ArrayList<>();

  @BeforeAll
  static void iniciarBanco() {
    banco = BancoDeInstanciasDeTeste.iniciar();
  }

  @AfterAll
  static void encerrarBanco() {
    if (banco != null) {
      try {
        esquemas.forEach(banco::removerEsquema);
      } finally {
        banco.close();
      }
    }
  }

  @Test
  void encontroVoltaComPecasVersaoETempo() throws Exception {
    String esquema = criarEsquema();
    RelogioDeTeste relogio = new RelogioDeTeste(INICIO);
    String encontroId;
    ContaDeTeste ana;
    ContaDeTeste bia;

    String cenario;
    try (Instancia app1 = new Instancia(esquema, relogio)) {
      ana = app1.contas().criar("Ana", NASCIMENTO);
      bia = app1.contas().criar("Bia", NASCIMENTO);
      encontroId = app1.pares().parear(ana, bia);
      HttpResponse<String> getAna = app1.get("/api/encontro", ana.cookie());
      assertThat(getAna.statusCode()).isEqualTo(200);
      cenario = app1.json().readTree(getAna.body()).path("cenario").asString();
      String pecaA = "praia".equals(cenario) ? "cadeira" : "telescopio";
      String pecaB = "praia".equals(cenario) ? "fogueira" : "banco";
      assertThat(app1.get("/api/encontro", bia.cookie()).statusCode()).isEqualTo(200);
      assertThat(
              app1.post(
                      "/api/encontro/pecas",
                      ana.cookie(),
                      Map.of("peca", pecaA, "lugar", "C1", "versaoEsperada", 0))
                  .statusCode())
          .isEqualTo(200);
      assertThat(
              app1.post(
                      "/api/encontro/pecas",
                      bia.cookie(),
                      Map.of("peca", pecaB, "lugar", "C2", "versaoEsperada", 1))
                  .statusCode())
          .isEqualTo(200);
    }

    relogio.avancar(Duration.ofMinutes(10));

    try (Instancia app2 = new Instancia(esquema, relogio)) {
      String pecaA = "praia".equals(cenario) ? "cadeira" : "telescopio";
      String pecaB = "praia".equals(cenario) ? "fogueira" : "banco";
      String lateralA = "praia".equals(cenario) ? "guarda-sol" : "manta";
      HttpResponse<String> respostaAna = app2.get("/api/encontro", ana.cookie());
      assertThat(respostaAna.statusCode()).isEqualTo(200);
      JsonNode visao = app2.json().readTree(respostaAna.body());
      assertThat(visao.path("encontroId").asString()).isEqualTo(encontroId);
      assertThat(visao.path("versao").asLong()).isEqualTo(2);
      assertThat(lugarDaPeca(visao, pecaA)).isEqualTo("C1");
      assertThat(lugarDaPeca(visao, pecaB)).isEqualTo("C2");
      Instant terminaEm =
          app2.jdbc()
              .sql("select termina_em from encontro where id = :id")
              .param("id", UUID.fromString(encontroId))
              .query((rs, linha) -> rs.getObject(1, OffsetDateTime.class).toInstant())
              .single();
      assertThat(terminaEm).isEqualTo(INICIO.plus(Duration.ofMinutes(30)));
      assertThat(
              app2.post(
                      "/api/encontro/pecas",
                      ana.cookie(),
                      Map.of("peca", lateralA, "lugar", "L1", "versaoEsperada", 2))
                  .statusCode())
          .isEqualTo(200);
    }
  }

  @Test
  void encontroVencidoDuranteAParadaVaiADecisao() throws Exception {
    String esquema = criarEsquema();
    RelogioDeTeste relogio = new RelogioDeTeste(INICIO);
    String encontroId;
    ContaDeTeste ana;
    ContaDeTeste bia;

    try (Instancia app1 = new Instancia(esquema, relogio)) {
      ana = app1.contas().criar("Ana", NASCIMENTO);
      bia = app1.contas().criar("Bia", NASCIMENTO);
      encontroId = app1.pares().parear(ana, bia);
      HttpResponse<String> getAna = app1.get("/api/encontro", ana.cookie());
      assertThat(getAna.statusCode()).isEqualTo(200);
      String cenario = app1.json().readTree(getAna.body()).path("cenario").asString();
      String pecaA = "praia".equals(cenario) ? "cadeira" : "telescopio";
      assertThat(app1.get("/api/encontro", bia.cookie()).statusCode()).isEqualTo(200);
      assertThat(
              app1.post(
                      "/api/encontro/pecas",
                      ana.cookie(),
                      Map.of("peca", pecaA, "lugar", "C1", "versaoEsperada", 0))
                  .statusCode())
          .isEqualTo(200);
    }

    relogio.avancar(Duration.ofMinutes(31));

    try (Instancia app2 = new Instancia(esquema, relogio)) {
      String motivo =
          app2.jdbc()
              .sql("select motivo from encontro where id = :id and encerrado_em is not null")
              .param("id", UUID.fromString(encontroId))
              .query(String.class)
              .single();
      assertThat(motivo).isEqualTo("TEMPO_ESGOTADO");
      int ativos =
          app2.jdbc()
              .sql("select count(*) from participante_encontro where encontro_id = :id and ativo")
              .param("id", UUID.fromString(encontroId))
              .query(Integer.class)
              .single();
      assertThat(ativos).isZero();
      assertThat(app2.get("/api/encontro", ana.cookie()).statusCode()).isEqualTo(204);
      assertThat(app2.get("/api/encontro", bia.cookie()).statusCode()).isEqualTo(204);
    }
  }

  @Test
  void consultaNaoGrava() throws Exception {
    String esquema = criarEsquema();
    RelogioDeTeste relogio = new RelogioDeTeste(INICIO);

    try (Instancia app = new Instancia(esquema, relogio)) {
      ContaDeTeste ana = app.contas().criar("Ana", NASCIMENTO);
      ContaDeTeste bia = app.contas().criar("Bia", NASCIMENTO);
      String encontroId = app.pares().parear(ana, bia);
      long versaoAntes =
          app.jdbc()
              .sql("select versao from encontro where id = :id")
              .param("id", UUID.fromString(encontroId))
              .query(Long.class)
              .single();
      String xminAntes =
          app.jdbc()
              .sql("select xmin::text from encontro where id = :id")
              .param("id", UUID.fromString(encontroId))
              .query(String.class)
              .single();

      for (int i = 0; i < 10; i++) {
        assertThat(app.get("/api/encontro", ana.cookie()).statusCode()).isEqualTo(200);
      }

      long versaoDepois =
          app.jdbc()
              .sql("select versao from encontro where id = :id")
              .param("id", UUID.fromString(encontroId))
              .query(Long.class)
              .single();
      String xminDepois =
          app.jdbc()
              .sql("select xmin::text from encontro where id = :id")
              .param("id", UUID.fromString(encontroId))
              .query(String.class)
              .single();
      assertThat(versaoDepois).isEqualTo(versaoAntes);
      assertThat(xminDepois).isEqualTo(xminAntes);
    }
  }

  private static String criarEsquema() {
    String esquema = banco.criarEsquema("reinicio");
    esquemas.add(esquema);
    return esquema;
  }

  private static String lugarDaPeca(JsonNode visao, String peca) {
    for (JsonNode item : visao.path("pecas")) {
      if (peca.equals(item.path("peca").asString())) {
        return item.path("lugar").asString();
      }
    }
    throw new AssertionError("Peça não encontrada: " + peca);
  }

  @TestConfiguration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @ComponentScan(
      basePackageClasses = DuoraApplication.class,
      excludeFilters = {
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = DuoraApplication.class),
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = SoProducao.class)
      })
  @Import({ContasDeTeste.class, EncontrosDeTeste.class})
  static class Aplicacao {}

  public static final class SoProducao implements TypeFilter {
    private static final String ORIGEM =
        DuoraApplication.class.getProtectionDomain().getCodeSource().getLocation().toExternalForm();

    @Override
    public boolean match(MetadataReader leitor, MetadataReaderFactory fabrica) throws IOException {
      return !leitor.getResource().getURL().toExternalForm().startsWith(ORIGEM);
    }
  }

  private static final class Instancia implements AutoCloseable {
    private final ConfigurableApplicationContext contexto;
    private final HttpClient http;

    Instancia(String esquema, RelogioDeTeste relogio) {
      Map<String, Object> props =
          new HashMap<>(
              Map.ofEntries(
                  Map.entry("spring.main.banner-mode", "off"),
                  Map.entry("spring.docker.compose.enabled", false),
                  Map.entry("server.port", 0),
                  Map.entry("server.address", "127.0.0.1"),
                  Map.entry("spring.datasource.url", banco.url()),
                  Map.entry("spring.datasource.hikari.maximum-pool-size", 4),
                  Map.entry("spring.datasource.hikari.minimum-idle", 0),
                  Map.entry("spring.datasource.hikari.schema", esquema),
                  Map.entry(
                      "spring.datasource.hikari.data-source-properties.currentSchema", esquema),
                  Map.entry("spring.flyway.default-schema", esquema),
                  Map.entry("spring.flyway.schemas", esquema),
                  Map.entry("spring.flyway.create-schemas", false),
                  Map.entry("duora.agendamentos.habilitados", false),
                  Map.entry("duora.cenarios.abertura.maximo", "PT0S"),
                  Map.entry("duora.verificacao.provedor", "falso"),
                  Map.entry("duora.verificacao.documento.provedor", "falso"),
                  Map.entry("duora.imagens.dir", "target/dados-teste/imagens-reinicio")));
      if (banco.usuario() != null) props.put("spring.datasource.username", banco.usuario());
      if (banco.senha() != null) props.put("spring.datasource.password", banco.senha());
      if (banco.driver() != null) props.put("spring.datasource.driver-class-name", banco.driver());
      contexto =
          new SpringApplicationBuilder(Aplicacao.class)
              .web(WebApplicationType.SERVLET)
              .registerShutdownHook(false)
              .properties(props)
              .initializers(app -> {
                app.getEnvironment()
                    .getPropertySources()
                    .addFirst(new MapPropertySource("reinicio", props));
                GenericApplicationContext g = (GenericApplicationContext) app;
                g.registerBean(
                    "clockDeTeste", Clock.class, () -> relogio, def -> def.setPrimary(true));
                g.registerBean(
                    "tempoDeTeste",
                    TempoDasSalas.class,
                    () -> relogio::instant,
                    def -> def.setPrimary(true));
              })
              .run();
      http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    ContasDeTeste contas() {
      return contexto.getBean(ContasDeTeste.class);
    }

    EncontrosDeTeste pares() {
      return contexto.getBean(EncontrosDeTeste.class);
    }

    JdbcClient jdbc() {
      return contexto.getBean(JdbcClient.class);
    }

    JsonMapper json() {
      return contexto.getBean(JsonMapper.class);
    }

    HttpResponse<String> get(String caminho, String cookie) throws Exception {
      HttpRequest pedido =
          HttpRequest.newBuilder(uri(caminho))
              .header("Cookie", cookie)
              .timeout(Duration.ofSeconds(10))
              .GET()
              .build();
      return http.send(pedido, HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> post(String caminho, String cookie, Object corpo) throws Exception {
      HttpRequest pedido =
          HttpRequest.newBuilder(uri(caminho))
              .header("Cookie", cookie)
              .header("Origin", uri("").toString())
              .header("Sec-Fetch-Site", "same-origin")
              .header("X-Duora", "1")
              .header("Content-Type", "application/json")
              .timeout(Duration.ofSeconds(10))
              .POST(HttpRequest.BodyPublishers.ofString(json().writeValueAsString(corpo)))
              .build();
      return http.send(pedido, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String caminho) {
      int porta = ((WebServerApplicationContext) contexto).getWebServer().getPort();
      return URI.create("http://127.0.0.1:" + porta + caminho);
    }

    @Override
    public void close() {
      try {
        http.shutdownNow();
      } finally {
        contexto.close();
      }
    }
  }
}
