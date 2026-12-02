package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.sala.CodigoSala;
import bipotheking.net.duora.web.BancoDeTeste;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

/** A perda do registry local entre dois processos não pode perder autorização nem progresso. */
class SalasCompartilhadasTest extends BancoDeTeste {

  @Autowired private HikariDataSource origem;
  @Autowired private CatalogoDeCenarios catalogo;
  @Autowired private JsonMapper json;
  @Autowired private ContasDeTeste contas;

  private NosDeSalasDeTeste noA;
  private NosDeSalasDeTeste noB;

  @BeforeEach
  void abrirNos() {
    noA = novoNo();
    noB = novoNo();
  }

  @AfterEach
  void fecharNos() {
    noA.close();
    noB.close();
  }

  @Test
  void alternarInstanciaPreservaTokenVersaoEJogo() {
    Encontros.Entrada ana = noA.salas().criar(Apelido.de("Ana"), Terraco.CENARIO);
    Encontros.Entrada bruno =
        assertDoesNotThrow(() -> noB.salas().entrar(ana.visao().convite(), Apelido.de("Bruno")));
    assertThat(consultar(noB.salas(), ana).parceiro().nome()).isEqualTo("Bruno");
    sala(noA.salas(), ana).tocarAbertura(Assento.A);
    sala(noB.salas(), bruno).tocarAbertura(Assento.B);
    sala(noB.salas(), ana).colocar(Assento.A, Terraco.TELESCOPIO, Optional.of(Terraco.C1), 0);

    Visao depois = consultar(noA.salas(), bruno);
    assertThat(depois.versao()).isEqualTo(1);
    assertThat(depois.abertura().acesa()).isTrue();
    assertThat(depois.pecas())
        .filteredOn(p -> p instanceof Visao.PecaDoParceiro outra && "C1".equals(outra.lugar()))
        .hasSize(1);
    sala(noA.salas(), bruno).colocar(Assento.B, Terraco.LANTERNA, Optional.of(Terraco.R2), 1);
    sala(noB.salas(), ana).sinalizar(Assento.A, Terraco.LANTERNA, Terraco.L2);
    noA.close();
    noA = novoNo();
    assertThat(consultar(noA.salas(), bruno).sinal().lugar()).isEqualTo("L2");
    sala(noA.salas(), bruno).colocar(Assento.B, Terraco.BANCO, Optional.of(Terraco.C2), 2);
    sala(noB.salas(), ana).colocar(Assento.A, Terraco.MANTA, Optional.of(Terraco.L1), 3);
    sala(noB.salas(), ana).confirmar(Assento.A, true, 4);
    assertThat(consultar(noA.salas(), bruno).prontos().parceiro()).isTrue();
    sala(noA.salas(), bruno).confirmar(Assento.B, true, 4);
    assertThat(consultar(noB.salas(), ana).fase()).isEqualTo("REVELADO");
    sala(noB.salas(), ana).pedirAjuste(Assento.A);
    assertThat(consultar(noA.salas(), bruno).ajuste().deAssento()).isEqualTo(Assento.A);
    sala(noA.salas(), bruno).pedirAjuste(Assento.B);
    assertThat(consultar(noB.salas(), ana).fase()).isEqualTo("MONTANDO");
    assertThat(consultar(noA.salas(), bruno).versao()).isEqualTo(5);
  }

