package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.web.BancoDeInstanciasDeTeste;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Orquestra dois processos {@link NoDeVoz} independentes compartilhando o mesmo schema exclusivo no
 * PostgreSQL 18 para provar concorrência, fencing e cotas sem estado em memória compartilhada.
 */
final class JvmsDeVoz implements AutoCloseable {

  private final Path arquivos;
  private final Path seed;
  private final List<Process> processos = new ArrayList<>();
  private final List<Path> configuracoes = new ArrayList<>();
  private @Nullable BancoDeInstanciasDeTeste banco;
  private @Nullable HikariDataSource administracao;
  private @Nullable String esquema;
  private @Nullable No a;
  private @Nullable No b;
  private boolean fechado;
  private int geracaoA;
  private final long deslocamentoASegundos;
  private final long deslocamentoBSegundos;
  private final boolean relogioPgControlado;

  private JvmsDeVoz(
      long deslocamentoASegundos, long deslocamentoBSegundos, boolean relogioPgControlado)
      throws Exception {
    this.deslocamentoASegundos = deslocamentoASegundos;
    this.deslocamentoBSegundos = deslocamentoBSegundos;
    this.relogioPgControlado = relogioPgControlado;
    Path projeto =
        Path.of(System.getProperty("basedir", System.getProperty("user.dir"))).toRealPath();
    while (!Files.isDirectory(projeto.resolve(".git"))) {
      projeto = Objects.requireNonNull(projeto.getParent(), "Raiz original Git não localizada");
    }
    Path temporarios = Files.createDirectories(projeto.resolve(".claude/tmp"));
    arquivos =
        Files.createTempDirectory(
            temporarios,
            "duora-voz-jvms-",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    seed = arquivos.resolve("seed.properties");
    try {
      banco = BancoDeInstanciasDeTeste.iniciar();
      var fisica = banco.conexaoFisicaParaOutraJvm();
      esquema = banco.criarEsquema("duora_voz_jvms");
      administracao = new HikariDataSource();
      administracao.setJdbcUrl(fisica.url());
      administracao.setUsername(fisica.usuario());
      administracao.setPassword(fisica.senha());
      administracao.setSchema(esquema);
      administracao.setMaximumPoolSize(2);
      administracao.setMinimumIdle(0);
      administracao.addDataSourceProperty("logServerErrorDetail", false);
      a = iniciarNo("a", true, deslocamentoASegundos, fisica);
      b = iniciarNo("b", false, deslocamentoBSegundos, fisica);
    } catch (Exception | Error falha) {
      try {
        close();
      } catch (RuntimeException limpeza) {
        falha.addSuppressed(limpeza);
      }
      throw falha;
    }
  }

  static JvmsDeVoz iniciar() throws Exception {
    return new JvmsDeVoz(0, 0, false);
  }

  static JvmsDeVoz iniciarComRelogioPgControlado() throws Exception {
    return new JvmsDeVoz(0, 0, true);
  }

  static JvmsDeVoz iniciarComRelogiosJvmDivergentes(
      long deslocamentoASegundos, long deslocamentoBSegundos) throws Exception {
    return new JvmsDeVoz(deslocamentoASegundos, deslocamentoBSegundos, false);
  }

  void definirRelogioPg(java.time.Instant agora) {
    jdbc()
        .sql("update fixture_voz_relogio set agora = :agora where id")
        .param("agora", agora.atOffset(java.time.ZoneOffset.UTC))
        .update();
  }

  void avancarRelogioPg(Duration delta) {
    jdbc()
        .sql(
            "update fixture_voz_relogio set agora = agora + (:ms * interval '1 millisecond') where id")
        .param("ms", delta.toMillis())
        .update();
  }

  void limparVoz() {
    jdbc().sql("delete from ocupacao_voz").update();
    jdbc().sql("delete from chamada_voz").update();
    jdbc().sql("delete from voz_consumo_taxa").update();
  }

  No a() {
    return Objects.requireNonNull(a);
  }

  No b() {
    return Objects.requireNonNull(b);
  }

  JdbcClient jdbc() {
    return JdbcClient.create(Objects.requireNonNull(administracao));
  }

  Contas contas() throws IOException {
    Properties dados = NoDeVoz.ler(seed);
    return new Contas(
        new ContaId(UUID.fromString(dados.getProperty("ana"))),
        new ContaId(UUID.fromString(dados.getProperty("bia"))),
        new ContaId(UUID.fromString(dados.getProperty("carol"))),
        new ContaId(UUID.fromString(dados.getProperty("duda"))));
  }

  void reiniciarA() throws IOException, InterruptedException, SQLException {
    a().close();
    a = null;
    a =
        iniciarNo(
            "a-reiniciado-" + (++geracaoA),
            false,
            deslocamentoASegundos,
            Objects.requireNonNull(banco).conexaoFisicaParaOutraJvm());
  }

  private No iniciarNo(
      String nome,
      boolean semear,
      long deslocamentoSegundos,
      BancoDeInstanciasDeTeste.ConexaoFisica fisica)
      throws IOException, InterruptedException {
    Path configuracao = arquivos.resolve(nome + ".properties");
    Path pronto = arquivos.resolve(nome + "-pronto.properties");
    Properties propriedades = new Properties();
    propriedades.setProperty("spring.datasource.driver-class-name", "org.postgresql.Driver");
    propriedades.setProperty("spring.datasource.hikari.schema", Objects.requireNonNull(esquema));
    propriedades.setProperty(
        "spring.datasource.hikari.data-source-properties.currentSchema", esquema);
    propriedades.setProperty(
        "spring.datasource.hikari.data-source-properties.ApplicationName", "duora-voz-jvm-" + nome);
    propriedades.setProperty(
        "spring.datasource.hikari.data-source-properties.logServerErrorDetail", "false");
    propriedades.setProperty("spring.datasource.hikari.maximum-pool-size", "4");
    propriedades.setProperty("spring.datasource.hikari.minimum-idle", "0");
    propriedades.setProperty("spring.flyway.default-schema", esquema);
    propriedades.setProperty("spring.flyway.schemas", esquema);
    propriedades.setProperty("spring.flyway.create-schemas", "false");
    propriedades.setProperty("spring.main.banner-mode", "off");
    propriedades.setProperty("spring.docker.compose.enabled", "false");
    propriedades.setProperty("server.address", "127.0.0.1");
    propriedades.setProperty("server.port", "0");
    propriedades.setProperty(
        "server.tomcat.basedir", arquivos.resolve("tomcat-" + nome).toString());
    propriedades.setProperty("duora.imagens.dir", arquivos.resolve("imagens-" + nome).toString());
    propriedades.setProperty("duora.agendamentos.habilitados", "false");
    propriedades.setProperty("fixture.pronto", pronto.toString());
    propriedades.setProperty("fixture.seed", Boolean.toString(semear));
    propriedades.setProperty("fixture.seed-arquivo", seed.toString());
    propriedades.setProperty(
        "fixture.clock-deslocamento-segundos", Long.toString(deslocamentoSegundos));
    propriedades.setProperty("fixture.relogio-pg", Boolean.toString(relogioPgControlado));
    NoDeVoz.gravar(configuracao, propriedades);
    configuracoes.add(configuracao);
    Path log =
        Files.createFile(
            arquivos.resolve(nome + ".log"),
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    String classpath =
        System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
    ProcessBuilder pb =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin/java").toString(),
                "-Xms64m",
                "-Xmx512m",
                "-XX:ActiveProcessorCount=2",
                "-cp",
                classpath,
                NoDeVoz.class.getName(),
                configuracao.toString())
            .directory(
                Path.of(System.getProperty("basedir", System.getProperty("user.dir"))).toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile());
    // Credenciais do datasource passam por ambiente sintético, sem aparecer em logs/cmdline.
    pb.environment().put("SPRING_DATASOURCE_URL", fisica.url());
    pb.environment().put("SPRING_DATASOURCE_USERNAME", fisica.usuario());
    if (fisica.senha() != null) {
      pb.environment().put("SPRING_DATASOURCE_PASSWORD", fisica.senha());
    }
    Process processo = pb.start();
    processos.add(processo);
    return new No(processo, pronto);
  }

  @Override
  public void close() {
    if (fechado) {
      return;
    }
    fechado = true;
    RuntimeException falha = null;
    for (No no : new No[] {a, b}) {
      if (no == null) {
        continue;
      }
      try {
        no.close();
      } catch (RuntimeException erro) {
        if (falha == null) {
          falha = erro;
        } else {
          falha.addSuppressed(erro);
        }
      }
    }
    for (Process processo : processos) {
      if (!processo.isAlive()) {
        continue;
      }
      processo.destroyForcibly();
      try {
        if (!processo.waitFor(10, TimeUnit.SECONDS)) {
          throw new IllegalStateException("Processo filho de voz permaneceu ativo");
        }
      } catch (InterruptedException erro) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Limpeza de processo interrompida", erro);
      }
    }
    try {
      if (administracao != null) {
        administracao.close();
      }
    } catch (RuntimeException erro) {
      if (falha == null) {
        falha = erro;
      } else {
        falha.addSuppressed(erro);
      }
    }
    try {
      if (banco != null && esquema != null) {
        banco.removerEsquema(esquema);
      }
    } catch (RuntimeException erro) {
      if (falha == null) {
        falha = erro;
      } else {
        falha.addSuppressed(erro);
      }
    } finally {
      try {
        if (banco != null) {
          banco.close();
        }
      } catch (RuntimeException erro) {
        if (falha == null) {
          falha = erro;
        } else {
          falha.addSuppressed(erro);
        }
      }
    }
    try {
      for (Path configuracao : configuracoes) {
        Files.deleteIfExists(configuracao);
      }
      Files.deleteIfExists(seed);
      try (var respostas = Files.newDirectoryStream(arquivos, "controle-*.properties")) {
        for (Path resposta : respostas) {
          Files.deleteIfExists(resposta);
        }
      }
    } catch (IOException erro) {
      if (falha == null) {
        falha = new IllegalStateException("Falha ao remover arquivos da fixture de voz", erro);
      } else {
        falha.addSuppressed(erro);
      }
    }
    if (falha != null) {
      throw falha;
    }
  }

