package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.pareamento.ParPareado;
import bipotheking.net.duora.perfil.Intencao;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.CodigoSala;
import bipotheking.net.duora.sala.ConvitePrivado;
import bipotheking.net.duora.sala.EncontroAberto;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Encontro pareada ligada às contas: cada teste usa um registro de salas novo, para a contagem não
 * herdar salas de outros testes.
 */
class PonteDeEncontrosTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private Perfis perfis;
  @Autowired private CatalogoDeCenarios catalogo;
  @Autowired private TransactionTemplate transacao;
  @Autowired private RepositorioDeSalas repositorio;
  @Autowired private RepositorioDeEncontros encontrosRepo;
  @Autowired private GeradorDeIds geradorDeIds;

  private Encontros salas;
  private PonteDeEncontros ponte;
  private ContaId ana;
  private ContaId bruno;

  @BeforeEach
  void montar() {
    usarLimites(LimitesSala.PADRAO);
    ana = contas.criar("Ana", NASCIMENTO).id();
    bruno = contas.criar("Bruno", NASCIMENTO).id();
  }

  @Test
  void abrirPareadoCriaSalaComOsDoisApelidos() {
    EncontroAberto aberto = abrir(ana, bruno);

    salas.reivindicar(aberto.encontroId(), bruno);
    Visao visaoDeAna = salas.reivindicar(aberto.encontroId(), ana).visao();

    assertThat(aberto).isEqualTo(new EncontroAberto(aberto.encontroId(), Terraco.ID, ana, bruno));
    assertThat(visaoDeAna.voce()).isEqualTo(new Visao.Voce(Assento.A, "Ana"));
    assertThat(visaoDeAna.parceiro()).isNotNull();
    assertThat(visaoDeAna.parceiro().nome()).isEqualTo("Bruno");
  }

  @Test
  void reivindicarDevolveVisaoMasTokenNaoAutorizaContas() {
    String id = abrir(ana, bruno).encontroId();

    Encontros.Entrada entrada = salas.reivindicar(id, ana);

    Visao assentado = salas.consultar(ana).orElseThrow();
    assertThat(assentado.encontroId()).isEqualTo(id);
    assertThat(assentado.voce().assento()).isEqualTo(Assento.A);
    assertThat(entrada.visao().encontroId()).isEqualTo(id);
    assertThatThrownBy(() -> salas.consultar(Optional.of(entrada.token())))
        .isInstanceOfSatisfying(
            ErroApi.class, erro -> assertThat(erro.codigo()).isEqualTo(Codigo.SALA_INEXISTENTE));
  }

  @Test
  void reivindicarDeNovoInvalidaOTokenAnterior() {
    String id = abrir(ana, bruno).encontroId();
    Encontros.Entrada primeira = salas.reivindicar(id, bruno);

    Encontros.Entrada segunda = salas.reivindicar(id, bruno);

    assertThatThrownBy(() -> salas.consultar(Optional.of(primeira.token())))
        .isInstanceOfSatisfying(
            ErroApi.class, erro -> assertThat(erro.codigo()).isEqualTo(Codigo.SALA_INEXISTENTE));
    assertThatThrownBy(() -> salas.consultar(Optional.of(segunda.token())))
        .isInstanceOfSatisfying(
            ErroApi.class, erro -> assertThat(erro.codigo()).isEqualTo(Codigo.SALA_INEXISTENTE));
    assertThat(encontrosRepo.ativoDe(bruno))
        .hasValueSatisfying(e -> assertThat(e.id()).isEqualTo(id));
    assertThat(salas.consultar(bruno).orElseThrow().voce().assento()).isEqualTo(Assento.B);
  }

  @Test
  void bSoEntraNoJogoAoReivindicar() {
    String id = abrir(ana, bruno).encontroId();
    Encontros.Entrada deAna = salas.reivindicar(id, ana);
    assertThat(deAna.visao().parceiro()).isNull();
    assertThat(deAna.visao().fase()).isEqualTo("AGUARDANDO_PAR");

    salas.reivindicar(id, bruno);

    Visao depois = salas.consultar(ana).orElseThrow();
    assertThat(depois.parceiro()).isNotNull();
    assertThat(depois.fase()).isNotEqualTo("AGUARDANDO_PAR");
  }

  @Test
  void presenteSoDepoisDeReivindicar() {
    String id = abrir(ana, bruno).encontroId();
    assertThat(ponte.presente(id, ana)).isFalse();

    salas.reivindicar(id, ana);

    assertThat(ponte.presente(id, ana)).isTrue();
    assertThat(ponte.presente(id, bruno)).isFalse();
  }

  @Test
  void cancelarEncerraComMotivoCancelada() {
    String id = abrir(ana, bruno).encontroId();
    Encontros.Entrada deAna = salas.reivindicar(id, ana);

    ponte.cancelar(id);

    assertThatThrownBy(() -> salas.consultar(Optional.of(deAna.token())))
        .isInstanceOfSatisfying(
            ErroApi.class,
            erro -> {
              assertThat(erro.codigo()).isEqualTo(Codigo.SALA_INEXISTENTE);
            });
    assertThat(salas.consultar(ana)).isEmpty();
    assertThat(encontrosRepo.porId(id).orElseThrow().motivo()).contains("CANCELADA");
    assertThat(ponte.encontroAtivoDe(ana)).isEmpty();
  }

  @Test
  void ativosNaoContamOTerracoAnonimo() {
    salas.criar(Apelido.de("Carla"), Terraco.CENARIO);

    abrir(ana, bruno);

    assertThat(ponte.ativos()).isEqualTo(1);
  }

  @Test
  void pareadaNaoConsomeVagaDoTerracoAnonimo() {
    LimitesSala padrao = LimitesSala.PADRAO;
    usarLimites(
        new LimitesSala(
            1, padrao.maximoTotal(), padrao.inatividade(), padrao.lapide(), padrao.presenca()));
    abrir(ana, bruno);

    Encontros.Entrada anonima = salas.criar(Apelido.de("Carla"), Terraco.CENARIO);

    assertThat(anonima.visao().encontroId()).isNull();
  }

  @Test
  void conviteEPareamentoSimultaneosDaMesmaContaAbremUmaSala() throws Exception {
    List<Object> resultados =
        aoMesmoTempo(() -> ponte.abrirPrivado(ana, Terraco.ID), () -> abrir(ana, bruno));

    assertThat(resultados).filteredOn(this::jaEmEncontro).hasSize(1);
    assertThat(encontrosRepo.abertos()).hasSize(1);
  }

  @Test
  void anonimasNoTetoNaoConsomemACotaDosEncontros() {
    for (int i = 0; i < 20; i++) {
      salas.criar(Apelido.de("Visitante"), Terraco.CENARIO);
    }
    for (int i = 0; i < 25; i++) {
      ContaId conta = contas.criar("Pessoa", NASCIMENTO).id();
      ponte.abrirPrivado(conta, Terraco.ID);
    }

    assertThat(ponte.encontroAtivoDe(ana)).isEmpty();
    assertThat(abrir(ana, bruno).encontroId()).isNotBlank();
  }

  @Test
  void encontrosNoTetoNaoConsomemACotaDasAnonimas() {
    for (int i = 0; i < 40; i++) {
      ContaId conta = contas.criar("Pessoa", NASCIMENTO).id();
      ponte.abrirPrivado(conta, Terraco.ID);
    }

    assertThat(salas.criar(Apelido.de("Visitante"), Terraco.CENARIO).visao().encontroId()).isNull();
    assertThatThrownBy(() -> ponte.abrirPrivado(ana, Terraco.ID)).isInstanceOf(ErroApi.class);
  }

  @Test
  void privadaSemChegadaDoConvidadoEncerraELiberaVaga() {
    ConvitePrivado convite = ponte.abrirPrivado(ana, Terraco.ID);
    Encontros.Entrada deAna = salas.reivindicar(convite.encontroId(), ana);
    ponte.entrarPrivado(convite.convite(), bruno);
    relogio.avancar(Duration.ofSeconds(59));
    salas.varrer();
    assertThat(ponte.ativos()).isEqualTo(1);

    relogio.avancar(Duration.ofSeconds(2));
    salas.varrer();

    assertThat(ponte.ativos()).isZero();
    assertThat(ponte.encontroAtivoDe(bruno)).isEmpty();
    assertThatThrownBy(() -> salas.consultar(Optional.of(deAna.token())))
        .isInstanceOfSatisfying(
            ErroApi.class, erro -> assertThat(erro.codigo()).isEqualTo(Codigo.SALA_INEXISTENTE));
    assertThat(salas.consultar(ana)).isEmpty();
    assertThat(encontrosRepo.porId(convite.encontroId()).orElseThrow().motivo())
        .contains("CANCELADA");
    assertThatThrownBy(() -> salas.reivindicar(convite.encontroId(), bruno))
        .isInstanceOf(ErroDeNegocio.class);
  }

  @Test
  void privadaComConvidadoPresenteContinuaDepoisDoPrazo() {
    ConvitePrivado convite = ponte.abrirPrivado(ana, Terraco.ID);
    ponte.entrarPrivado(convite.convite(), bruno);
    salas.reivindicar(convite.encontroId(), bruno);
    relogio.avancar(Duration.ofSeconds(61));

    salas.varrer();

    assertThat(ponte.ativos()).isEqualTo(1);
  }

  @Test
  void terminosPrevistosEmOrdem() {
    ContaId carla = contas.criar("Carla", NASCIMENTO).id();
    ContaId davi = contas.criar("Davi", NASCIMENTO).id();
    abrir(ana, bruno);
    salas.consultar(ana).orElseThrow();
    salas.consultar(bruno).orElseThrow();
    relogio.avancar(Duration.ofMinutes(5));
    abrir(carla, davi);

    assertThat(ponte.terminosPrevistos())
        .containsExactly(INICIO.plus(30, ChronoUnit.MINUTES), INICIO.plus(35, ChronoUnit.MINUTES));
  }

  @Test
  void privadoSoOcupaVagaDepoisDaEntrada() {
    ConvitePrivado convite = ponte.abrirPrivado(ana, Terraco.ID);
    assertThat(ponte.ativos()).isZero();
    assertThat(ponte.terminosPrevistos()).isEmpty();
    relogio.avancar(Duration.ofMinutes(2));

    ponte.entrarPrivado(convite.convite(), bruno);

    assertThat(ponte.ativos()).isEqualTo(1);
    assertThat(ponte.terminosPrevistos()).containsExactly(INICIO.plus(32, ChronoUnit.MINUTES));
  }

  @Test
  void tokenNaoApareceNoToString() {
    ConvitePrivado convite = ponte.abrirPrivado(ana, Terraco.ID);

    assertThat(convite.toString()).doesNotContain(convite.convite());
  }

  @Test
  void criacaoRevertidaCancelaASalaPrivada() {
    ConvitePrivado convite = revertendo(() -> ponte.abrirPrivado(ana, Terraco.ID));

    assertThat(ponte.encontroAtivoDe(ana)).isEmpty();
    assertThat(ponte.criadorDoConvite(convite.convite())).isEmpty();
  }

  @Test
  void entradaRevertidaDevolveOConvite() {
    ConvitePrivado convite = ponte.abrirPrivado(ana, Terraco.ID);

    revertendo(() -> ponte.entrarPrivado(convite.convite(), bruno));

    assertThat(ponte.criadorDoConvite(convite.convite())).contains(ana);
    assertThat(ponte.encontroAtivoDe(bruno)).isEmpty();
    assertThat(ponte.ativos()).isZero();
  }

  @Test
  void entradaConfirmadaNaoDevolveOConvite() {
    ConvitePrivado convite = ponte.abrirPrivado(ana, Terraco.ID);

    transacao.executeWithoutResult(_ -> ponte.entrarPrivado(convite.convite(), bruno));

    assertThat(ponte.criadorDoConvite(convite.convite())).isEmpty();
    assertThat(ponte.ativos()).isEqualTo(1);
  }

  @Test
  void doisConvitesSimultaneosDaMesmaContaAbremUmaSala() throws Exception {
    List<Object> resultados =
        aoMesmoTempo(
            () -> ponte.abrirPrivado(ana, Terraco.ID), () -> ponte.abrirPrivado(ana, Terraco.ID));

    assertThat(resultados).filteredOn(ConvitePrivado.class::isInstance).hasSize(1);
    assertThat(resultados).filteredOn(this::jaEmEncontro).hasSize(1);
    assertThat(encontrosRepo.abertos()).hasSize(1);
  }

  @Test
  void convidadoComDoisConvitesSimultaneosEntraEmUmaSala() throws Exception {
    ContaId carla = contas.criar("Carla", NASCIMENTO).id();
    ConvitePrivado deAna = ponte.abrirPrivado(ana, Terraco.ID);
    ConvitePrivado deCarla = ponte.abrirPrivado(carla, Terraco.ID);

    List<Object> resultados =
        aoMesmoTempo(
            () -> ponte.entrarPrivado(deAna.convite(), bruno),
            () -> ponte.entrarPrivado(deCarla.convite(), bruno));

    assertThat(resultados).filteredOn(EncontroAberto.class::isInstance).hasSize(1);
    assertThat(resultados).filteredOn(this::jaEmEncontro).hasSize(1);
    assertThat(ponte.ativos()).isEqualTo(1);
  }

  @Test
  void doisConvidadosComOMesmoConviteSoUmEntra() throws Exception {
    ContaId carla = contas.criar("Carla", NASCIMENTO).id();
    ConvitePrivado convite = ponte.abrirPrivado(ana, Terraco.ID);

    List<Object> resultados =
        aoMesmoTempo(
            () -> ponte.entrarPrivado(convite.convite(), bruno),
            () -> ponte.entrarPrivado(convite.convite(), carla));

    assertThat(resultados).filteredOn(EncontroAberto.class::isInstance).hasSize(1);
    assertThat(resultados)
        .filteredOn(
            r -> r instanceof ErroDeNegocio erro && erro.codigo() == CodigoSala.CONVITE_INVALIDO)
        .hasSize(1);
    assertThat(ponte.ativos()).isEqualTo(1);
  }

  /** Roda o efeito numa transação que volta atrás e devolve o que ele devolveu. */
  private <T> T revertendo(Supplier<T> efeito) {
    AtomicReference<T> resultado = new AtomicReference<>();
    transacao.executeWithoutResult(status -> {
      resultado.set(efeito.get());
      status.setRollbackOnly();
    });
    return resultado.get();
  }

  /** As duas tarefas largam juntas; cada resultado é o valor devolvido ou a exceção lançada. */
  private static List<Object> aoMesmoTempo(Callable<Object> uma, Callable<Object> outra)
      throws Exception {
    CountDownLatch largada = new CountDownLatch(1);
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      List<Future<Object>> futuros = new ArrayList<>();
      for (Callable<Object> tarefa : List.of(uma, outra)) {
        futuros.add(
            executor.submit(() -> {
              largada.await();
              try {
                return tarefa.call();
              } catch (RuntimeException falha) {
                return falha;
              }
            }));
      }
      largada.countDown();
      List<Object> resultados = new ArrayList<>();
      for (Future<Object> futuro : futuros) {
        resultados.add(futuro.get(10, TimeUnit.SECONDS));
      }
      return resultados;
    }
  }

  private boolean jaEmEncontro(Object resultado) {
    return resultado instanceof ErroDeNegocio erro && erro.codigo() == CodigoSala.JA_EM_ENCONTRO;
  }

  private void usarLimites(LimitesSala limites) {
    salas =
        new Encontros(
            repositorio,
            encontrosRepo,
            relogio::instant,
            limites,
            LimitesDoEncontro.PADRAO,
            catalogo,
            transacao,
            geradorDeIds);
    ponte = new PonteDeEncontros(salas, perfis, catalogo);
  }

  private EncontroAberto abrir(ContaId a, ContaId b) {
    return ponte.abrirPareado(new ParPareado(a, b, Set.of(Intencao.AMIZADE)), Terraco.ID);
  }
}