  @Test
  void reivindicarRotacionaTokenGlobalmente() {
    var ana = contas.criarAtiva().id();
    var bruno = contas.criarAtiva().id();
    String id =
        noA.salas()
            .criarPareada(ana, Apelido.de("Ana"), bruno, Apelido.de("Bruno"), Terraco.CENARIO);
    Encontros.Entrada primeira = assertDoesNotThrow(() -> noB.salas().reivindicar(id, ana));
    Encontros.Entrada segunda = noA.salas().reivindicar(id, ana);

    assertCodigo(() -> consultar(noB.salas(), primeira), Codigo.SALA_INEXISTENTE);
    assertCodigo(() -> consultar(noB.salas(), segunda), Codigo.SALA_INEXISTENTE);
    assertThat(noB.salas().consultar(ana).orElseThrow().voce().assento()).isEqualTo(Assento.A);
    assertThat(
            noB.jdbc()
                .sql("select count(*) from sala_assento where token_resumo = :resumo")
                .param("resumo", Segredos.resumo(primeira.token()))
                .query(Integer.class)
                .single())
        .isZero();
    assertThat(
            noB.jdbc()
                .sql("select count(*) from sala_assento where token_resumo = :resumo")
                .param("resumo", Segredos.resumo(segunda.token()))
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    assertThat(noB.salas().presente(id, ana)).isTrue();
    assertThat(noA.salas().presente(id, bruno)).isFalse();
  }

  @Test
  void reiniciarFacadePreservaReservaEConvite() {
    var ana = contas.criarAtiva().id();
    var bruno = contas.criarAtiva().id();
    Encontros.Privada criada = noA.salas().criarPrivada(ana, Apelido.de("Ana"), Terraco.CENARIO);
    noA.close();
    noA = novoNo();

    Encontros.Entrada entrada = assertDoesNotThrow(() -> noA.salas().reivindicar(criada.id(), ana));
    assertThat(entrada.visao().convite()).isEqualTo(criada.convite().valor());
    noB.salas().entrarPrivado(criada.convite().valor(), bruno, Apelido.de("Bruno"));
    noB.close();
    noB = novoNo();
    assertThat(noB.salas().salaAtivaDe(bruno)).contains(criada.id());
    assertThat(noB.salas().presente(criada.id(), bruno)).isFalse();
    assertThat(noA.salas().consultar(ana).orElseThrow().convite()).isNull();
    assertThat(noA.salas().consultar(ana).orElseThrow().parceiro()).isNull();
    assertThat(noB.salas().reivindicar(criada.id(), bruno).visao().parceiro().nome())
        .isEqualTo("Ana");
  }

  @Test
  void cotasDeAnonimasSaoGlobais() {
    for (int i = 0; i < 20; i++) {
      (i % 2 == 0 ? noA : noB).salas().criar(Apelido.de("Visitante"), Terraco.CENARIO);
    }

    assertCodigo(
        () -> noB.salas().criar(Apelido.de("Outra"), Terraco.CENARIO), Codigo.LIMITE_SALAS);
    assertThat(noA.salas().total()).isEqualTo(20);
    assertThat(noB.salas().total()).isEqualTo(20);
  }

  @Test
  void quarentaLapidesAnonimasSaoContadasNosDoisNos() {
    Encontros.Entrada primeira = null;
    Encontros.Entrada ultima = null;
    for (int i = 0; i < 40; i++) {
      Encontros salas = (i % 2 == 0 ? noA : noB).salas();
      ultima = salas.criar(Apelido.de("Visitante"), Terraco.CENARIO);
      if (primeira == null) {
        primeira = ultima;
      }
      sala(salas, ultima).sair();
      relogio.avancar(Duration.ofSeconds(1));
    }
    assertThat(noA.salas().total()).isEqualTo(40);
    assertThat(noB.salas().total()).isEqualTo(40);

    noB.salas().criar(Apelido.de("Nova"), Terraco.CENARIO);

    Encontros.Entrada removida = primeira;
    Encontros.Entrada mantida = ultima;
    assertCodigo(() -> consultar(noA.salas(), removida), Codigo.SALA_INEXISTENTE);
    assertCodigo(() -> consultar(noB.salas(), mantida), Codigo.SALA_ENCERRADA);
    assertThat(noA.salas().total()).isEqualTo(40);
  }

  @Test
  void quarentaEncontrosNaoConsomemCotaDasAnonimas() {
    for (int i = 0; i < 40; i++) {
      (i % 2 == 0 ? noA : noB)
          .salas()
          .criarPrivada(contas.criarAtiva().id(), Apelido.de("Pessoa"), Terraco.CENARIO);
    }
    for (int i = 0; i < 20; i++) {
      (i % 2 == 0 ? noA : noB).salas().criar(Apelido.de("Visitante"), Terraco.CENARIO);
    }

    assertThat(noA.salas().total()).isEqualTo(60);
    assertThat(noB.salas().total()).isEqualTo(60);
    var outra = contas.criarAtiva().id();
    assertCodigo(
        () -> noA.salas().criarPrivada(outra, Apelido.de("Outra"), Terraco.CENARIO),
        Codigo.LIMITE_SALAS);
  }

  @Test
  void umaContaNaoCriaEncontrosEmDoisNos() {
    var ana = contas.criarAtiva().id();
    noA.salas().criarPrivada(ana, Apelido.de("Ana"), Terraco.CENARIO);

    assertThatThrownBy(() -> noB.salas().criarPrivada(ana, Apelido.de("Ana"), Terraco.CENARIO))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoSala.JA_EM_ENCONTRO));
    assertThat(noB.salas().total()).isEqualTo(1);
  }

  @Test
  void conviteGlobalTemUmSoVencedor() throws Exception {
    Encontros.Entrada entrada = noA.salas().criar(Apelido.de("Ana"), Terraco.CENARIO);
    CountDownLatch prontas = new CountDownLatch(2);
    CountDownLatch largada = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var a = executor.submit(() -> entrarDepoisDaBarreira(noA.salas(), entrada, prontas, largada));
      var b = executor.submit(() -> entrarDepoisDaBarreira(noB.salas(), entrada, prontas, largada));
      assertThat(prontas.await(5, TimeUnit.SECONDS)).isTrue();
      largada.countDown();
      assertThat(new boolean[] {a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS)})
          .containsExactlyInAnyOrder(true, false);
      assertThat(consultar(noB.salas(), entrada).parceiro()).isNotNull();
    }
  }

  @Test
  void rollbackNaoDeixaSalaOuConviteUtilizavel() {
    Encontros.Entrada[] criada = new Encontros.Entrada[1];
    noA.transacao()
        .executeWithoutResult(status -> {
          criada[0] = noA.salas().criar(Apelido.de("Ana"), Terraco.CENARIO);
          status.setRollbackOnly();
        });

    assertCodigo(
        () -> noA.salas().entrar(criada[0].visao().convite(), Apelido.de("Bruno")),
        Codigo.CONVITE_INVALIDO);
    assertThat(noB.salas().total()).isZero();
  }

  @Test
  void consultarEmOutroNoNaoRenovaInatividade() {
    Encontros.Entrada criada = noA.salas().criar(Apelido.de("Ana"), Terraco.CENARIO);
    relogio.avancar(Duration.ofMinutes(29));
    assertDoesNotThrow(() -> consultar(noB.salas(), criada));
    relogio.avancar(Duration.ofMinutes(1));
    assertCodigo(() -> consultar(noA.salas(), criada), Codigo.SALA_ENCERRADA);
    relogio.avancar(Duration.ofMinutes(5));
    assertCodigo(() -> consultar(noB.salas(), criada), Codigo.SALA_INEXISTENTE);
  }

  @Test
  void presencaVisualVenceNoMesmoInstanteEmOutroNo() {
    Encontros.Entrada ana = noA.salas().criar(Apelido.de("Ana"), Terraco.CENARIO);
    Encontros.Entrada bruno =
        assertDoesNotThrow(() -> noB.salas().entrar(ana.visao().convite(), Apelido.de("Bruno")));
    assertThat(consultar(noA.salas(), ana).parceiro().conectado()).isTrue();
    relogio.avancar(Duration.ofSeconds(15));
    assertThat(consultar(noB.salas(), ana).parceiro().conectado()).isFalse();
    assertThat(consultar(noA.salas(), bruno).parceiro().conectado()).isTrue();
  }

  @Test
  void reservaPrivadaValeExatamenteSessentaSegundos() {
    var ana = contas.criarAtiva().id();
    var bruno = contas.criarAtiva().id();
    Encontros.Privada criada = noA.salas().criarPrivada(ana, Apelido.de("Ana"), Terraco.CENARIO);
    noA.salas().consultar(ana).orElseThrow();
    assertDoesNotThrow(
        () -> noB.salas().entrarPrivado(criada.convite().valor(), bruno, Apelido.de("Bruno")));
    relogio.avancar(Duration.ofSeconds(60));
    assertThat(noB.salas().consultar(ana).orElseThrow().fase()).isEqualTo("AGUARDANDO_PAR");
    relogio.avancar(Duration.ofNanos(1));
    assertThat(noA.salas().consultar(ana)).isEmpty();
    assertThat(
            noA.jdbc()
                .sql("select motivo from sala_compartilhada where id = :id")
                .param("id", criada.id())
                .query(String.class)
                .single())
        .isEqualTo("CANCELADA");
  }

  @Test
  void relogiosLocaisDivergentesNaoAlteramTempoProdutivoSql() {
    Instant antes =
        jdbc.sql("select clock_timestamp()")
            .query((rs, linha) -> rs.getObject(1, OffsetDateTime.class).toInstant())
            .single();
    try (NosDeSalasDeTeste passado =
            new NosDeSalasDeTeste(
                origem,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                LimitesSala.PADRAO,
                catalogo,
                json,
                true);
        NosDeSalasDeTeste futuro =
            new NosDeSalasDeTeste(
                origem,
                Clock.fixed(Instant.parse("2099-01-01T00:00:00Z"), ZoneOffset.UTC),
                LimitesSala.PADRAO,
                catalogo,
                json,
                true)) {
      Encontros.Entrada criada = passado.salas().criar(Apelido.de("Ana"), Terraco.CENARIO);
      assertThat(consultar(futuro.salas(), criada).voce().nome()).isEqualTo("Ana");
      Instant aberta =
          jdbc.sql("select aberta_em from sala_compartilhada")
              .query((rs, linha) -> rs.getObject(1, OffsetDateTime.class).toInstant())
              .single();
      Instant depois =
          jdbc.sql("select clock_timestamp()")
              .query((rs, linha) -> rs.getObject(1, OffsetDateTime.class).toInstant())
              .single();
      assertThat(aberta).isBetween(antes, depois);
      jdbc.sql(
              "update sala_compartilhada set aberta_em = clock_timestamp() - interval '31 minutes',"
                  + " ultima_acao = clock_timestamp() - interval '31 minutes'")
          .update();
      assertCodigo(() -> consultar(passado.salas(), criada), Codigo.SALA_ENCERRADA);
      assertCodigo(() -> consultar(futuro.salas(), criada), Codigo.SALA_ENCERRADA);
      assertThat(
              jdbc.sql(
                      "select count(*) from sala_compartilhada where snapshot is null and"
                          + " convite_valor is null")
                  .query(Integer.class)
                  .single())
          .isEqualTo(1);
    }
  }

  private NosDeSalasDeTeste novoNo() {
    return new NosDeSalasDeTeste(origem, relogio, LimitesSala.PADRAO, catalogo, json);
  }

  private static boolean entrarDepoisDaBarreira(
      Encontros salas, Encontros.Entrada entrada, CountDownLatch prontas, CountDownLatch largada)
      throws InterruptedException {
    prontas.countDown();
    largada.await();
    try {
      salas.entrar(entrada.visao().convite(), Apelido.de("Convidado"));
      return true;
    } catch (ErroApi erro) {
      assertThat(erro.codigo()).isEqualTo(Codigo.CONVITE_INVALIDO);
      return false;
    }
  }

  private record Jogador(Encontros salas, String token) {
    Visao tocarAbertura(Assento quem) {
      return salas.tocarAbertura(Optional.of(token));
    }

    Visao colocar(
        Assento quem,
        bipotheking.net.duora.game.Peca peca,
        Optional<bipotheking.net.duora.game.Lugar> lugar,
        long versao) {
      return salas.colocar(
          Optional.of(token),
          peca.id(),
          lugar.map(bipotheking.net.duora.game.Lugar::id).orElse(null),
          versao);
    }

    Visao sinalizar(
        Assento quem,
        bipotheking.net.duora.game.Peca peca,
        bipotheking.net.duora.game.Lugar lugar) {
      return salas.sinalizar(Optional.of(token), peca.id(), lugar.id());
    }

    Visao confirmar(Assento quem, boolean pronto, long versao) {
      return salas.confirmar(Optional.of(token), pronto, versao);
    }

    Visao pedirAjuste(Assento quem) {
      return salas.pedirAjuste(Optional.of(token));
    }

    void sair() {
      salas.sair(Optional.of(token));
    }
  }

  private static Jogador sala(Encontros salas, Encontros.Entrada entrada) {
    return new Jogador(salas, entrada.token());
  }

  private static Visao consultar(Encontros salas, Encontros.Entrada entrada) {
    return salas.consultar(Optional.of(entrada.token()));
  }

  private static void assertCodigo(Runnable acao, Codigo esperado) {
    assertThatThrownBy(acao::run)
        .isInstanceOfSatisfying(
            ErroApi.class, erro -> assertThat(erro.codigo()).isEqualTo(esperado));
  }
}