  record Contas(ContaId ana, ContaId bia, ContaId carol, ContaId duda) {}

  static final class No implements AutoCloseable {

    private final Process processo;
    private final Path diretorio;
    private final JsonMapper json = JsonMapper.builder().build();
    private final int porta;
    private final String esquema;
    private final int versaoDoPostgres;

    No(Process processo, Path pronto) throws IOException, InterruptedException {
      this.processo = processo;
      this.diretorio = pronto.getParent();
      long prazo = System.nanoTime() + Duration.ofSeconds(60).toNanos();
      while (!Files.exists(pronto)) {
        if (!processo.isAlive()) {
          throw new IllegalStateException(
              "Nó de voz encerrou durante o boot: exit=" + processo.exitValue());
        }
        if (System.nanoTime() >= prazo) {
          throw new IllegalStateException("Nó de voz não ficou pronto em 60 segundos");
        }
        TimeUnit.MILLISECONDS.sleep(50);
      }
      Properties estado = NoDeVoz.ler(pronto);
      if (Long.parseLong(estado.getProperty("pid")) != processo.pid()) {
        throw new IllegalStateException("PID do nó de voz não corresponde ao processo lançado");
      }
      this.porta = Integer.parseInt(estado.getProperty("porta"));
      this.esquema = estado.getProperty("esquema");
      this.versaoDoPostgres = Integer.parseInt(estado.getProperty("postgres"));
    }

