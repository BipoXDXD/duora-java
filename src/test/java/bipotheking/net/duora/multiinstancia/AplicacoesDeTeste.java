package bipotheking.net.duora.multiinstancia;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.DuoraApplication;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.EntregaDeEventos;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import bipotheking.net.duora.eventos.web.StreamsSse;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Dois processos lógicos completos; somente PostgreSQL e o catálogo imutável são comuns. */
final class AplicacoesDeTeste implements AutoCloseable {
  static final Duration ESPERA = Duration.ofSeconds(10);
  private final String schema = "duora_multi_" + UUID.randomUUID().toString().replace("-", "");
  private final Path arquivos;
  private final ConfigurableApplicationContext administrador;
  private final JdbcClient administracao;
  private final Map<String, Object> conexao;
  private final List<ClienteSse> clientes = new CopyOnWriteArrayList<>();
  private @Nullable No a;
  private @Nullable No b;

  AplicacoesDeTeste() throws IOException {
    arquivos = Files.createTempDirectory("duora-multi-http-");
    // ConfigData resolve a URL efetiva, inclusive SPRING_DATASOURCE_* do CI. Não há API Docker.
    administrador =
        iniciar(
            Banco.class,
            WebApplicationType.NONE,
            Map.of(
                "spring.main.banner-mode",
                "off",
                "spring.docker.compose.enabled",
                false,
                "spring.datasource.hikari.maximum-pool-size",
                1,
                "spring.datasource.hikari.minimum-idle",
                0));
    administracao = JdbcClient.create(administrador.getBean(HikariDataSource.class));
    HikariDataSource origem = administrador.getBean(HikariDataSource.class);
    conexao = new HashMap<>();
    conexao.put("spring.datasource.url", origem.getJdbcUrl());
    if (origem.getUsername() != null)
      conexao.put("spring.datasource.username", origem.getUsername());
    if (origem.getPassword() != null)
      conexao.put("spring.datasource.password", origem.getPassword());
    if (origem.getDriverClassName() != null)
      conexao.put("spring.datasource.driver-class-name", origem.getDriverClassName());
    try {
      administracao.sql("create schema " + schema).update();
      a = novoNo("a");
      b = novoNo("b");
      verificarIsolamento();
    } catch (RuntimeException | Error falha) {
      close();
      throw falha;
    }
  }

  No a() {
    return java.util.Objects.requireNonNull(a);
  }

  No b() {
    return java.util.Objects.requireNonNull(b);
  }

  void reiniciarA() {
    No antigo = a();
    antigo.close();
    a = null;
    a = novoNo("a-reiniciado");
    assertThat(a().contexto).isNotSameAs(antigo.contexto);
    verificarIsolamento();
  }

  void pararA() {
    a().close();
    a = null;
  }

  void iniciarA() {
    assertThat(a).isNull();
    a = novoNo("a-reiniciado");
    verificarIsolamento();
  }

  private No novoNo(String nome) {
    Map<String, Object> propriedades = new HashMap<>(conexao);
    propriedades.putAll(
        Map.ofEntries(
            Map.entry("spring.application.name", "duora-multi-" + nome),
            Map.entry("server.port", 0),
            Map.entry("server.address", "127.0.0.1"),
            Map.entry("spring.docker.compose.enabled", false),
            Map.entry("spring.main.banner-mode", "off"),
            Map.entry("spring.datasource.hikari.maximum-pool-size", 10),
            Map.entry("spring.datasource.hikari.minimum-idle", 0),
            Map.entry("spring.datasource.hikari.schema", schema),
            Map.entry("spring.datasource.hikari.data-source-properties.currentSchema", schema),
            Map.entry("spring.datasource.hikari.pool-name", "multi-" + nome),
            Map.entry(
                "spring.datasource.hikari.data-source-properties.ApplicationName",
                "duora-multi-" + nome),
            Map.entry("spring.flyway.default-schema", schema),
            Map.entry("spring.flyway.schemas", schema),
            Map.entry("spring.flyway.create-schemas", false),
            Map.entry("duora.imagens.dir", arquivos.resolve(nome).toString()),
            Map.entry("duora.agendamentos.habilitados", false)));
    return new No(iniciar(Aplicacao.class, WebApplicationType.SERVLET, propriedades));
  }

