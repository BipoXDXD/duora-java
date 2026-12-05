package bipotheking.net.duora.voz;

import bipotheking.net.duora.DuoraApplication;
import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.Origem;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.voz.dominio.AcaoDaChamada;
import bipotheking.net.duora.voz.dominio.Chamada;
import bipotheking.net.duora.voz.dominio.RepositorioDeChamadas;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Entrypoint somente de teste para provas multi-JVM do módulo {@code voz}. Recebe configurações em
 * arquivo privado e credenciais de datasource pelo ambiente do processo, sem expor segredos.
 */
public final class NoDeVoz {

  private NoDeVoz() {}

  public static void main(String[] argumentos) throws Exception {
    Properties valores = ler(Path.of(argumentos[0]));
    Map<String, Object> propriedades = new HashMap<>();
    valores.forEach((chave, valor) -> propriedades.put(chave.toString(), valor));
    long deslocamentoSegundos =
        Long.parseLong(valores.getProperty("fixture.clock-deslocamento-segundos", "0"));
    boolean relogioPgControlado =
        Boolean.parseBoolean(valores.getProperty("fixture.relogio-pg", "false"));
    var builder = new SpringApplicationBuilder(Aplicacao.class);
    if (deslocamentoSegundos != 0) {
      builder.sources(RelogioDeslocadoDeTeste.class);
    }
    if (relogioPgControlado) {
      builder.sources(RelogioPgControladoDeTeste.class);
    }
    var contexto =
        builder
            .web(WebApplicationType.SERVLET)
            .initializers(app ->
                app.getEnvironment()
                    .getPropertySources()
                    .addFirst(new MapPropertySource("fixture-voz-jvms", propriedades)))
            .run();
    try {
      JdbcClient jdbc = contexto.getBean(JdbcClient.class);
      if (Boolean.parseBoolean(valores.getProperty("fixture.seed", "false"))) {
        Properties seed = new Properties();
        Instant agora = Instant.now();
        for (String nome : new String[] {"ana", "bia", "carol", "duda"}) {
          UUID id = UUID.randomUUID();
          jdbc.sql(
                  """
                  insert into conta (id, email, estado, data_nascimento, criada_em, ativada_em)
                  values (:id, :email, 'ATIVA', date '1990-05-10', :agora, :agora)
                  """)
              .param("id", id)
              .param("email", id + "@teste.duora.invalid")
              .param("agora", agora.atOffset(ZoneOffset.UTC))
              .update();
          seed.setProperty(nome, id.toString());
        }
        gravar(Path.of(valores.getProperty("fixture.seed-arquivo")), seed);
      }
      Properties pronto = new Properties();
      pronto.setProperty("pid", Long.toString(ProcessHandle.current().pid()));
      pronto.setProperty(
          "porta",
          Integer.toString(((WebServerApplicationContext) contexto).getWebServer().getPort()));
      pronto.setProperty(
          "esquema", jdbc.sql("select current_schema()").query(String.class).single());
      pronto.setProperty(
          "postgres", jdbc.sql("show server_version_num").query(String.class).single());
      pronto.setProperty("clockJvm", contexto.getBean(Clock.class).instant().toString());
      Path caminhoPronto = Path.of(valores.getProperty("fixture.pronto"));
      iniciarCanal(contexto, caminhoPronto.getParent());
      gravar(caminhoPronto, pronto);
    } catch (Exception | Error falha) {
      contexto.close();
      throw falha;
    }
  }

