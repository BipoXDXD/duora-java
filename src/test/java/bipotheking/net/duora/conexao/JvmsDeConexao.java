package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.web.BancoDeInstanciasDeTeste;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Dois processos Java reais sobre um único schema exclusivo do banco efetivo dos testes. */
final class JvmsDeConexao implements AutoCloseable {
  private final Path arquivos;
  private final Path seed;
  private final List<Process> processos = new ArrayList<>();
  private final List<Path> configuracoes = new ArrayList<>();
  private @Nullable BancoDeInstanciasDeTeste banco;
  private @Nullable HikariDataSource administracao;
  private @Nullable String esquema;
  private @Nullable NoDaConexao a;
  private @Nullable NoDaConexao b;
  private boolean fechado;
  private int geracaoA;
  private final boolean comAvisos;

  JvmsDeConexao() throws Exception {
    this(false);
  }

  static JvmsDeConexao comAvisos() throws Exception {
    return new JvmsDeConexao(true);
  }

  private JvmsDeConexao(boolean comAvisos) throws Exception {
    this.comAvisos = comAvisos;
    Path projeto =
        Path.of(System.getProperty("basedir", System.getProperty("user.dir"))).toRealPath();
    while (!Files.isDirectory(projeto.resolve(".git"))) {
      projeto = Objects.requireNonNull(projeto.getParent(), "Raiz original Git não localizada");
    }
    Path temporarios = Files.createDirectories(projeto.resolve(".claude/tmp"));
    arquivos =
        Files.createTempDirectory(
            temporarios,
            "duora-conexao-jvms-",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    seed = arquivos.resolve("seed.properties");
    try {
      banco = BancoDeInstanciasDeTeste.iniciar();
      var fisica = banco.conexaoFisicaParaOutraJvm();
      esquema = banco.criarEsquema("duora_conexao_jvms");
      administracao = new HikariDataSource();
      administracao.setJdbcUrl(fisica.url());
      administracao.setUsername(fisica.usuario());
      administracao.setPassword(fisica.senha());
      administracao.setSchema(esquema);
      administracao.setMaximumPoolSize(2);
      administracao.setMinimumIdle(0);
      administracao.addDataSourceProperty("logServerErrorDetail", false);
      a = iniciar("a", true, fisica);
      b = iniciar("b", false, fisica);
    } catch (Exception | Error falha) {
      try {
        close();
      } catch (RuntimeException limpeza) {
        falha.addSuppressed(limpeza);
      }
      throw falha;
    }
  }

  NoDaConexao a() {
    return Objects.requireNonNull(a);
  }

  NoDaConexao b() {
    return Objects.requireNonNull(b);
  }

  JdbcClient jdbc() {
    return JdbcClient.create(Objects.requireNonNull(administracao));
  }

  ConexoesDeTeste.Cenario cenario(int numero) throws IOException {
    Properties dados = ArquivosDeConexao.ler(seed);
    String prefixo = "c" + numero + ".";
    return new ConexoesDeTeste.Cenario(
        UUID.fromString(dados.getProperty(prefixo + "conexao")),
        conta(dados, prefixo + "ana."),
        conta(dados, prefixo + "bia."),
        conta(dados, prefixo + "terceira."),
        UUID.fromString(dados.getProperty(prefixo + "outraConexao")));
  }

  private static ContaDeTeste conta(Properties dados, String prefixo) {
    return new ContaDeTeste(
        new ContaId(UUID.fromString(dados.getProperty(prefixo + "id"))),
        dados.getProperty(prefixo + "cookie"));
  }

  int quantidadeDeMensagens(UUID conexao) {
    return jdbc()
        .sql("select count(*) from mensagem_conexao where conexao_id = :conexao")
        .param("conexao", conexao)
        .query(Integer.class)
        .single();
  }

  void reiniciarA() throws IOException, InterruptedException, SQLException {
    a().close();
    a = null;
    a =
        iniciar(
            "a-reiniciado-" + (++geracaoA),
            false,
            Objects.requireNonNull(banco).conexaoFisicaParaOutraJvm());
  }

  private NoDaConexao iniciar(
      String nome, boolean semear, BancoDeInstanciasDeTeste.ConexaoFisica fisica)
      throws IOException, InterruptedException {
    Path configuracao = arquivos.resolve(nome + ".properties");
    Path pronto = arquivos.resolve(nome + "-pronto.properties");
    Properties propriedades = new Properties();
    propriedades.setProperty("spring.datasource.url", fisica.url());
    propriedades.setProperty("spring.datasource.username", fisica.usuario());
    if (fisica.senha() != null)
      propriedades.setProperty("spring.datasource.password", fisica.senha());
    propriedades.setProperty("spring.datasource.driver-class-name", "org.postgresql.Driver");
    propriedades.setProperty("spring.datasource.hikari.schema", Objects.requireNonNull(esquema));
    propriedades.setProperty(
        "spring.datasource.hikari.data-source-properties.currentSchema", esquema);
    propriedades.setProperty(
        "spring.datasource.hikari.data-source-properties.ApplicationName",
        "duora-conexao-jvm-" + nome);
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
    propriedades.setProperty("fixture.avisos", Boolean.toString(comAvisos));
    propriedades.setProperty("fixture.seed", Boolean.toString(semear));
    propriedades.setProperty("fixture.seed-arquivo", seed.toString());
    ArquivosDeConexao.gravar(configuracao, propriedades);
    configuracoes.add(configuracao);
    Path log =
        Files.createFile(
            arquivos.resolve(nome + ".log"),
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    String classpath =
        System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
    Process processo =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin/java").toString(),
                "-Xms64m",
                "-Xmx512m",
                "-XX:ActiveProcessorCount=2",
                "-cp",
                classpath,
                NoDeConexao.class.getName(),
                configuracao.toString())
            .directory(
                Path.of(System.getProperty("basedir", System.getProperty("user.dir"))).toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
    processos.add(processo);
    return new NoDaConexao(processo, pronto);
  }

  @Override
  public void close() {
    if (fechado) return;
    fechado = true;
    RuntimeException falha = null;
    for (NoDaConexao no : new NoDaConexao[] {a, b}) {
      if (no == null) continue;
      try {
        no.close();
      } catch (RuntimeException erro) {
        if (falha == null) falha = erro;
        else falha.addSuppressed(erro);
      }
    }
    for (Process processo : processos) {
      if (!processo.isAlive()) continue;
      processo.destroyForcibly();
      try {
        if (!processo.waitFor(10, TimeUnit.SECONDS))
          throw new IllegalStateException(
              "Processo próprio vivo; preservar schema e arquivos privados");
      } catch (InterruptedException erro) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(
            "Limpeza interrompida; preservar schema e arquivos privados", erro);
      }
    }
    try {
      if (administracao != null) administracao.close();
    } catch (RuntimeException erro) {
      if (falha == null) falha = erro;
      else falha.addSuppressed(erro);
    }
    boolean poolFechado = administracao == null || administracao.isClosed();
    if (!poolFechado)
      throw new IllegalStateException(
          "Pool próprio ainda ativo; preservar schema e administração", falha);
    try {
      if (banco != null && esquema != null) banco.removerEsquema(esquema);
    } catch (RuntimeException erro) {
      if (falha == null) falha = erro;
      else falha.addSuppressed(erro);
    } finally {
      try {
        if (banco != null) banco.close();
      } catch (RuntimeException erro) {
        if (falha == null) falha = erro;
        else falha.addSuppressed(erro);
      }
    }
    try {
      for (Path configuracao : configuracoes) Files.deleteIfExists(configuracao);
      Files.deleteIfExists(seed);
      try (var respostas = Files.newDirectoryStream(arquivos, "controle-*.properties")) {
        for (Path resposta : respostas) Files.deleteIfExists(resposta);
      }
    } catch (IOException erro) {
      if (falha == null)
        falha =
            new IllegalStateException("Falha ao descartar credenciais privadas da fixture", erro);
      else falha.addSuppressed(erro);
    }
    if (falha != null) throw falha;
  }
}
