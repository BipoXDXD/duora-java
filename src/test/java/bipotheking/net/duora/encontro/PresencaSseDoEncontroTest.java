package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class PresencaSseDoEncontroTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private Encontros encontros;
  @Autowired private MonitorDePresenca monitor;
  @Autowired private EntregaEspia espia;
  @Autowired private JsonMapper json;
  @Autowired private RepositorioDeSalas repositorio;
  @Autowired private RepositorioDeEncontros encontrosRepo;
  @Autowired private TempoDasSalas tempoDasSalas;
  @Autowired private LimitesSala limitesSala;
  @Autowired private LimitesDoEncontro limitesDoEncontro;
  @Autowired private CatalogoDeCenarios catalogo;
  @Autowired private TransactionTemplate transacao;
  @Autowired private GeradorDeIds geradorDeIds;
  @Autowired private ApplicationEventPublisher eventos;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void sseConectadoMantemParceiroConectadoAposDezesseisSegundosSemGet() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    pares.parear(ana, bia);
    encontros.consultar(ana.id());
    encontros.consultar(bia.id());
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    relogio.avancar(Duration.ofSeconds(16));
    monitor.verificar();

    assertThat(espia.efemeros()).isEmpty();
    assertThat(encontros.visaoAtual(ana.id()).orElseThrow().parceiro().conectado()).isTrue();

    encontros.pedirEncerramento(ana.id());
    String dados =
        jdbc.sql(
                """
                select dados::text from evento_conta
                where conta_id = :conta and nome = 'encontro.estado'
                order by seq desc
                limit 1
                """)
            .param("conta", ana.id().valor())
            .query(String.class)
            .single();
    JsonNode visao = json.readTree(dados);
    assertThat(visao.path("parceiro").path("conectado").asBoolean()).isTrue();
  }

  @Test
  void sseFechadoAposDezesseisSegundosPublicaEfemeroSemPersistirNemDuplicar() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = pares.parear(ana, bia);
    encontros.consultar(ana.id());
    encontros.consultar(bia.id());
    espia.esquecer();
    espia.conectar(ana.id());
    long versaoAntes = versaoSql(encontroId);
    long eventosAntes = contagemEstadoPersistido(ana, bia);

    relogio.avancar(Duration.ofSeconds(16));
    monitor.verificar();

    assertThat(espia.efemeros()).hasSize(1);
    Envio envio = espia.efemeros().getFirst();
    assertThat(envio.para()).isEqualTo(ana.id());
    assertThat(envio.evento().nome()).isEqualTo("encontro.estado");
    Visao visao = (Visao) envio.evento().dados();
    assertThat(visao.parceiro().conectado()).isFalse();
    assertThat(visao.versao()).isZero();
    assertThat(contagemEstadoPersistido(ana, bia)).isEqualTo(eventosAntes);
    assertThat(versaoSql(encontroId)).isEqualTo(versaoAntes);

    monitor.verificar();
    assertThat(espia.efemeros()).hasSize(1);
  }

  @Test
  void retornoPorConsultarPublicaEfemeroComParceiroConectado() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    pares.parear(ana, bia);
    encontros.consultar(ana.id());
    encontros.consultar(bia.id());
    espia.esquecer();
    espia.conectar(ana.id());

    relogio.avancar(Duration.ofSeconds(16));
    monitor.verificar();
    assertThat(espia.efemeros()).hasSize(1);

    encontros.consultar(bia.id());

    assertThat(espia.efemeros()).hasSize(2);
    Envio retorno = espia.efemeros().get(1);
    assertThat(retorno.para()).isEqualTo(ana.id());
    assertThat(retorno.evento().nome()).isEqualTo("encontro.estado");
    Visao visao = (Visao) retorno.evento().dados();
    assertThat(visao.parceiro().conectado()).isTrue();

    espia.conectar(bia.id());
    monitor.verificar();
    assertThat(espia.efemeros()).hasSize(2);
  }

  @Test
  void retornoPorConsultarPublicaEfemeroForaDeTransacaoAtiva() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    pares.parear(ana, bia);
    encontros.consultar(ana.id());
    encontros.consultar(bia.id());

    CanalDeEventos canalEspiao = mock(CanalDeEventos.class);
    when(canalEspiao.conectadas(anyCollection())).thenReturn(Set.of(ana.id()));
    List<Envio> publicados = new ArrayList<>();
    AtomicReference<Boolean> transacaoAtiva = new AtomicReference<>();
    doAnswer(
            inv -> {
              transacaoAtiva.set(TransactionSynchronizationManager.isActualTransactionActive());
              publicados.add(new Envio(inv.getArgument(0), inv.getArgument(1, Evento.class)));
              return null;
            })
        .when(canalEspiao)
        .publicarEfemero(any(), any());
    @SuppressWarnings("unchecked")
    ObjectProvider<CanalDeEventos> provedorCanal = mock(ObjectProvider.class);
    when(provedorCanal.getIfAvailable()).thenReturn(canalEspiao);
    Encontros encontrosComEspiao =
        new Encontros(
            repositorio,
            encontrosRepo,
            tempoDasSalas,
            limitesSala,
            limitesDoEncontro,
            catalogo,
            transacao,
            geradorDeIds,
            provedorCanal,
            eventos);

    relogio.avancar(Duration.ofSeconds(16));

    encontrosComEspiao.consultar(bia.id());

    assertThat(publicados).hasSize(1);
    Envio retorno = publicados.getFirst();
    assertThat(retorno.para()).isEqualTo(ana.id());
    assertThat(retorno.evento().nome()).isEqualTo("encontro.estado");
    Visao visao = (Visao) retorno.evento().dados();
    assertThat(visao.parceiro().conectado()).isTrue();
    assertThat(transacaoAtiva.get()).isFalse();
  }

  @Test
  void retornoPorConsultarNaoPublicaEfemeroQuandoParceiroEstaOffline() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    pares.parear(ana, bia);
    encontros.consultar(ana.id());
    encontros.consultar(bia.id());
    espia.esquecer();

    relogio.avancar(Duration.ofSeconds(16));
    encontros.consultar(bia.id());

    assertThat(espia.efemeros()).isEmpty();
  }

  @Test
  void retornoPorConsultarNaoPublicaEfemeroQuandoParceiroAindaNaoChegou() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    encontros.criarPareada(
        ana.id(), Apelido.de("Ana"), bia.id(), Apelido.de("Bia"), Terraco.CENARIO);
    encontros.consultar(ana.id());
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    relogio.avancar(Duration.ofSeconds(16));
    encontros.consultar(ana.id());

    assertThat(espia.efemeros()).isEmpty();
  }

  private long versaoSql(String encontroId) {
    return jdbc.sql("select versao from encontro where id = :id")
        .param("id", UUID.fromString(encontroId))
        .query(Long.class)
        .single();
  }

  private long contagemEstadoPersistido(ContaDeTeste ana, ContaDeTeste bia) {
    return jdbc.sql(
            """
            select count(*) from evento_conta
            where conta_id in (:ana, :bia) and nome = 'encontro.estado'
            """)
        .param("ana", ana.id().valor())
        .param("bia", bia.id().valor())
        .query(Long.class)
        .single();
  }
}