  private static ConfigurableApplicationContext iniciar(
      Class<?> fonte, WebApplicationType tipo, Map<String, Object> propriedades) {
    return new SpringApplicationBuilder(fonte)
        .web(tipo)
        .initializers(contexto ->
            contexto
                .getEnvironment()
                .getPropertySources()
                .addFirst(new MapPropertySource("fixture-http", propriedades)))
        .run();
  }

  void verificarIsolamento() {
    No primeiro = a();
    No segundo = b();
    assertThat(primeiro.porta()).isNotEqualTo(segundo.porta());
    for (Class<?> tipo :
        List.of(
            HikariDataSource.class,
            PlatformTransactionManager.class,
            AberturaDeEncontro.class,
            EntregaDeEventos.class,
            RepositorioDeStreams.class,
            TaskScheduler.class)) {
      assertThat(primeiro.contexto.getBean(tipo))
          .as(tipo.getSimpleName())
          .isNotSameAs(segundo.contexto.getBean(tipo));
    }
    for (No no : List.of(primeiro, segundo)) {
      assertThat(no.contexto.getBeansOfType(EntregaDeEventos.class)).hasSize(1);
      assertThat(no.contexto.getBean(EntregaDeEventos.class)).isExactlyInstanceOf(StreamsSse.class);
      assertThat(AopUtils.getTargetClass(no.contexto.getBean(AberturaDeEncontro.class)).getName())
          .isEqualTo("bipotheking.net.duora.room.PonteDeEncontros");
      assertThat(AopUtils.getTargetClass(no.contexto.getBean(RepositorioDeStreams.class)).getName())
          .isEqualTo("bipotheking.net.duora.eventos.infra.StreamsJdbc");
      assertThat(no.contexto.getBean(Clock.class).getClass().getName())
          .startsWith("java.time.Clock$");
      assertThat(no.jdbc.sql("select current_schema()").query(String.class).single())
          .isEqualTo(schema);
      assertThat(
              no.jdbc
                  .sql("select max(version::int) from flyway_schema_history where success")
                  .query(Long.class)
                  .single())
          .isEqualTo(57);
      assertThat(
              no.contexto.getEnvironment().getProperty("duora.eventos.coordenacao", Duration.class))
          .isEqualTo(Duration.ofSeconds(1));
      assertThat(no.contexto.getEnvironment().getProperty("duora.eventos.lease", Duration.class))
          .isEqualTo(Duration.ofSeconds(5));
      assertThat(no.contexto.getBean(HikariDataSource.class).getConnectionTimeout()).isEqualTo(500);
    }
  }

  ClienteSse stream(No no, String cookie) throws IOException, InterruptedException {
    return stream(no, cookie, Map.of());
  }

  ClienteSse stream(No no, String cookie, Map<String, String> extras)
      throws IOException, InterruptedException {
    ClienteSse cliente = new ClienteSse(no.uri("/api/eventos"), cookie, extras);
    clientes.add(cliente);
    return cliente;
  }

  void fecharClientes() {
    clientes.forEach(ClienteSse::close);
    clientes.clear();
  }

  @Override
  public void close() {
    fecharClientes();
    try {
      if (a != null) a.close();
    } finally {
      try {
        if (b != null) b.close();
      } finally {
        try {
          administracao.sql("drop schema if exists " + schema + " cascade").update();
        } finally {
          administrador.close();
          try (Stream<Path> caminhos = Files.walk(arquivos)) {
            for (Path caminho : caminhos.sorted(Comparator.reverseOrder()).toList())
              Files.deleteIfExists(caminho);
          } catch (IOException falha) {
            throw new java.io.UncheckedIOException(falha);
          }
        }
      }
    }
  }