  private static void iniciarCanal(ConfigurableApplicationContext contexto, Path diretorioPrivado) {
    Thread.ofPlatform()
        .daemon(true)
        .name("controle-voz-jvms")
        .start(() -> {
          JsonMapper json = contexto.getBean(JsonMapper.class);
          try (var leitor =
              new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String linha; (linha = leitor.readLine()) != null; ) {
              JsonNode pedido = json.readTree(linha);
              UUID correlacao = UUID.fromString(pedido.get("id").asString());
              Properties resposta = new Properties();
              try {
                resposta.setProperty("json", json.writeValueAsString(executar(contexto, pedido)));
              } catch (ErroDeNegocio erro) {
                Map<String, Object> falha = new LinkedHashMap<>();
                falha.put("erroCodigo", erro.codigo().name());
                falha.put("erroTipo", erro.codigo().tipo().name());
                erro.tentarDeNovoEm()
                    .ifPresent(d -> falha.put("tentarDeNovoEmSegundos", d.toSeconds()));
                resposta.setProperty("json", json.writeValueAsString(falha));
              } catch (RuntimeException erro) {
                Map<String, Object> falha = new LinkedHashMap<>();
                falha.put("erroClasse", erro.getClass().getSimpleName());
                if (erro.getCause() != null) {
                  falha.put("erroCausa", erro.getCause().getClass().getSimpleName());
                }
                resposta.setProperty("json", json.writeValueAsString(falha));
              }
              gravar(diretorioPrivado.resolve("controle-" + correlacao + ".properties"), resposta);
            }
          } catch (IOException erro) {
            throw new java.io.UncheckedIOException("Canal privado do nó de voz falhou", erro);
          }
        });
  }

  private static Object executar(ConfigurableApplicationContext contexto, JsonNode pedido) {
    JsonNode args = pedido.get("args");
    String operacao = pedido.get("operacao").asString();
    return switch (operacao) {
      case "abrir" -> {
        RepositorioDeChamadas repo = contexto.getBean(RepositorioDeChamadas.class);
        Chamada chamada =
            repo.abrir(
                new ContextoDeVoz(
                    TipoDeContexto.valueOf(args.get("contextoTipo").asString()),
                    args.get("contextoId").asString()),
                ParticipantesDaVoz.de(conta(args, "contaA"), conta(args, "contaB")),
                conta(args, "iniciador"),
                cliente(args));
        yield serializar(chamada);
      }
      case "atualizar" -> {
        RepositorioDeChamadas repo = contexto.getBean(RepositorioDeChamadas.class);
        Chamada chamada =
            repo.atualizar(
                uuid(args, "chamadaId"),
                conta(args, "conta"),
                cliente(args),
                args.get("negociacao").asLong(),
                AcaoDaChamada.valueOf(args.get("acao").asString()));
        yield serializar(chamada);
      }
      case "retomar" -> {
        RepositorioDeChamadas repo = contexto.getBean(RepositorioDeChamadas.class);
        Chamada chamada =
            repo.retomar(
                uuid(args, "chamadaId"),
                conta(args, "conta"),
                cliente(args),
                args.get("substituir").asBoolean());
        yield serializar(chamada);
      }
      case "atualDe" -> {
        RepositorioDeChamadas repo = contexto.getBean(RepositorioDeChamadas.class);
        var atual = repo.atualDe(conta(args, "conta"));
        yield atual.isPresent()
            ? Map.of("presente", true, "chamada", serializar(atual.get()))
            : Map.of("presente", false);
      }
      case "encerrarContexto" -> {
        RepositorioDeChamadas repo = contexto.getBean(RepositorioDeChamadas.class);
        int encerradas =
            repo.encerrarContexto(
                new ContextoDeVoz(
                    TipoDeContexto.valueOf(args.get("contextoTipo").asString()),
                    args.get("contextoId").asString()));
        yield Map.of("encerradas", encerradas);
      }
      case "expirar" -> {
        RepositorioDeChamadas repo = contexto.getBean(RepositorioDeChamadas.class);
        yield Map.of("expiradas", repo.expirar(args.get("limite").asInt()));
      }
      case "agora" -> {
        RepositorioDeChamadas repo = contexto.getBean(RepositorioDeChamadas.class);
        yield Map.of(
            "agora", repo.agora().toString(),
            "clockJvm", contexto.getBean(Clock.class).instant().toString());
      }
      case "exigirCota" -> {
        CotasDeVoz cotas = contexto.getBean(CotasDeVoz.class);
        cotas.exigir(conta(args, "conta"), args.get("regra").asString());
        yield Map.of("permitido", true);
      }
      case "abrirECotaEAbandonar" -> {
        RepositorioDeChamadas repo = contexto.getBean(RepositorioDeChamadas.class);
        CotasDeVoz cotas = contexto.getBean(CotasDeVoz.class);
        TransactionTemplate tx = contexto.getBean(TransactionTemplate.class);
        try {
          tx.executeWithoutResult(_ -> {
            repo.abrir(
                new ContextoDeVoz(
                    TipoDeContexto.valueOf(args.get("contextoTipo").asString()),
                    args.get("contextoId").asString()),
                ParticipantesDaVoz.de(conta(args, "contaA"), conta(args, "contaB")),
                conta(args, "iniciador"),
                cliente(args));
            cotas.exigir(conta(args, "iniciador"), args.get("regra").asString());
            throw new IllegalStateException("falha controlada para testar rollback");
          });
        } catch (IllegalStateException esperado) {
          yield Map.of("revertido", true);
        }
        yield Map.of("revertido", false);
      }
      case "exigirCotaEAbandonar" -> {
        CotasDeVoz cotas = contexto.getBean(CotasDeVoz.class);
        TransactionTemplate tx = contexto.getBean(TransactionTemplate.class);
        try {
          tx.executeWithoutResult(_ -> {
            cotas.exigir(conta(args, "conta"), args.get("regra").asString());
            throw new IllegalStateException("falha controlada para testar rollback de cota");
          });
        } catch (IllegalStateException esperado) {
          yield Map.of("revertido", true);
        }
        yield Map.of("revertido", false);
      }
      case "abrirSessao" -> {
        Sessoes sessoes = contexto.getBean(Sessoes.class);
        Origem origem = new Origem("127.0.0.1", 0);
        String token = sessoes.abrir(conta(args, "conta"), origem);
        SessaoAtiva ativa = sessoes.validar(token, origem).orElseThrow();
        yield Map.of("token", token, "sessaoId", ativa.id().toString());
      }
      case "criarConexao" -> {
        RepositorioDeConexoes conexoes = contexto.getBean(RepositorioDeConexoes.class);
        GuardasDeContas guardas = contexto.getBean(GuardasDeContas.class);
        TransactionTemplate tx = contexto.getBean(TransactionTemplate.class);
        ContaId a = conta(args, "contaA");
        ContaId b = conta(args, "contaB");
        UUID conexaoId =
            tx.execute(_ -> {
              guardas.travar(java.util.List.of(a, b));
              return conexoes.criarOuRetornarAtiva(
                  UUID.randomUUID(), ParDeContas.de(a, b), null, Instant.now());
            });
        yield Map.of("conexaoId", java.util.Objects.requireNonNull(conexaoId).toString());
      }
      case "abrirChamadaFachada" -> {
        Sessoes sessoes = contexto.getBean(Sessoes.class);
        Chamadas chamadas = contexto.getBean(Chamadas.class);
        SessaoAtiva ativa =
            sessoes.validar(args.get("token").asString(), new Origem("127.0.0.1", 0)).orElseThrow();
        VisaoDaChamada visao =
            chamadas.abrir(
                new ContextoDeVoz(
                    TipoDeContexto.valueOf(args.get("contextoTipo").asString()),
                    args.get("contextoId").asString()),
                ativa,
                uuid(args, "clienteId"));
        yield serializarVisao(visao);
      }
      case "atualizarChamadaFachada" -> {
        Sessoes sessoes = contexto.getBean(Sessoes.class);
        Chamadas chamadas = contexto.getBean(Chamadas.class);
        SessaoAtiva ativa =
            sessoes.validar(args.get("token").asString(), new Origem("127.0.0.1", 0)).orElseThrow();
        VisaoDaChamada visao =
            chamadas.atualizar(
                uuid(args, "chamadaId"),
                ativa,
                uuid(args, "clienteId"),
                args.get("negociacao").asLong(),
                AcaoDaChamada.valueOf(args.get("acao").asString()));
        yield serializarVisao(visao);
      }
      case "autorizarSinal" -> {
        Sessoes sessoes = contexto.getBean(Sessoes.class);
        Chamadas chamadas = contexto.getBean(Chamadas.class);
        SessaoAtiva ativa =
            sessoes.validar(args.get("token").asString(), new Origem("127.0.0.1", 0)).orElseThrow();
        chamadas.autorizarSinal(
            uuid(args, "chamadaId"),
            ativa,
            uuid(args, "clienteId"),
            args.get("negociacao").asLong());
        yield Map.of("autorizado", true);
      }
      case "sair" -> {
        Sessoes sessoes = contexto.getBean(Sessoes.class);
        sessoes.sair(conta(args, "conta"), args.get("token").asString());
        yield Map.of("saiu", true);
      }
      case "desfazerConexao" -> {
        Conexoes conexoes = contexto.getBean(Conexoes.class);
        boolean desfeita = conexoes.desfazer(uuid(args, "conexaoId"), conta(args, "conta"));
        yield Map.of("desfeita", desfeita);
      }
      case "atualChamadaFachada" -> {
        Sessoes sessoes = contexto.getBean(Sessoes.class);
        Chamadas chamadas = contexto.getBean(Chamadas.class);
        SessaoAtiva ativa =
            sessoes.validar(args.get("token").asString(), new Origem("127.0.0.1", 0)).orElseThrow();
        var atual = chamadas.atual(ativa, uuid(args, "clienteId"));
        yield atual.isPresent()
            ? Map.of("presente", true, "visao", serializarVisao(atual.get()))
            : Map.of("presente", false);
      }
      default -> throw new IllegalArgumentException("Operação de teste desconhecida: " + operacao);
    };
  }

  private static Map<String, Object> serializarVisao(VisaoDaChamada visao) {
    Map<String, Object> mapa = new LinkedHashMap<>();
    mapa.put("chamadaId", visao.chamadaId().toString());
    mapa.put("contextoTipo", visao.contexto().tipo().name());
    mapa.put("contextoId", visao.contexto().id());
    mapa.put("estado", visao.estado().name());
    mapa.put("educado", visao.educado());
    mapa.put("versao", visao.versao());
    mapa.put("negociacao", visao.negociacao());
    visao.toqueAte().ifPresent(t -> mapa.put("toqueAte", t.toString()));
    mapa.put("participacao", visao.participacao().name());
    mapa.put("meuMicrofone", visao.meuMicrofone());
    mapa.put("microfoneDoOutro", visao.microfoneDoOutro());
    return mapa;
  }

  private static Map<String, Object> serializar(Chamada chamada) {
    Map<String, Object> mapa = new LinkedHashMap<>();
    mapa.put("id", chamada.id().toString());
    mapa.put("contextoTipo", chamada.contexto().tipo().name());
    mapa.put("contextoId", chamada.contexto().id());
    mapa.put("contaA", chamada.participantes().par().menor().valor().toString());
    mapa.put("contaB", chamada.participantes().par().maior().valor().toString());
    mapa.put("iniciador", chamada.iniciador().valor().toString());
    mapa.put("estado", chamada.estado().name());
    mapa.put("criadaEm", chamada.criadaEm().toString());
    chamada.toqueAte().ifPresent(t -> mapa.put("toqueAte", t.toString()));
    chamada.encerradaEm().ifPresent(t -> mapa.put("encerradaEm", t.toString()));
    mapa.put("negociacao", chamada.negociacao());
    mapa.put("versao", chamada.versao());
    chamada.ocupacaoA().ifPresent(o -> mapa.put("ocupacaoA", serializarOcupacao(o)));
    chamada.ocupacaoB().ifPresent(o -> mapa.put("ocupacaoB", serializarOcupacao(o)));
    return mapa;
  }

  private static Map<String, Object> serializarOcupacao(Chamada.Ocupacao ocupacao) {
    Map<String, Object> mapa = new LinkedHashMap<>();
    mapa.put("conta", ocupacao.conta().valor().toString());
    ocupacao
        .dono()
        .ifPresent(d -> {
          mapa.put("sessaoId", d.sessaoId().toString());
          mapa.put("clienteId", d.clienteId().toString());
        });
    mapa.put("venceEm", ocupacao.venceEm().toString());
    mapa.put("microfone", ocupacao.microfone());
    mapa.put("versao", ocupacao.versao());
    return mapa;
  }

  private static ContaId conta(JsonNode args, String nome) {
    return new ContaId(uuid(args, nome));
  }

  private static ClienteDeVoz cliente(JsonNode args) {
    return new ClienteDeVoz(uuid(args, "sessaoId"), uuid(args, "clienteId"));
  }

  private static UUID uuid(JsonNode args, String nome) {
    return UUID.fromString(args.get(nome).asString());
  }

  static void gravar(Path destino, Properties valores) throws IOException {
    Path temporario =
        Files.createTempFile(
            destino.getParent(),
            "controle-",
            ".tmp",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    try {
      try (var saida = Files.newOutputStream(temporario)) {
        valores.store(saida, "Fixture de voz; não publicar");
      }
      Files.move(
          temporario, destino, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temporario);
    }
  }

  static Properties ler(Path caminho) throws IOException {
    Properties propriedades = new Properties();
    try (var entrada = Files.newInputStream(caminho)) {
      propriedades.load(entrada);
    }
    return propriedades;
  }

  @TestConfiguration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @ComponentScan(
      basePackageClasses = DuoraApplication.class,
      excludeFilters = {
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = DuoraApplication.class),
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = ForaDaProducao.class)
      })
  static class Aplicacao {}

  @TestConfiguration(proxyBeanMethods = false)
  static class RelogioDeslocadoDeTeste {
    @Bean
    @Primary
    Clock relogioDeslocado(org.springframework.core.env.Environment env) {
      long segundos = Long.parseLong(env.getProperty("fixture.clock-deslocamento-segundos", "0"));
      return Clock.offset(Clock.systemUTC(), java.time.Duration.ofSeconds(segundos));
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class RelogioPgControladoDeTeste {
    @Bean
    @Primary
    @org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization
    bipotheking.net.duora.voz.infra.HoraDaVozPostgres horaDaVozControlada(
        jakarta.persistence.EntityManager entityManager, JdbcClient jdbc) {
      jdbc.sql(
              "create table if not exists fixture_voz_relogio (id boolean primary key check(id), agora timestamptz not null)")
          .update();
      jdbc.sql(
              "insert into fixture_voz_relogio (id, agora) values (true, clock_timestamp()) on conflict do nothing")
          .update();
      return new bipotheking.net.duora.voz.infra.HoraDaVozPostgres(entityManager) {
        @Override
        public Instant agora() {
          return jdbc.sql("select agora from fixture_voz_relogio where id")
              .query(java.time.OffsetDateTime.class)
              .single()
              .toInstant();
        }
      };
    }
  }

  public static final class ForaDaProducao implements TypeFilter {
    private static final String ORIGEM =
        DuoraApplication.class.getProtectionDomain().getCodeSource().getLocation().toExternalForm();

    @Override
    public boolean match(MetadataReader leitor, MetadataReaderFactory fabrica) throws IOException {
      return !leitor.getResource().getURL().toExternalForm().startsWith(ORIGEM);
    }
  }
}
