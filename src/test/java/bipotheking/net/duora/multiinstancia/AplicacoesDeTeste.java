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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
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
  private @Nullable ConfigurableApplicationContext administrador;
  private @Nullable JdbcClient administracao;
  private final Map<String, Object> conexao = new HashMap<>();
  private boolean fechada;
  private boolean schemaCriado;
  private final List<ClienteSse> clientes = new CopyOnWriteArrayList<>();
  private final List<ConfigurableApplicationContext> contextosHttp = new CopyOnWriteArrayList<>();
  private final Set<String> sessoesDosClientes = ConcurrentHashMap.newKeySet();
  private @Nullable No a;
  private @Nullable No b;

  AplicacoesDeTeste() throws IOException {
    Path projeto =
        Path.of(System.getProperty("basedir", System.getProperty("user.dir"))).toAbsolutePath();
    Path temporarios = Files.createDirectories(projeto.resolve(".claude/tmp"));
    arquivos = Files.createTempDirectory(temporarios, "duora-multi-http-");
    try {
      // ConfigData resolve a URL efetiva, inclusive SPRING_DATASOURCE_* do CI. Sem API Docker.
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
      HikariDataSource origem = administrador.getBean(HikariDataSource.class);
      administracao = JdbcClient.create(origem);
      conexao.put("spring.datasource.url", origem.getJdbcUrl());
      if (origem.getUsername() != null)
        conexao.put("spring.datasource.username", origem.getUsername());
      if (origem.getPassword() != null)
        conexao.put("spring.datasource.password", origem.getPassword());
      if (origem.getDriverClassName() != null)
        conexao.put("spring.datasource.driver-class-name", origem.getDriverClassName());
      administracao.sql("create schema " + schema).update();
      schemaCriado = true;
      a = novoNo("a");
      b = novoNo("b");
      verificarIsolamento();
    } catch (RuntimeException | Error falha) {
      try {
        close();
      } catch (RuntimeException | Error limpeza) {
        falha.addSuppressed(limpeza);
      }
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
    No antigo = a();
    antigo.close();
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
            Map.entry("server.tomcat.basedir", arquivos.resolve("tomcat-" + nome).toString()),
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
    ConfigurableApplicationContext contexto =
        iniciar(Aplicacao.class, WebApplicationType.SERVLET, propriedades);
    contextosHttp.add(contexto);
    try {
      return new No(contexto);
    } catch (RuntimeException | Error falha) {
      try {
        contexto.close();
      } catch (RuntimeException | Error limpeza) {
        falha.addSuppressed(limpeza);
      }
      throw falha;
    }
  }

  private static ConfigurableApplicationContext iniciar(
      Class<?> fonte, WebApplicationType tipo, Map<String, Object> propriedades) {
    return new SpringApplicationBuilder(fonte)
        .web(tipo)
        .properties(propriedades)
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
            TransactionTemplate.class,
            CanalDeEventos.class,
            AberturaDeEncontro.class,
            EntregaDeEventos.class,
            RepositorioDeStreams.class,
            TaskScheduler.class)) {
      assertThat(primeiro.contexto.getBean(tipo))
          .as(tipo.getSimpleName())
          .isNotSameAs(segundo.contexto.getBean(tipo));
    }
    for (String nome : List.of("encontros", "salasJdbc", "repositorioDeEncontrosJdbc")) {
      assertThat(primeiro.contexto.getBean(nome))
          .as(nome)
          .isNotSameAs(segundo.contexto.getBean(nome));
    }
    for (No no : List.of(primeiro, segundo)) {
      assertThat(
              ((WebServerApplicationContext) no.contexto).getWebServer().getClass().getSimpleName())
          .isEqualTo("TomcatWebServer");
      assertThat(AopUtils.getTargetClass(no.contexto.getBean("salasJdbc")).getName())
          .isEqualTo("bipotheking.net.duora.encontro.infra.SalasJdbc");
      assertThat(no.contexto.getBeansOfType(EntregaDeEventos.class)).hasSize(1);
      assertThat(no.contexto.getBean(EntregaDeEventos.class)).isExactlyInstanceOf(StreamsSse.class);
      assertThat(AopUtils.getTargetClass(no.contexto.getBean(AberturaDeEncontro.class)).getName())
          .isEqualTo("bipotheking.net.duora.encontro.PonteDeEncontros");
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
          .isEqualTo(142);
      assertThat(
              no.contexto.getEnvironment().getProperty("duora.eventos.coordenacao", Duration.class))
          .isEqualTo(Duration.ofSeconds(1));
      assertThat(no.contexto.getEnvironment().getProperty("duora.eventos.lease", Duration.class))
          .isEqualTo(Duration.ofSeconds(5));
      assertThat(no.contexto.getBean(HikariDataSource.class).getConnectionTimeout()).isEqualTo(500);
      assertThat(no.contexto.getBean(HikariDataSource.class).getMaximumPoolSize()).isEqualTo(10);
      assertThat(no.jdbc.sql("select current_schemas(false)::text").query(String.class).single())
          .isEqualTo("{" + schema + "}");
    }
  }

  ClienteSse stream(No no, String cookie) throws IOException, InterruptedException {
    return stream(no, cookie, Map.of());
  }

  ClienteSse stream(No no, String cookie, Map<String, String> extras)
      throws IOException, InterruptedException {
    ClienteSse cliente = new ClienteSse(no.uri("/api/eventos"), cookie, extras);
    clientes.add(cliente);
    sessoesDosClientes.add(cookie);
    return cliente;
  }

  /**
   * Fechar TCP não avisa imediatamente um SSE ocioso. O logout HTTP faz o fencing real antes de
   * fechar os leitores, para nenhum caso herdar emissores dos casos anteriores.
   */
  void encerrarConexoesDoCaso() throws IOException, InterruptedException {
    try {
      for (String cookie : Set.copyOf(sessoesDosClientes)) {
        Resposta resposta = b().pedir("POST", "/api/conta/sair", cookie, null);
        assertThat(resposta.codigo()).as("logout de limpeza ou sessão já revogada").isIn(204, 401);
      }
    } finally {
      sessoesDosClientes.clear();
      fecharClientes();
    }
    long limite = System.nanoTime() + Duration.ofSeconds(3).toNanos();
    while ((a != null && a.streamsLocais() > 0) || b().streamsLocais() > 0) {
      assertThat(System.nanoTime())
          .as("registros SSE do caso anterior encerrados")
          .isLessThan(limite);
      TimeUnit.MILLISECONDS.sleep(10);
    }
  }

  void fecharClientes() {
    List<ClienteSse> abertos = List.copyOf(clientes);
    clientes.clear();
    executarTodos(abertos.stream().<Runnable>map(cliente -> cliente::close).toList());
  }

  @Override
  public void close() {
    if (fechada) return;
    fechada = true;
    List<Runnable> limpeza = new ArrayList<>();
    limpeza.add(this::fecharClientes);
    if (a != null) limpeza.add(a::close);
    if (b != null) limpeza.add(b::close);
    contextosHttp.forEach(contexto -> limpeza.add(contexto::close));
    if (schemaCriado && administracao != null) {
      JdbcClient banco = administracao;
      limpeza.add(() -> {
        exigirContextosFechados();
        banco.sql("drop schema " + schema + " cascade").update();
      });
    }
    if (administrador != null) limpeza.add(administrador::close);
    limpeza.add(() -> {
      exigirContextosFechados();
      try (Stream<Path> caminhos = Files.walk(arquivos)) {
        for (Path caminho : caminhos.sorted(Comparator.reverseOrder()).toList())
          Files.deleteIfExists(caminho);
      } catch (IOException falha) {
        throw new java.io.UncheckedIOException(falha);
      }
    });
    executarTodos(limpeza);
  }

  private void exigirContextosFechados() {
    if (contextosHttp.stream().anyMatch(ConfigurableApplicationContext::isActive)) {
      throw new IllegalStateException("Recursos próprios preservados: contexto HTTP ainda ativo");
    }
  }

  private static void executarTodos(List<Runnable> acoes) {
    Throwable primeira = null;
    for (Runnable acao : acoes) {
      try {
        acao.run();
      } catch (RuntimeException | Error falha) {
        if (primeira == null) primeira = falha;
        else primeira.addSuppressed(falha);
      }
    }
    if (primeira instanceof RuntimeException falha) throw falha;
    if (primeira instanceof Error falha) throw falha;
  }

  @TestConfiguration(proxyBeanMethods = false)
  @Import(DataSourceAutoConfiguration.class)
  static class Banco {}

  @TestConfiguration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @ComponentScan(
      basePackageClasses = DuoraApplication.class,
      excludeFilters = {
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = DuoraApplication.class),
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = ForaDaAplicacao.class)
      })
  @Import(ContasDeTeste.class)
  static class Aplicacao {
    @Bean
    static PausasDaFilaDeTeste pausasDaFila() {
      return new PausasDaFilaDeTeste();
    }
  }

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
    private final HttpClient http;
    private final AtomicBoolean fechado = new AtomicBoolean();

    No(ConfigurableApplicationContext contexto) {
      this.contexto = contexto;
      jdbc = contexto.getBean(JdbcClient.class);
      json = contexto.getBean(JsonMapper.class);
      http = HttpClient.newBuilder().connectTimeout(ESPERA).build();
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

    double streamsLocais() {
      return contexto
          .getBean(io.micrometer.core.instrument.MeterRegistry.class)
          .get("duora.eventos.streams")
          .gauge()
          .value();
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
      if (!fechado.compareAndSet(false, true)) return;
      try {
        contexto.close();
      } finally {
        http.shutdownNow();
      }
    }
  }

  static final class Resposta {
    private final HttpResponse<String> resposta;
    private final JsonMapper json;

    Resposta(HttpResponse<String> resposta, JsonMapper json) {
      this.resposta = resposta;
      this.json = json;
    }

    int codigo() {
      return resposta.statusCode();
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
    private final AtomicBoolean fechado = new AtomicBoolean();
    private volatile long terminouEm;
    private volatile @Nullable RuntimeException falhaLeitura;

    ClienteSse(URI uri, String cookie, Map<String, String> extras)
        throws IOException, InterruptedException {
      HttpRequest.Builder pedido =
          HttpRequest.newBuilder(uri)
              .header("Accept", "text/event-stream")
              .header("Cookie", cookie)
              .timeout(ESPERA)
              .GET();
      extras.forEach(pedido::setHeader);
      HttpResponse<Stream<String>> resposta;
      try {
        resposta = http.send(pedido.build(), HttpResponse.BodyHandlers.ofLines());
      } catch (IOException | InterruptedException | RuntimeException | Error falha) {
        http.shutdownNow();
        throw falha;
      }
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
        assertThat(restante).as("envelope SSE esperado antes do prazo").isPositive();
        Bloco bloco =
            fila.poll(Math.min(restante, TimeUnit.MILLISECONDS.toNanos(50)), TimeUnit.NANOSECONDS);
        semFalhaDeLeitura();
        if (bloco != null && filtro.test(bloco)) return bloco;
        assertThat(bloco != null || fim.getCount() != 0)
            .as("stream terminou antes do envelope esperado")
            .isTrue();
      }
    }

    Bloco evento(String nome) throws InterruptedException {
      return esperar(bloco -> nome.equals(bloco.evento()));
    }

    void fimAntesDe(long limite) throws InterruptedException {
      long restante = Math.max(0, limite - System.nanoTime());
      assertThat(fim.await(restante, TimeUnit.NANOSECONDS))
          .as("transporte fechado antes do prazo")
          .isTrue();
      semFalhaDeLeitura();
      assertThat(terminouEm).as("instante monotônico do fim do transporte").isLessThan(limite);
    }

    private void semFalhaDeLeitura() {
      RuntimeException falha = falhaLeitura;
      if (falha != null)
        throw new AssertionError(
            "Falha inesperada na leitura SSE: " + falha.getClass().getSimpleName());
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
      } catch (RuntimeException falha) {
        if (!fechado.get()) falhaLeitura = falha;
      } finally {
        terminouEm = System.nanoTime();
        fim.countDown();
      }
    }

    @Override
    public void close() {
      if (!fechado.compareAndSet(false, true)) return;
      try {
        http.shutdownNow();
      } finally {
        linhas.close();
      }
      semFalhaDeLeitura();
    }
  }
}