  @Configuration(proxyBeanMethods = false)
  @Import(DataSourceAutoConfiguration.class)
  static class Banco {}

  @Configuration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @ComponentScan(
      basePackageClasses = DuoraApplication.class,
      excludeFilters = {
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = DuoraApplication.class),
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = ForaDaAplicacao.class)
      })
  @Import(ContasDeTeste.class)
  static class Aplicacao {}

  /** Impede inclusive @TestConfiguration/@Component dos outros testes de entrar no scan. */
  public static final class ForaDaAplicacao implements TypeFilter {
    private static final String ORIGEM =
        DuoraApplication.class.getProtectionDomain().getCodeSource().getLocation().toExternalForm();

    @Override
    public boolean match(MetadataReader leitor, MetadataReaderFactory fabrica) throws IOException {
      return !leitor.getResource().getURL().toExternalForm().startsWith(ORIGEM);
    }
  }

  static final class No implements AutoCloseable {
    final ConfigurableApplicationContext contexto;
    final JdbcClient jdbc;
    final JsonMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(ESPERA).build();

    No(ConfigurableApplicationContext contexto) {
      this.contexto = contexto;
      jdbc = contexto.getBean(JdbcClient.class);
      json = contexto.getBean(JsonMapper.class);
    }

    int porta() {
      return ((WebServerApplicationContext) contexto).getWebServer().getPort();
    }

    URI uri(String caminho) {
      return URI.create("http://127.0.0.1:" + porta() + caminho);
    }

    ContasDeTeste contas() {
      return contexto.getBean(ContasDeTeste.class);
    }

    Resposta pedir(String metodo, String caminho, String cookie, @Nullable Object corpo)
        throws IOException, InterruptedException {
      return pedir(metodo, caminho, cookie, corpo, Map.of());
    }

    Resposta pedir(
        String metodo,
        String caminho,
        String cookie,
        @Nullable Object corpo,
        Map<String, String> extras)
        throws IOException, InterruptedException {
      HttpRequest.Builder pedido =
          HttpRequest.newBuilder(uri(caminho))
              .timeout(ESPERA)
              .header("Origin", uri("").toString())
              .header("Sec-Fetch-Site", "same-origin");
      if (!cookie.isEmpty()) pedido.header("Cookie", cookie);
      if (!metodo.equals("GET")) pedido.header("X-Duora", "1");
      extras.forEach(pedido::setHeader);
      if (corpo == null) pedido.method(metodo, HttpRequest.BodyPublishers.noBody());
      else
        pedido
            .header("Content-Type", "application/json")
            .method(metodo, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(corpo)));
      return new Resposta(http.send(pedido.build(), HttpResponse.BodyHandlers.ofString()), json);
    }

    void publicar(bipotheking.net.duora.conta.ContaId conta, String nome, Object dados) {
      contexto
          .getBean(TransactionTemplate.class)
          .executeWithoutResult(
              _ -> contexto.getBean(CanalDeEventos.class).publicar(conta, new Evento(nome, dados)));
    }

    UUID instancia(bipotheking.net.duora.conta.ContaId conta) {
      return jdbc.sql(
              "select distinct instancia_id from stream_sse where conta_id = :conta and not"
                  + " substituido")
          .param("conta", conta.valor())
          .query(UUID.class)
          .single();
    }

    @Override
    public void close() {
      contexto.close();
      http.close();
    }
  }

  static final class Resposta {
    private final HttpResponse<String> resposta;
    private final JsonMapper json;

    Resposta(HttpResponse<String> resposta, JsonMapper json) {
      this.resposta = resposta;
      this.json = json;
    }

    Resposta status(int esperado) {
      assertThat(resposta.statusCode()).isEqualTo(esperado);
      return this;
    }

    JsonNode corpo() {
      return json.readTree(resposta.body());
    }

    String texto() {
      return resposta.body();
    }

    String cabecalho(String nome) {
      return resposta.headers().firstValue(nome).orElseThrow();
    }

    String assento() {
      return resposta.headers().allValues("Set-Cookie").stream()
          .map(valor -> valor.split(";", 2)[0])
          .filter(valor -> valor.startsWith("duora_assento="))
          .findFirst()
          .orElseThrow();
    }

    @Override
    public String toString() {
      return "Resposta[status=" + resposta.statusCode() + "]";
    }
  }

  record Bloco(@Nullable String evento, @Nullable String id, @Nullable String dados) {
    @Override
    public String toString() {
      return "Bloco[evento=" + evento + ", id=" + id + "]";
    }
  }

  /** Transporte extraído do ClienteSse de EventosApiTest, sem acesso aos serviços dos nós. */
  static final class ClienteSse implements AutoCloseable {
    private final HttpClient http = HttpClient.newHttpClient();
    private final Stream<String> linhas;
    private final BlockingQueue<Bloco> fila = new LinkedBlockingQueue<>();
    private final List<Bloco> recebidos = new CopyOnWriteArrayList<>();
    private final CountDownLatch fim = new CountDownLatch(1);
    private final int status;

    ClienteSse(URI uri, String cookie, Map<String, String> extras)
        throws IOException, InterruptedException {
      HttpRequest.Builder pedido =
          HttpRequest.newBuilder(uri)
              .header("Accept", "text/event-stream")
              .header("Cookie", cookie)
              .timeout(ESPERA)
              .GET();
      extras.forEach(pedido::setHeader);
      HttpResponse<Stream<String>> resposta =
          http.send(pedido.build(), HttpResponse.BodyHandlers.ofLines());
      status = resposta.statusCode();
      linhas = resposta.body();
      Thread.ofVirtual().name("cliente-http-sse").start(this::ler);
    }

    int status() {
      return status;
    }

    List<Bloco> recebidos() {
      return List.copyOf(recebidos);
    }

    Bloco esperar(Predicate<Bloco> filtro) throws InterruptedException {
      long limite = System.nanoTime() + ESPERA.toNanos();
      while (true) {
        long restante = limite - System.nanoTime();
        Bloco bloco = restante > 0 ? fila.poll(restante, TimeUnit.NANOSECONDS) : null;
        assertThat(bloco).as("envelope SSE esperado antes do prazo").isNotNull();
        if (filtro.test(java.util.Objects.requireNonNull(bloco))) return bloco;
      }
    }

    Bloco evento(String nome) throws InterruptedException {
      return esperar(bloco -> nome.equals(bloco.evento()));
    }

    void fimAntesDe(long limite) throws InterruptedException {
      long restante = limite - System.nanoTime();
      assertThat(restante > 0 && fim.await(restante, TimeUnit.NANOSECONDS))
          .as("transporte fechado antes do prazo")
          .isTrue();
    }

    private void ler() {
      try {
        List<String> bloco = new ArrayList<>();
        linhas.forEach(linha -> {
          if (linha.isEmpty()) {
            String evento = null;
            String id = null;
            StringBuilder dados = new StringBuilder();
            for (String campo : bloco) {
              if (campo.startsWith("event:")) evento = campo.substring(6).stripLeading();
              if (campo.startsWith("id:")) id = campo.substring(3).stripLeading();
              if (campo.startsWith("data:")) {
                if (!dados.isEmpty()) dados.append('\n');
                dados.append(campo.substring(5).stripLeading());
              }
            }
            if (!bloco.isEmpty()) {
              Bloco recebido = new Bloco(evento, id, dados.isEmpty() ? null : dados.toString());
              recebidos.add(recebido);
              fila.add(recebido);
            }
            bloco.clear();
          } else bloco.add(linha);
        });
      } catch (java.io.UncheckedIOException | IllegalStateException ignorada) {
        // O fechamento do cliente interrompe a leitura de transporte, sem descartar blocos já
        // lidos.
      } finally {
        fim.countDown();
      }
    }

    @Override
    public void close() {
      http.shutdownNow();
      linhas.close();
    }
  }
}
