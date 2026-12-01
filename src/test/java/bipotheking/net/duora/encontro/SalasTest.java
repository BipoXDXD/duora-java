package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.web.RelogioDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Registro das salas: varredura, lápides e teto de memória. */
class SalasTest {

  private static final Duration LAPIDE = LimitesSala.PADRAO.lapide();

  private final RelogioDeTeste relogio = new RelogioDeTeste(Instant.parse("2026-11-20T21:00:00Z"));

  @Test
  void varrerMantemALapideAte5Minutos() {
    Encontros salas = salas(20, 40);
    Encontros.Entrada ana = salas.criar(Apelido.de("Ana"), Terraco.CENARIO);
    sair(salas, ana);
    relogio.avancar(LAPIDE.minusSeconds(1));

    salas.varrer();

    assertThat(salas.total()).isEqualTo(1);
    assertCodigo(() -> consultar(salas, ana), Codigo.SALA_ENCERRADA);
  }

  @Test
  void varrerEsqueceLapideVencidaComAssentosEConvite() {
    Encontros salas = salas(20, 40);
    Encontros.Entrada ana = salas.criar(Apelido.de("Ana"), Terraco.CENARIO);
    String convite = ana.visao().convite();
    Encontros.Entrada bruno = salas.entrar(convite, Apelido.de("Bruno"));
    sair(salas, ana);
    relogio.avancar(LAPIDE);

    salas.varrer();

    assertThat(salas.total()).isZero();
    assertCodigo(() -> salas.consultar(Optional.of(ana.token())), Codigo.SALA_INEXISTENTE);
    assertCodigo(() -> salas.consultar(Optional.of(bruno.token())), Codigo.SALA_INEXISTENTE);
  }

  @Test
  void varrerEsqueceConviteDeSalaNuncaUsada() {
    Encontros salas = salas(20, 40);
    Encontros.Entrada ana = salas.criar(Apelido.de("Ana"), Terraco.CENARIO);
    relogio.avancar(LimitesSala.PADRAO.inatividade().plus(LAPIDE));

    salas.varrer();

    assertThat(salas.total()).isZero();
    assertCodigo(
        () -> salas.entrar(ana.visao().convite(), Apelido.de("Bruno")), Codigo.CONVITE_INVALIDO);
  }

  @Test
  void varrerExpiraSalaInativaSemDescartarAntesDaLapideVencer() {
    Encontros salas = salas(20, 40);
    Encontros.Entrada ana = salas.criar(Apelido.de("Ana"), Terraco.CENARIO);
    relogio.avancar(LimitesSala.PADRAO.inatividade());

    salas.varrer();

    assertThat(salas.total()).isEqualTo(1);
    assertCodigo(() -> consultar(salas, ana), Codigo.SALA_ENCERRADA);
  }

  @Test
  void conviteSaiDoIndiceQuandoBEntra() {
    Encontros salas = salas(20, 40);
    Encontros.Entrada ana = salas.criar(Apelido.de("Ana"), Terraco.CENARIO);
    String convite = ana.visao().convite();
    salas.entrar(convite, Apelido.de("Bruno"));

    assertCodigo(() -> salas.entrar(convite, Apelido.de("Carla")), Codigo.CONVITE_INVALIDO);
  }

  @Test
  void noTetoALapideMaisAntigaEhDescartadaParaAbrirVaga() {
    Encontros salas = salas(2, 3);
    Encontros.Entrada primeira = salas.criar(Apelido.de("Ana"), Terraco.CENARIO);
    sair(salas, primeira);
    relogio.avancar(Duration.ofSeconds(1));
    Encontros.Entrada segunda = salas.criar(Apelido.de("Bia"), Terraco.CENARIO);
    sair(salas, segunda);
    salas.criar(Apelido.de("Cris"), Terraco.CENARIO);

    salas.criar(Apelido.de("Duda"), Terraco.CENARIO);

    assertThat(salas.total()).isEqualTo(3);
    assertCodigo(() -> salas.consultar(Optional.of(primeira.token())), Codigo.SALA_INEXISTENTE);
    assertCodigo(() -> consultar(salas, segunda), Codigo.SALA_ENCERRADA);
  }

  @Test
  void noTetoSemLapidesACriacaoEhRecusada() {
    Encontros salas = salas(5, 3);
    for (int i = 0; i < 3; i++) {
      salas.criar(Apelido.de("Ana"), Terraco.CENARIO);
    }

    assertCodigo(() -> salas.criar(Apelido.de("Bia"), Terraco.CENARIO), Codigo.LIMITE_SALAS);
    assertThat(salas.total()).isEqualTo(3);
  }

  @Test
  void limiteDeAtivasValeMesmoAbaixoDoTeto() {
    Encontros salas = salas(2, 40);
    salas.criar(Apelido.de("Ana"), Terraco.CENARIO);
    salas.criar(Apelido.de("Bia"), Terraco.CENARIO);

    assertCodigo(() -> salas.criar(Apelido.de("Cris"), Terraco.CENARIO), Codigo.LIMITE_SALAS);
  }

  @Test
  void pecaInvalidaTemPrioridadeSobreSalaEncerrada() {
    Encontros salas = salas(20, 40);
    Encontros.Entrada ana = salas.criar(Apelido.de("Ana"), Terraco.CENARIO);
    sair(salas, ana);

    assertCodigo(
        () -> salas.colocar(Optional.of(ana.token()), "desconhecida", null, 0L),
        Codigo.PECA_INVALIDA);
  }

  private Encontros salas(int maximoAtivas, int maximoTotal) {
    LimitesSala padrao = LimitesSala.PADRAO;
    return FixtureDeSalas.criar(
        relogio,
        new LimitesSala(
            maximoAtivas, maximoTotal, padrao.inatividade(), padrao.lapide(), padrao.presenca()));
  }

  private static void sair(Encontros salas, Encontros.Entrada entrada) {
    salas.sair(Optional.of(entrada.token()));
  }

  private static Visao consultar(Encontros salas, Encontros.Entrada entrada) {
    return salas.consultar(Optional.of(entrada.token()));
  }

  private static void assertCodigo(Executable acao, Codigo esperado) {
    assertThatThrownBy(acao::execute)
        .isInstanceOfSatisfying(
            ErroApi.class, erro -> assertThat(erro.codigo()).isEqualTo(esperado));
  }
}
