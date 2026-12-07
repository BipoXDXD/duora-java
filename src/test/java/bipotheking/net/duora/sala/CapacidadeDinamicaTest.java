package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.LimitesDeContaNova;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.pareamento.Pareamento;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.Localizacoes;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.dominio.RepositorioDaFila;
import bipotheking.net.duora.sala.dominio.RepositorioDeEsperas;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.Idempotencia;
import bipotheking.net.duora.web.LimiteDeTaxa;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

/** Garante que subir e baixar {@link LimiteDeSimultaneidade} tem efeito imediato sem reiniciar. */
@Import(EntregaEspia.class)
class CapacidadeDinamicaTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 4);

  @Autowired private ContasDeTeste contas;
  @Autowired private EntregaEspia espia;
  @Autowired private RepositorioDaFila repositorio;
  @Autowired private RepositorioDeEsperas esperas;
  @Autowired private Perfis perfis;
  @Autowired private ConsultaDeContas consultaDeContas;
  @Autowired private Localizacoes localizacoes;
  @Autowired private LimiteDeTaxa limiteDeTaxa;
  @Autowired private LimitesDeContaNova limitesDeContaNova;
  @Autowired private Pareamento pareamento;
  @Autowired private AberturaDeEncontro abertura;
  @Autowired private OcupacaoDeEncontros ocupacao;
  @Autowired private EscolhaDeCenario escolha;
  @Autowired private HistoricoDeCenarios historico;
  @Autowired private VetosDePar vetos;
  @Autowired private CanalDeEventos canal;
  @Autowired private Idempotencia idempotencia;
  @Autowired private TransactionTemplate transacao;
  @Autowired private ConfigDoPareamento config;

  private AtomicInteger capacidade;
  private Fila fila;
  private CicloDePareamento ciclo;
  private EncontrosPrivados privados;

  @BeforeEach
  void montarComCapacidadeDinamica() {
    espia.esquecer();
    capacidade = new AtomicInteger(1);
    LimiteDeSimultaneidade limite = capacidade::get;
    fila =
        new Fila(
            repositorio,
            esperas,
            perfis,
            consultaDeContas,
            localizacoes,
            limiteDeTaxa,
            abertura,
            ocupacao,
            canal,
            transacao,
            config,
            limite,
            relogio);
    ciclo =
        new CicloDePareamento(
            repositorio,
            esperas,
            perfis,
            pareamento,
            abertura,
            ocupacao,
            escolha,
            historico,
            canal,
            transacao,
            config,
            limite,
            relogio,
            new SimpleMeterRegistry());
    privados =
        new EncontrosPrivados(
            idempotencia,
            consultaDeContas,
            perfis,
            abertura,
            ocupacao,
            escolha,
            historico,
            vetos,
            fila,
            limitesDeContaNova,
            limiteDeTaxa,
            limite,
            repositorio,
            canal);
  }

  @AfterEach
  void limparEncontrosAtivos() {
    List<ContaId> todas =
        jdbc.sql("select id from conta")
            .query((rs, _) -> new ContaId(rs.getObject("id", UUID.class)))
            .list();
    for (ContaId conta : todas) {
      abertura.encontroAtivoDe(conta).ifPresent(abertura::cancelar);
    }
  }

  @Test
  void subirCapacidadeLiberaParNoProximoCiclo() {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    ContaDeTeste bia = naFila(contas.criar("Bia", NASCIMENTO));
    ContaDeTeste caio = naFila(contas.criar("Caio", NASCIMENTO));
    ContaDeTeste duda = naFila(contas.criar("Duda", NASCIMENTO));

    ciclo.executar();

    assertThat(ocupacao.ativos()).isEqualTo(1);
    assertThat(fila.estado(ana.id()))
        .get()
        .extracting(EstadoNaFila::situacao)
        .isEqualTo(SituacaoNaFila.PAREADO);
    assertThat(fila.estado(bia.id()))
        .get()
        .extracting(EstadoNaFila::situacao)
        .isEqualTo(SituacaoNaFila.PAREADO);
    assertThat(fila.estado(caio.id()))
        .get()
        .extracting(EstadoNaFila::situacao)
        .isEqualTo(SituacaoNaFila.AGUARDANDO_VAGA);
    assertThat(fila.estado(duda.id()))
        .get()
        .extracting(EstadoNaFila::situacao)
        .isEqualTo(SituacaoNaFila.AGUARDANDO_VAGA);

    capacidade.set(2);

    assertThat(fila.estado(caio.id()))
        .get()
        .extracting(EstadoNaFila::situacao)
        .isEqualTo(SituacaoNaFila.AGUARDANDO_COMPATIVEL);

    ciclo.executar();

    assertThat(ocupacao.ativos()).isEqualTo(2);
    assertThat(fila.estado(caio.id()))
        .get()
        .extracting(EstadoNaFila::situacao)
        .isEqualTo(SituacaoNaFila.PAREADO);
    assertThat(fila.estado(duda.id()))
        .get()
        .extracting(EstadoNaFila::situacao)
        .isEqualTo(SituacaoNaFila.PAREADO);
  }

  @Test
  void baixarCapacidadeNaoEncerraEImpedeNovos() {
    capacidade.set(2);
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    ContaDeTeste bia = naFila(contas.criar("Bia", NASCIMENTO));
    ContaDeTeste caio = naFila(contas.criar("Caio", NASCIMENTO));
    ContaDeTeste duda = naFila(contas.criar("Duda", NASCIMENTO));

    ciclo.executar();
    assertThat(ocupacao.ativos()).isEqualTo(2);

    ContaDeTeste eva = naFila(contas.criar("Eva", NASCIMENTO));
    ContaDeTeste fred = naFila(contas.criar("Fred", NASCIMENTO));
    ContaDeTeste gina = contas.criar("Gina", NASCIMENTO);
    ContaDeTeste hugo = contas.criar("Hugo", NASCIMENTO);
    ConvitePrivado convite = privados.criar(gina.id(), Optional.empty(), null);

    capacidade.set(1);

    ciclo.executar();

    assertThat(ocupacao.ativos()).isEqualTo(2);
    assertThat(abertura.encontroAtivoDe(ana.id())).isPresent();
    assertThat(abertura.encontroAtivoDe(bia.id())).isPresent();
    assertThat(abertura.encontroAtivoDe(caio.id())).isPresent();
    assertThat(abertura.encontroAtivoDe(duda.id())).isPresent();
    assertThat(fila.estado(eva.id()))
        .get()
        .extracting(EstadoNaFila::situacao)
        .isEqualTo(SituacaoNaFila.AGUARDANDO_VAGA);
    assertThat(fila.estado(fred.id()))
        .get()
        .extracting(EstadoNaFila::situacao)
        .isEqualTo(SituacaoNaFila.AGUARDANDO_VAGA);

    assertThatThrownBy(() -> privados.entrar(hugo.id(), convite.convite(), null))
        .isInstanceOf(CapacidadeCheia.class);
  }

  private ContaDeTeste naFila(ContaDeTeste conta) {
    fila.entrar(conta.id(), Optional.empty());
    espia.conectar(conta.id());
    return conta;
  }
}