    long pid() {
      return processo.pid();
    }

    int porta() {
      return porta;
    }

    String esquema() {
      return esquema;
    }

    int versaoDoPostgres() {
      return versaoDoPostgres;
    }

    synchronized JsonNode executar(String operacao, Map<String, ?> argumentos)
        throws IOException, InterruptedException {
      UUID id = UUID.randomUUID();
      Path resposta = diretorio.resolve("controle-" + id + ".properties");
      try {
        byte[] linha =
            (json.writeValueAsString(Map.of("id", id, "operacao", operacao, "args", argumentos))
                    + "\n")
                .getBytes(StandardCharsets.UTF_8);
        processo.getOutputStream().write(linha);
        processo.getOutputStream().flush();
        long limite = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!Files.exists(resposta)) {
          if (!processo.isAlive()) {
            throw new IllegalStateException("Nó de voz encerrou durante comando de teste");
          }
          if (System.nanoTime() >= limite) {
            throw new IllegalStateException("Comando de voz sem resposta no prazo");
          }
          TimeUnit.MILLISECONDS.sleep(2);
        }
        return json.readTree(NoDeVoz.ler(resposta).getProperty("json"));
      } finally {
        Files.deleteIfExists(resposta);
      }
    }

    @Override
    public void close() {
      processo.destroy();
      try {
        if (!processo.waitFor(20, TimeUnit.SECONDS)) {
          processo.destroyForcibly();
          if (!processo.waitFor(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Nó de voz não encerrou");
          }
        }
      } catch (InterruptedException erro) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Encerramento do nó de voz interrompido", erro);
      }
    }
  }
}
