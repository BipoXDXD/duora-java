package bipotheking.net.duora.multiinstancia;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.moderacao.Banimentos;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.multiinstancia.AplicacoesDeTeste.Bloco;
import bipotheking.net.duora.multiinstancia.AplicacoesDeTeste.ClienteSse;
import bipotheking.net.duora.multiinstancia.AplicacoesDeTeste.No;
import bipotheking.net.duora.multiinstancia.AplicacoesDeTeste.Resposta;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.CicloDePareamento;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** Integração HTTP: nenhuma classe falsa substitui sala, sessão, relógio, eventos ou scheduler. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DuasInstanciasTest {
  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 4);
  private AplicacoesDeTeste aplicacoes;

  @BeforeAll
  void iniciar() throws Exception {
    aplicacoes = new AplicacoesDeTeste();
  }

  @AfterEach
  void fecharClientes() throws Exception {
    aplicacoes.encerrarConexoesDoCaso();
  }

  @AfterAll
  void fechar() {
    if (aplicacoes != null) aplicacoes.close();
  }

  @Test
  void salaAnonimaEJogoAlternamDuasPortas() throws Exception {
    No a = aplicacoes.a();
    No b = aplicacoes.b();
    // Os filtros reais continuam ativos em ambos os Tomcats.
    a.pedir("POST", "/api/salas", "", Map.of("apelido", "Ana"), Map.of("X-Duora", "0")).status(403);
    b.pedir(
            "POST",
            "/api/salas",
            "",
            Map.of("apelido", "Ana"),
            Map.of("Origin", a.uri("").toString()))
        .status(403);
    Resposta criada = a.pedir("POST", "/api/salas", "", Map.of("apelido", "Ana")).status(201);
    String ana = criada.assento();
    assertThat(criada.corpo().path("fase").asString()).isEqualTo("AGUARDANDO_PAR");
    String atributos = criada.cabecalho("Set-Cookie");
    assertThat(
            atributos.contains("HttpOnly")
                && atributos.contains("SameSite=Strict")
                && atributos.contains("Path=/api"))
        .as("cookie do assento protegido")
        .isTrue();
    String convite = criada.corpo().path("convite").asString();
    Resposta entrou =
        b.pedir("POST", "/api/salas/entrar", "", Map.of("convite", convite, "apelido", "Bruno"))
            .status(200);
    String bruno = entrou.assento();
    assertThat(entrou.corpo().path("fase").asString()).isEqualTo("MONTANDO");
    assertThat(entrou.corpo().path("abertura").path("ativa").asBoolean()).isTrue();
    Resposta antes = sala(b, ana);
    a.pedir("GET", "/api/sala", ana, null, Map.of("If-None-Match", antes.cabecalho("ETag")))
        .status(304);
    b.pedir("POST", "/api/sala/pecas", ana, colocar("telescopio", "C1", 0)).status(409);
    b.pedir("POST", "/api/sala/abertura", ana, null).status(200);
    Resposta acesa = a.pedir("POST", "/api/sala/abertura", bruno, null).status(200);
    assertThat(acesa.corpo().path("abertura").path("acesa").asBoolean()).isTrue();
    assertThat(sala(a, ana).cabecalho("ETag")).isNotEqualTo(antes.cabecalho("ETag"));
    b.pedir("POST", "/api/sala/pecas", ana, colocar("telescopio", "C1", 0)).status(200);
    a.pedir("POST", "/api/sala/pecas", bruno, colocar("banco", "C2", 1)).status(200);
    b.pedir("POST", "/api/sala/pecas", ana, colocar("manta", "L1", 2)).status(200);
    a.pedir("POST", "/api/sala/pecas", bruno, colocar("lanterna", "R1", 3)).status(200);
    assertThat(sala(b, bruno).corpo().path("versao").asLong()).isEqualTo(4);
    b.pedir("POST", "/api/sala/pecas", ana, colocar("telescopio", "C2", 0)).status(409);
    a.pedir("POST", "/api/sala/sinal", ana, Map.of("peca", "lanterna", "lugar", "R2")).status(200);
    assertThat(sala(b, bruno).corpo().path("sinal").path("lugar").asString()).isEqualTo("R2");
    b.pedir("POST", "/api/sala/pronto", ana, Map.of("versao", 4, "pronto", true)).status(200);
    Resposta revelada =
        a.pedir("POST", "/api/sala/pronto", bruno, Map.of("versao", 4, "pronto", true)).status(200);
    assertThat(revelada.corpo().path("fase").asString()).isEqualTo("REVELADO");
    assertThat(revelada.corpo().path("resultado").size()).isEqualTo(3);
    assertThat(sala(b, ana).corpo().path("sinal").isNull()).isTrue();
    a.pedir("POST", "/api/sala/ajustar", ana, null).status(200);
    assertThat(sala(b, bruno).corpo().path("ajuste").path("deAssento").asString()).isEqualTo("A");
    b.pedir("POST", "/api/sala/ajustar/recusar", bruno, null).status(200);
    assertThat(sala(a, ana).corpo().path("ajuste").isNull()).isTrue();
    a.pedir("POST", "/api/sala/ajustar", ana, null).status(200);
    b.pedir("POST", "/api/sala/ajustar", bruno, null).status(200);
    JsonNode ajustada = sala(a, ana).corpo();
    assertThat(ajustada.path("fase").asString()).isEqualTo("MONTANDO");
    assertThat(ajustada.path("versao").asLong()).isEqualTo(5);
    assertThat(ajustada.path("prontos").path("voce").asBoolean()).isFalse();
    assertThat(ajustada.path("abertura").isNull()).isTrue();
    b.pedir("POST", "/api/sala/sair", ana, null).status(204);
    a.pedir("GET", "/api/sala", bruno, null).status(410);
  }

  @Test
  void convitePrivadoEParRetomamAposReinicio() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bruno = conta("Bruno");
    String chave = UUID.randomUUID().toString();
    Resposta criada = privado(ana, chave);
    String id = criada.corpo().path("encontroId").asString();
    String convite = criada.corpo().path("convite").asString();
    ClienteSse streamA = abrir(aplicacoes.a(), ana);
    ClienteSse streamB = abrir(aplicacoes.b(), bruno);
    UUID instanciaAnterior = aplicacoes.a().instancia(ana.id());
    assertThat(instanciaAnterior).isNotEqualTo(aplicacoes.b().instancia(bruno.id()));
    String tokenAnterior = reivindicar(aplicacoes.b(), id, ana);
    aplicacoes
        .b()
        .pedir(
            "POST",
            "/api/encontros/privados/entrar",
            bruno.cookie(),
            Map.of("convite", convite),
            Map.of("Idempotency-Key", UUID.randomUUID().toString()))
        .status(200);
    String tokenBruno = reivindicar(aplicacoes.a(), id, bruno);
    aplicacoes.reiniciarA();
    streamA.fimAntesDe(System.nanoTime() + Duration.ofSeconds(3).toNanos());
    aplicacoes.b().publicar(bruno.id(), "fila.noBContinua", Map.of());
    streamB.evento("fila.noBContinua");
    ClienteSse novo = abrir(aplicacoes.a(), ana);
    assertThat(aplicacoes.a().instancia(ana.id())).isNotEqualTo(instanciaAnterior);
    assertThat(novo.status()).isEqualTo(200);
    Resposta replay =
        aplicacoes
            .b()
            .pedir(
                "POST",
                "/api/encontros/privados",
                ana.cookie(),
                Map.of("cenario", "terraco"),
                Map.of("Idempotency-Key", chave))
            .status(201);
    assertThat(replay.corpo().path("encontroId").asString()).isEqualTo(id);
    assertThat(encontro(aplicacoes.a(), bruno).corpo().path("encontroId").asString()).isEqualTo(id);
    aplicacoes.a().pedir("GET", "/api/sala", tokenBruno, null).status(404);
    String rotacionado = reivindicar(aplicacoes.a(), id, ana);
    assertThat(rotacionado.equals(tokenAnterior)).as("reivindicação gira o segredo").isFalse();
    aplicacoes.b().pedir("GET", "/api/sala", tokenAnterior, null).status(404);
    aplicacoes.b().pedir("POST", "/api/encontro/abertura", ana.cookie(), null).status(200);
    aplicacoes.a().pedir("POST", "/api/encontro/abertura", bruno.cookie(), null).status(200);
    aplicacoes
        .a()
        .pedir("POST", "/api/encontro/pecas", ana.cookie(), colocar("telescopio", "C1", 0))
        .status(200);
    assertThat(encontro(aplicacoes.b(), bruno).corpo().path("versao").asLong()).isOne();
    assertThat(participantesAtivos(id)).isEqualTo(2);
    aplicacoes.b().pedir("POST", "/api/encontro/sair", ana.cookie(), null).status(204);
  }

  @Test
  void streamEmACausaPareamentoEmB() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bruno = conta("Bruno");
    aplicacoes.a().pedir("POST", "/api/fila", ana.cookie(), Map.of()).status(200);
    aplicacoes.b().pedir("POST", "/api/fila", bruno.cookie(), Map.of()).status(200);
    ClienteSse streamAna = abrir(aplicacoes.a(), ana);
    ClienteSse streamBruno = abrir(aplicacoes.a(), bruno);
    streamAna.evento("fila.estado");
    streamBruno.evento("fila.estado");
    assertThat(aplicacoes.a().instancia(ana.id())).isEqualTo(aplicacoes.a().instancia(bruno.id()));
    assertThat(
            aplicacoes
                .b()
                .contexto
                .getBean(io.micrometer.core.instrument.MeterRegistry.class)
                .get("duora.eventos.streams")
                .gauge()
                .value())
        .isZero();
    aplicacoes
        .b()
        .jdbc
        .sql(
            "update fila_espera set ausente_desde = clock_timestamp() - interval '61 seconds' where"
                + " conta_id in (:contas)")
        .param("contas", List.of(ana.id().valor(), bruno.id().valor()))
        .update();
    cicloB();
    String id =
        dados(aplicacoes.a(), streamAna.evento("fila.pareado")).path("encontroId").asString();
    assertThat(
            dados(aplicacoes.a(), streamBruno.evento("fila.pareado")).path("encontroId").asString())
        .isEqualTo(id);
    cicloB(); // Não reivindicados ainda, mas a sala compartilhada permanece viva.
    assertThat(
            aplicacoes
                .b()
                .pedir("GET", "/api/fila", ana.cookie(), null)
                .status(200)
                .corpo()
                .path("encontroId")
                .asString())
        .isEqualTo(id);
    assertThat(participantesAtivos(id)).isEqualTo(2);
    String tokenAna = reivindicar(aplicacoes.b(), id, ana);
    reivindicar(aplicacoes.a(), id, bruno);
    reivindicar(aplicacoes.a(), id, ana);
    aplicacoes.b().pedir("GET", "/api/sala", tokenAna, null).status(404);
    cicloB();
    assertThat(contarContas("fila_espera", ana.id(), bruno.id())).isZero();
    aplicacoes.reiniciarA();
    cicloB();
    assertThat(encontro(aplicacoes.a(), ana).corpo().path("encontroId").asString()).isEqualTo(id);
    assertThat(encontro(aplicacoes.b(), bruno).corpo().path("encontroId").asString()).isEqualTo(id);
    assertThat(aplicacoes.b().contexto.getBean(AberturaDeEncontro.class).encontroAtivoDe(ana.id()))
        .contains(id);
    assertThat(participantesAtivos(id)).isEqualTo(2);
    assertThat(
            aplicacoes
                .b()
                .jdbc
                .sql("select count(*) from encontro where id = :id and origem = 'PUBLICO'")
                .param("id", UUID.fromString(id))
                .query(Long.class)
                .single())
        .isOne();
    aplicacoes.b().pedir("POST", "/api/encontro/sair", ana.cookie(), null).status(204);
  }

  @Test
  void presencaViaGetEncontroEmAVisivelEmB() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bruno = conta("Bruno");
    aplicacoes.a().pedir("POST", "/api/fila", ana.cookie(), Map.of()).status(200);
    aplicacoes.b().pedir("POST", "/api/fila", bruno.cookie(), Map.of()).status(200);
    ClienteSse streamAna = abrir(aplicacoes.a(), ana);
    ClienteSse streamBruno = abrir(aplicacoes.b(), bruno);
    streamAna.evento("fila.estado");
    streamBruno.evento("fila.estado");
    aplicacoes
        .b()
        .jdbc
        .sql(
            "update fila_espera set ausente_desde = clock_timestamp() - interval '61 seconds' where"
                + " conta_id in (:contas)")
        .param("contas", List.of(ana.id().valor(), bruno.id().valor()))
        .update();
    cicloB();
    String id =
        dados(aplicacoes.a(), streamAna.evento("fila.pareado")).path("encontroId").asString();
    dados(aplicacoes.a(), streamBruno.evento("fila.pareado"));

    encontro(aplicacoes.a(), ana);

    assertThat(aplicacoes.b().contexto.getBean(AberturaDeEncontro.class).presente(id, ana.id()))
        .isTrue();
    assertThat(aplicacoes.b().contexto.getBean(AberturaDeEncontro.class).presente(id, bruno.id()))
        .isFalse();
    JsonNode visaoBruno = encontro(aplicacoes.b(), bruno).corpo();
    assertThat(visaoBruno.path("parceiro").path("conectado").asBoolean()).isTrue();
    cicloB();
    assertThat(
            aplicacoes
                .b()
                .jdbc
                .sql("select versao from encontro where id = :id")
                .param("id", UUID.fromString(id))
                .query(Long.class)
                .single())
        .isZero();
    assertThat(aplicacoes.b().contexto.getBean(AberturaDeEncontro.class).encontroAtivoDe(ana.id()))
        .contains(id);
    aplicacoes.b().pedir("POST", "/api/encontro/sair", ana.cookie(), null).status(204);
  }

  @Test
  void duraveisOrdenadosEEfemerosSemReplayAtravessamAsPortas() throws Exception {
    ContaDeTeste dona = conta("Ana");
    ClienteSse primeiro = abrir(aplicacoes.a(), dona);
    aplicacoes.b().publicar(dona.id(), "fila.primeiro", Map.of("n", 1));
    String um = Objects.requireNonNull(primeiro.evento("fila.primeiro").id());
    aplicacoes
        .b()
        .contexto
        .getBean(CanalDeEventos.class)
        .publicarEfemero(dona.id(), new Evento("fila.temporario", Map.of("n", 0)));
    assertThat(primeiro.evento("fila.temporario").id()).isNull();
    aplicacoes.b().publicar(dona.id(), "fila.segundo", Map.of("n", 2));
    String dois = Objects.requireNonNull(primeiro.evento("fila.segundo").id());
    aplicacoes.b().publicar(dona.id(), "fila.terceiro", Map.of("n", 3));
    String tres = Objects.requireNonNull(primeiro.evento("fila.terceiro").id());
    assertThat(Long.parseLong(dois)).isGreaterThan(Long.parseLong(um));
    assertThat(Long.parseLong(tres)).isGreaterThan(Long.parseLong(dois));
    primeiro.close();
    ClienteSse replay =
        aplicacoes.stream(aplicacoes.b(), dona.cookie(), Map.of("Last-Event-ID", um));
    assertThat(replay.status()).isEqualTo(200);
    assertThat(replay.evento("fila.segundo").id()).isEqualTo(dois);
    assertThat(replay.evento("fila.terceiro").id()).isEqualTo(tres);
    aplicacoes.a().publicar(dona.id(), "fila.replayConcluido", Map.of());
    replay.evento("fila.replayConcluido");
    assertThat(replay.recebidos()).noneMatch(bloco -> "fila.temporario".equals(bloco.evento()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void logoutEmAFechaStreamHttpEmB(boolean publicacaoConcorrente) throws Exception {
    ContaDeTeste dona = conta("Ana");
    ClienteSse cliente = abrir(aplicacoes.b(), dona);
    aplicacoes.a().publicar(dona.id(), "fila.autorizado", Map.of());
    cliente.evento("fila.autorizado");
    long inicio;
    if (publicacaoConcorrente) {
      CountDownLatch gravou = new CountDownLatch(1);
      CountDownLatch liberar = new CountDownLatch(1);
      try (var executor = Executors.newSingleThreadExecutor()) {
        Future<?> publicacao =
            executor.submit(() ->
                aplicacoes
                    .a()
                    .contexto
                    .getBean(TransactionTemplate.class)
                    .executeWithoutResult(_ -> {
                      aplicacoes
                          .a()
                          .contexto
                          .getBean(CanalDeEventos.class)
                          .publicar(dona.id(), new Evento("fila.concorrenteProibido", Map.of()));
                      gravou.countDown();
                      aguardar(liberar);
                    }));
        try {
          assertThat(gravou.await(10, TimeUnit.SECONDS)).isTrue();
          inicio = System.nanoTime();
          aplicacoes.a().pedir("POST", "/api/conta/sair", dona.cookie(), null).status(204);
        } finally {
          liberar.countDown();
        }
        publicacao.get(10, TimeUnit.SECONDS);
      }
    } else {
      inicio = System.nanoTime();
      aplicacoes.a().pedir("POST", "/api/conta/sair", dona.cookie(), null).status(204);
    }
    aplicacoes.a().publicar(dona.id(), "fila.proibidoDepoisDoFencing", Map.of());
    aplicacoes
        .a()
        .contexto
        .getBean(CanalDeEventos.class)
        .publicarEfemero(dona.id(), new Evento("fila.efemeroProibido", Map.of()));
    verificarRevogacao(cliente, dona, inicio);
    assertThat(cliente.recebidos())
        .noneMatch(bloco -> "fila.concorrenteProibido".equals(bloco.evento()));
  }

  @Test
  void banimentoEmAEntregaModeracaoContaEmBAntesDoFechamento() throws Exception {
    ContaDeTeste admin = conta("Mod");
    ContaDeTeste alvo = conta("AlvoBanido");
    ClienteSse cliente = abrir(aplicacoes.b(), alvo);
    aplicacoes.a().publicar(alvo.id(), "fila.antesDoBanimento", Map.of());
    cliente.evento("fila.antesDoBanimento");

    long inicio = System.nanoTime();
    boolean banido =
        aplicacoes
            .a()
            .contexto
            .getBean(Banimentos.class)
            .banir(alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id());
    assertThat(banido).isTrue();

    Bloco aviso = cliente.evento("moderacao.conta");
    JsonNode payload = dados(aplicacoes.b(), aviso);
    assertThat(payload.path("situacao").asString()).isEqualTo("BANIDA");
    assertThat(payload.path("motivo").asString())
        .isEqualTo("Foto de perfil com conteúdo proibido.");
    verificarRevogacao(cliente, alvo, inicio);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void exclusaoRedigeSalaRemotaSemRessuscitarReplay(boolean publicacaoConcorrente)
      throws Exception {
    ContaDeTeste ana = conta("ApelidoPrivadoAna");
    ContaDeTeste bruno = conta("ApelidoPrivadoBruno");
    String chaveCriar = UUID.randomUUID().toString();
    String chaveEntrar = UUID.randomUUID().toString();
    Resposta criada = privado(ana, chaveCriar);
    String id = criada.corpo().path("encontroId").asString();
    String convite = criada.corpo().path("convite").asString();
    aplicacoes
        .b()
        .pedir(
            "POST",
            "/api/encontros/privados/entrar",
            bruno.cookie(),
            Map.of("convite", convite),
            Map.of("Idempotency-Key", chaveEntrar))
        .status(200);
    reivindicar(aplicacoes.b(), id, ana);
    reivindicar(aplicacoes.a(), id, bruno);
    aplicacoes.a().pedir("POST", "/api/encontro/abertura", ana.cookie(), null).status(200);
    aplicacoes.b().pedir("POST", "/api/encontro/abertura", bruno.cookie(), null).status(200);
    aplicacoes
        .a()
        .pedir("POST", "/api/encontro/pecas", ana.cookie(), colocar("telescopio", "C1", 0))
        .status(200);
    ClienteSse cliente = abrir(aplicacoes.b(), ana);
    ClienteSse sobrevivente = abrir(aplicacoes.b(), bruno);
    aplicacoes.a().publicar(bruno.id(), "fila.controleAntesDaExclusao", Map.of());
    sobrevivente.evento("fila.controleAntesDaExclusao");
    aplicacoes.a().publicar(ana.id(), "fila.autorizado", Map.of());
    cliente.evento("fila.autorizado");
    assertThat(participantesAtivos(id)).isEqualTo(2);
    assertThat(contarContas("stream_conta", ana.id())).isOne();
    assertThat(contarContas("stream_sse", ana.id())).isOne();
    long inicio = excluirComPublicacao(ana, publicacaoConcorrente);
    verificarRevogacao(cliente, ana, inicio);
    aplicacoes.a().publicar(bruno.id(), "fila.controleDepoisDaExclusao", Map.of());
    sobrevivente.evento("fila.controleDepoisDaExclusao");
    aplicacoes
        .a()
        .contexto
        .getBean(CanalDeEventos.class)
        .publicarEfemero(bruno.id(), new Evento("fila.controleEfemero", Map.of()));
    sobrevivente.evento("fila.controleEfemero");
    assertThat(cliente.recebidos())
        .noneMatch(bloco ->
            "fila.controleDepoisDaExclusao".equals(bloco.evento())
                || "fila.controleEfemero".equals(bloco.evento()));
    List<String> recebidos =
        cliente.recebidos().stream().map(Bloco::evento).filter(Objects::nonNull).toList();
    if (publicacaoConcorrente) {
      // O publicado durante a espera pode já estar em voo antes do fencing.
      assertThat(recebidos)
          .contains("fila.autorizado")
          .containsOnly("fila.autorizado", "fila.antesDaExclusao");
    } else {
      assertThat(recebidos).containsExactly("fila.autorizado");
    }
    assertThat(contarContas("evento_conta", ana.id())).isZero();
    assertThat(contarContas("stream_conta", ana.id())).isZero();
    assertThat(contarContas("stream_sse", ana.id())).isZero();
    assertThat(contarContas("participante_encontro", ana.id())).isZero();
    assertThat(participantesAtivos(id)).isZero();
    String estadoEncerrado =
        aplicacoes
            .b()
            .jdbc
            .sql(
                "select estado::text from encontro where id = :id and convite_resumo is null"
                    + " and encerrado_em is not null and motivo = 'CONTA_EXCLUIDA'")
            .param("id", UUID.fromString(id))
            .query(String.class)
            .single();
    assertThat(estadoEncerrado).doesNotContain("ApelidoPrivadoAna");
    aplicacoes.b().pedir("GET", "/api/encontro", bruno.cookie(), null).status(204);
    aplicacoes.a().pedir("GET", "/api/encontro", ana.cookie(), null).status(401);
    aplicacoes
        .b()
        .pedir("POST", "/api/encontro/pecas", bruno.cookie(), colocar("banco", "C2", 1))
        .status(404);
    // O cache idempotente pode devolver o id antigo ao sobrevivente; não pode recriar a sala.
    aplicacoes
        .a()
        .pedir(
            "POST",
            "/api/encontros/privados/entrar",
            bruno.cookie(),
            Map.of("convite", convite),
            Map.of("Idempotency-Key", chaveEntrar))
        .status(200);
    aplicacoes
        .a()
        .pedir("POST", "/api/encontros/" + id + "/assento", bruno.cookie(), null)
        .status(404);
    aplicacoes
        .b()
        .pedir(
            "POST",
            "/api/encontros/privados",
            ana.cookie(),
            Map.of("cenario", "terraco"),
            Map.of("Idempotency-Key", chaveCriar))
        .status(401);
    aplicacoes
        .b()
        .pedir(
            "POST",
            "/api/encontros/privados/entrar",
            bruno.cookie(),
            Map.of("convite", convite),
            Map.of("Idempotency-Key", UUID.randomUUID().toString()))
        .status(404);
    assertThat(participantesAtivos(id)).isZero();
    assertThat(contarContas("participante_encontro", ana.id(), bruno.id()))
        .as(
            "lápide da conta excluída não mantém participação, e o par foi liberado no encerramento")
        .isLessThanOrEqualTo(1);
    assertThat(
            aplicacoes.a().contexto.getBean(AberturaDeEncontro.class).encontroAtivoDe(bruno.id()))
        .isEmpty();
  }

  @Test
  void limiteGlobalEShutdownPreservamOutroNo() throws Exception {
    ContaDeTeste dona = conta("Ana");
    ClienteSse primeiro = abrir(aplicacoes.a(), dona);
    UUID antigoA = aplicacoes.a().instancia(dona.id());
    ClienteSse segundo = abrir(aplicacoes.b(), dona);
    Set<UUID> instanciasAntes = instancias(dona.id());
    assertThat(instanciasAntes).hasSize(2).contains(antigoA);
    ClienteSse terceiro = abrir(aplicacoes.a(), dona);
    ClienteSse quarto = abrir(aplicacoes.b(), dona);
    primeiro.evento("stream.substituido");
    primeiro.fimAntesDe(System.nanoTime() + Duration.ofSeconds(3).toNanos());
    assertThat(leasesValidos(dona.id())).isEqualTo(3);
    aplicacoes.b().publicar(dona.id(), "fila.tresGlobais", Map.of());
    segundo.evento("fila.tresGlobais");
    terceiro.evento("fila.tresGlobais");
    quarto.evento("fila.tresGlobais");
    try {
      aplicacoes.pararA();
      terceiro.fimAntesDe(System.nanoTime() + Duration.ofSeconds(3).toNanos());
      assertThat(leasesValidos(dona.id())).isEqualTo(2);
      aplicacoes.b().publicar(dona.id(), "fila.soB", Map.of());
      segundo.evento("fila.soB");
      quarto.evento("fila.soB");
      assertThat(aplicacoes.b().contexto.getBean(CanalDeEventos.class).conectada(dona.id()))
          .isTrue();
      assertThat(segundo.recebidos())
          .noneMatch(bloco -> "stream.substituido".equals(bloco.evento()));
      assertThat(quarto.recebidos())
          .noneMatch(bloco -> "stream.substituido".equals(bloco.evento()));
    } finally {
      aplicacoes.iniciarA();
    }
    ClienteSse nova = abrir(aplicacoes.a(), dona);
    Set<UUID> instanciasDepois = instancias(dona.id());
    assertThat(instanciasDepois).hasSize(2).doesNotContain(antigoA);
    assertThat(
            instanciasDepois.stream()
                .filter(instancia -> !instanciasAntes.contains(instancia))
                .toList())
        .as("novo UUID de A precisa ser diferente tanto do A anterior quanto de B")
        .hasSize(1);
    assertThat(instanciasDepois.stream().filter(instanciasAntes::contains).toList())
        .as("o mesmo UUID de B continua vivo")
        .hasSize(1);
    assertThat(leasesValidos(dona.id())).isEqualTo(3);
    aplicacoes.b().publicar(dona.id(), "fila.novoA", Map.of());
    nova.evento("fila.novoA");
    segundo.evento("fila.novoA");
    quarto.evento("fila.novoA");
  }

  /**
   * HTTP de exclusão já começou e espera a guarda real de salas. Uma publicação válida termina
   * nesse intervalo; soltamos a guarda antes de medir o orçamento saudável do fencing.
   */
  private long excluirComPublicacao(ContaDeTeste dona, boolean concorrente) throws Exception {
    if (!concorrente) {
      long inicio = System.nanoTime();
      aplicacoes
          .a()
          .pedir("POST", "/api/conta/exclusao", dona.cookie(), Map.of("confirmo", true))
          .status(204);
      return inicio;
    }
    CountDownLatch travou = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    AtomicInteger pid = new AtomicInteger();
    AtomicInteger pidAlheio = new AtomicInteger();
    try (var executor = Executors.newFixedThreadPool(3)) {
      Future<?> guarda =
          executor.submit(() ->
              aplicacoes
                  .b()
                  .contexto
                  .getBean(TransactionTemplate.class)
                  .executeWithoutResult(_ -> {
                    aplicacoes.b().contexto.getBean(AberturaDeEncontro.class).travarEstado();
                    pid.set(
                        aplicacoes
                            .b()
                            .jdbc
                            .sql("select pg_backend_pid()")
                            .query(Integer.class)
                            .single());
                    travou.countDown();
                    aguardar(liberar);
                  }));
      try {
        assertThat(travou.await(10, TimeUnit.SECONDS)).isTrue();
        // Outro consumidor real da registry em A, sem a barreira da conta, como o Varredor.
        Future<?> alheio =
            executor.submit(() ->
                aplicacoes
                    .a()
                    .contexto
                    .getBean(TransactionTemplate.class)
                    .executeWithoutResult(_ -> {
                      pidAlheio.set(
                          aplicacoes
                              .a()
                              .jdbc
                              .sql("select pg_backend_pid()")
                              .query(Integer.class)
                              .single());
                      aplicacoes.a().contexto.getBean(AberturaDeEncontro.class).travarEstado();
                    }));
        esperar(() ->
            pidAlheio.get() > 0
                && aplicacoes
                    .b()
                    .jdbc
                    .sql("select :holder = any(pg_blocking_pids(:waiter))")
                    .param("holder", pid.get())
                    .param("waiter", pidAlheio.get())
                    .query(Boolean.class)
                    .single());
        assertThat(pidsDaExclusaoEsperando(dona.id(), pid.get()))
            .as("waiter alheio de A não comprova exclusão da conta")
            .isEmpty();
        Future<Resposta> exclusao =
            executor.submit(() ->
                aplicacoes
                    .a()
                    .pedir("POST", "/api/conta/exclusao", dona.cookie(), Map.of("confirmo", true)));
        esperar(() -> !pidsDaExclusaoEsperando(dona.id(), pid.get()).isEmpty());
        assertThat(pidsDaExclusaoEsperando(dona.id(), pid.get()))
            .as("backend da exclusão identificado pela conta, distinto do waiter alheio")
            .hasSize(1)
            .doesNotContain(pidAlheio.get());
        // A conta ainda está ativa; o DELETE dos eventos ainda não começou.
        aplicacoes.b().publicar(dona.id(), "fila.antesDaExclusao", Map.of());
        assertThat(contarContas("evento_conta", dona.id())).isGreaterThan(1);
        long inicio = System.nanoTime();
        liberar.countDown();
        guarda.get(10, TimeUnit.SECONDS);
        alheio.get(10, TimeUnit.SECONDS);
        exclusao.get(10, TimeUnit.SECONDS).status(204);
        return inicio;
      } finally {
        liberar.countDown();
      }
    }
  }

  /** A exclusão segura a barreira da conta antes de esperar a registry, no mesmo backend/tx. */
  @Test
  void entradaAutenticadaNaoRessuscitaFilaDepoisDaExclusao() throws Exception {
    ContaDeTeste dona = conta("FilaExcluida");
    No a = aplicacoes.a();
    No b = aplicacoes.b();
    try (var executor = Executors.newSingleThreadExecutor()) {
      try (var pausa =
          a.contexto.getBean(PausasDaFilaDeTeste.class).aposResumo(dona.id(), a.jdbc)) {
        Future<Resposta> entrada =
            executor.submit(() -> a.pedir("POST", "/api/fila", dona.cookie(), Map.of()));
        pausa.esperar(false);
        // O controller já autenticou e a leitura real da conta retornou; o POST ainda não
        // iniciou TX.
        b.pedir("POST", "/api/conta/exclusao", dona.cookie(), Map.of("confirmo", true)).status(204);
        assertThat(estadoDaConta(dona.id())).isEqualTo("EXCLUIDA");
        assertThat(contarContas("fila_espera", dona.id())).isZero();
        assertThat(contarContas("evento_conta", dona.id())).isZero();
        pausa.liberar();
        Resposta resposta = entrada.get(10, TimeUnit.SECONDS);
        assertSoftly(verificar -> {
          verificar
              .assertThat(resposta.codigo())
              .as("entrada já autenticada recusada")
              .isEqualTo(422);
          verificar
              .assertThat(resposta.corpo().path("codigo").asString())
              .isEqualTo("PERFIL_INCOMPLETO");
          verificar
              .assertThat(contarContas("fila_espera", dona.id()))
              .as("fila não ressuscita")
              .isZero();
          verificar
              .assertThat(contarContas("evento_conta", dona.id()))
              .as("evento não ressuscita")
              .isZero();
        });
      }
    }
  }

  @Test
  void exclusaoEsperaEntradaProtegidaEApagaSeuCommit() throws Exception {
    ContaDeTeste dona = conta("EntradaPrimeiro");
    No a = aplicacoes.a();
    No b = aplicacoes.b();
    try (var executor = Executors.newFixedThreadPool(2)) {
      try (var pausa =
          a.contexto.getBean(PausasDaFilaDeTeste.class).antesDoCommit(dona.id(), a.jdbc, false)) {
        Future<Resposta> entrada =
            executor.submit(() -> a.pedir("POST", "/api/fila", dona.cookie(), Map.of()));
        pausa.esperar(true);
        // INSERT e evento reais ainda estão invisíveis ao outro nó, no mesmo commit
        // pendente.
        assertThat(contarContas("fila_espera", dona.id())).isZero();
        assertThat(contarContas("evento_conta", dona.id())).isZero();
        Future<Resposta> exclusao =
            executor.submit(() ->
                b.pedir("POST", "/api/conta/exclusao", dona.cookie(), Map.of("confirmo", true)));
        esperar(() -> exclusaoEsperaBarreiraDaConta(dona.id(), pausa.pid()));
        assertThat(exclusao.isDone()).isFalse();
        pausa.liberar();
        entrada.get(10, TimeUnit.SECONDS).status(200);
        exclusao.get(10, TimeUnit.SECONDS).status(204);
        assertThat(estadoDaConta(dona.id())).isEqualTo("EXCLUIDA");
        assertThat(contarContas("fila_espera", dona.id())).isZero();
        assertThat(contarContas("evento_conta", dona.id())).isZero();
      }
    }
  }

  @Test
  void rollbackDaEntradaPreservaLocalizacaoEFilaSemEvento() throws Exception {
    ContaDeTeste dona = conta("RollbackDaFila");
    No a = aplicacoes.a();
    a.pedir(
            "PUT",
            "/api/perfil/localizacao",
            dona.cookie(),
            Map.of("latitude", -23.55, "longitude", -46.63))
        .status(204);
    String anterior = celula(dona.id());
    Map<String, Double> outra = Map.of("latitude", -22.90, "longitude", -43.17);
    try (var executor = Executors.newSingleThreadExecutor()) {
      try (var pausa =
          a.contexto.getBean(PausasDaFilaDeTeste.class).antesDoCommit(dona.id(), a.jdbc, true)) {
        Future<Resposta> entrada =
            executor.submit(() -> a.pedir("POST", "/api/fila", dona.cookie(), outra));
        pausa.esperar(true);
        pausa.liberar();
        entrada.get(10, TimeUnit.SECONDS).status(500);
        assertSoftly(verificar -> {
          verificar.assertThat(contarContas("fila_espera", dona.id())).isZero();
          verificar.assertThat(contarContas("evento_conta", dona.id())).isZero();
          verificar
              .assertThat(celula(dona.id()))
              .as("localização participa do rollback")
              .isEqualTo(anterior);
        });
      }
    }
    a.pedir("POST", "/api/fila", dona.cookie(), outra).status(200);
    assertThat(celula(dona.id())).isNotEqualTo(anterior);
    assertThat(contarContas("fila_espera", dona.id())).isOne();
    assertThat(contarContas("evento_conta", dona.id())).isOne();
  }

  private boolean exclusaoEsperaBarreiraDaConta(ContaId conta, int holder) {
    return aplicacoes
        .b()
        .jdbc
        .sql(
            """
            select exists (
              select 1 from pg_locks l join pg_stat_activity a on a.pid = l.pid
              where l.locktype = 'advisory' and not l.granted and l.objsubid = 2
                and l.database = (select oid from pg_database where datname = current_database())
                and l.classid::bigint = (hashtext('duora.encontros.conta:')::bigint & 4294967295)
                and l.objid::bigint = :conta and a.application_name = 'duora-multi-b'
                and :holder = any(pg_blocking_pids(l.pid)))
            """)
        .param("conta", Integer.toUnsignedLong(conta.valor().hashCode()))
        .param("holder", holder)
        .query(Boolean.class)
        .single();
  }

  private String estadoDaConta(ContaId conta) {
    return aplicacoes
        .b()
        .jdbc
        .sql("select estado from conta where id = :conta")
        .param("conta", conta.valor())
        .query(String.class)
        .single();
  }

  private String celula(ContaId conta) {
    return aplicacoes
        .b()
        .jdbc
        .sql("select celula from localizacao where conta_id = :conta")
        .param("conta", conta.valor())
        .query(String.class)
        .single();
  }

  /** A exclusão segura a barreira da conta antes de esperar a registry, no mesmo backend/tx. */
  private List<Integer> pidsDaExclusaoEsperando(ContaId conta, int holder) {
    return aplicacoes
        .b()
        .jdbc
        .sql(
            """
            select atividade.pid
            from pg_stat_activity atividade
            join pg_locks conta on conta.pid = atividade.pid
            join pg_locks registry on registry.pid = atividade.pid
              and registry.virtualtransaction = conta.virtualtransaction
            where atividade.datname = current_database()
              and atividade.application_name = :aplicacao
              and atividade.state = 'active' and atividade.wait_event_type = 'Lock'
              and :holder = any(pg_blocking_pids(atividade.pid))
              and conta.locktype = 'advisory' and conta.granted and conta.mode = 'ExclusiveLock'
              and conta.database = (select oid from pg_database where datname = current_database())
              and conta.objsubid = 2
              and conta.classid::bigint = (hashtext('duora.encontros.conta:')::bigint & 4294967295)
              and conta.objid::bigint = :chaveConta
              and registry.locktype = 'advisory' and not registry.granted
              and registry.mode = 'ExclusiveLock' and registry.objsubid = 2
              and registry.database = conta.database
              and registry.classid::bigint = (hashtext('duora.salas.registry')::bigint & 4294967295)
              and registry.objid::bigint = 0
            """)
        .param(
            "aplicacao",
            Objects.requireNonNull(
                aplicacoes.a().contexto.getEnvironment().getProperty("spring.application.name")))
        .param("holder", holder)
        // pg_locks expõe as duas chaves int como oid sem sinal.
        .param("chaveConta", Integer.toUnsignedLong(conta.valor().hashCode()))
        .query(Integer.class)
        .list();
  }

  private void verificarRevogacao(ClienteSse cliente, ContaDeTeste dona, long inicio)
      throws Exception {
    // EOF é só uma das provas: também verificamos ausência de envelopes e presença SQL negada.
    cliente.fimAntesDe(inicio + Duration.ofSeconds(3).toNanos());
    assertThat(cliente.recebidos())
        .noneMatch(bloco ->
            "fila.proibidoDepoisDoFencing".equals(bloco.evento())
                || "fila.efemeroProibido".equals(bloco.evento()));
    assertThat(aplicacoes.b().contexto.getBean(CanalDeEventos.class).conectada(dona.id()))
        .isFalse();
    assertThat(leasesValidos(dona.id())).isZero();
    ClienteSse recusado =
        aplicacoes.stream(aplicacoes.b(), dona.cookie(), Map.of("Last-Event-ID", "0"));
    assertThat(recusado.status()).isEqualTo(401);
    recusado.fimAntesDe(System.nanoTime() + Duration.ofSeconds(3).toNanos());
    assertThat(recusado.recebidos()).noneMatch(bloco -> bloco.evento() != null);
  }

  private ContaDeTeste conta(String apelido) {
    return aplicacoes.a().contas().criar(apelido, NASCIMENTO);
  }

  private Resposta privado(ContaDeTeste conta, String chave) throws Exception {
    return aplicacoes
        .a()
        .pedir(
            "POST",
            "/api/encontros/privados",
            conta.cookie(),
            Map.of("cenario", "terraco"),
            Map.of("Idempotency-Key", chave))
        .status(201);
  }

  private ClienteSse abrir(No no, ContaDeTeste conta) throws Exception {
    ClienteSse cliente = aplicacoes.stream(no, conta.cookie());
    assertThat(cliente.status()).isEqualTo(200);
    return cliente;
  }

  private static Resposta sala(No no, String assento) throws Exception {
    return no.pedir("GET", "/api/sala", assento, null).status(200);
  }

  private static Resposta encontro(No no, ContaDeTeste conta) throws Exception {
    return no.pedir("GET", "/api/encontro", conta.cookie(), null).status(200);
  }

  private static String reivindicar(No no, String id, ContaDeTeste conta) throws Exception {
    return no.pedir("POST", "/api/encontros/" + id + "/assento", conta.cookie(), null)
        .status(200)
        .assento();
  }

  private static Map<String, Object> colocar(String peca, String lugar, long versao) {
    return Map.of("peca", peca, "lugar", lugar, "versaoEsperada", versao);
  }

  private static JsonNode dados(No no, Bloco bloco) {
    return no.json.readTree(Objects.requireNonNull(bloco.dados()));
  }

  private void cicloB() {
    aplicacoes.b().contexto.getBean(CicloDePareamento.class).executar();
  }

  private long contarContas(String tabela, ContaId... contas) {
    return aplicacoes
        .b()
        .jdbc
        .sql("select count(*) from " + tabela + " where conta_id in (:contas)")
        .param("contas", java.util.Arrays.stream(contas).map(ContaId::valor).toList())
        .query(Long.class)
        .single();
  }

  private long participantesAtivos(String id) {
    return aplicacoes
        .b()
        .jdbc
        .sql("select count(*) from participante_encontro where encontro_id = :id and ativo")
        .param("id", UUID.fromString(id))
        .query(Long.class)
        .single();
  }

  private long leasesValidos(ContaId conta) {
    return aplicacoes
        .b()
        .jdbc
        .sql(
            """
            select count(*) from stream_sse s join stream_conta g on g.conta_id = s.conta_id
            join sessao se on se.id = s.sessao_id and se.conta_id = s.conta_id
            join conta c on c.id = s.conta_id
            where s.conta_id = :conta and c.estado = 'ATIVA' and se.expira_em > clock_timestamp()
              and s.geracao = g.geracao and not s.substituido
              and s.vence_em > clock_timestamp() and s.termina_em > clock_timestamp()
            """)
        .param("conta", conta.valor())
        .query(Long.class)
        .single();
  }

  private Set<UUID> instancias(ContaId conta) {
    return Set.copyOf(
        aplicacoes
            .b()
            .jdbc
            .sql(
                "select distinct instancia_id from stream_sse where conta_id = :conta and not"
                    + " substituido")
            .param("conta", conta.valor())
            .query(UUID.class)
            .list());
  }

  private static void aguardar(CountDownLatch trava) {
    try {
      assertThat(trava.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException falha) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(falha);
    }
  }

  private static void esperar(BooleanSupplier condicao) throws InterruptedException {
    long limite = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (!condicao.getAsBoolean()) {
      assertThat(System.nanoTime()).as("condição SQL dentro do prazo").isLessThan(limite);
      Thread.sleep(10);
    }
  }
}
