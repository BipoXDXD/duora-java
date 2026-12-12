package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.ParPareado;
import bipotheking.net.duora.pareamento.Pareamento;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.perfil.ServicoDeNamoro;
import bipotheking.net.duora.sala.dominio.EntradaNaFila;
import bipotheking.net.duora.sala.dominio.Espera;
import bipotheking.net.duora.sala.dominio.RepositorioDaFila;
import bipotheking.net.duora.sala.dominio.RepositorioDeEsperas;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O ciclo de pareamento rodado à mão, com o banco, a ponte da {@code room} de verdade e a presença
 * da {@link EntregaEspia}. Os testes de capacidade e de recusa da abertura montam um ciclo próprio,
 * com outro máximo ou outra abertura (e métricas à parte).
 */
@Import(EncontrosDeTeste.class)
class CicloDePareamentoTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 4);

  @Autowired private CicloDePareamento ciclo;
  @Autowired private EncontrosDeTeste encontrosDeTeste;
  @Autowired private Fila fila;
  @Autowired private ContasDeTeste contas;
  @Autowired private EntregaEspia espia;
  @Autowired private VetosDePar vetos;
  @Autowired private ServicoDeNamoro namoro;
  @Autowired private AberturaDeEncontro abertura;
  @Autowired private OcupacaoDeEncontros ocupacao;
  @Autowired private JsonMapper json;

  @Autowired private RepositorioDaFila repositorio;
  @Autowired private RepositorioDeEsperas esperas;
  @Autowired private Perfis perfis;
  @Autowired private Pareamento pareamento;
  @Autowired private EscolhaDeCenario escolha;
  @Autowired private HistoricoDeCenarios historico;
  @Autowired private CanalDeEventos canal;
  @Autowired private TransactionTemplate transacao;
  @Autowired private ConfigDoPareamento config;
  @Autowired private MeterRegistry metricas;

  private final ExecutorService executor = Executors.newFixedThreadPool(2);

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void presencaDoLoteEConsultadaUmaVezSemUmaLeituraPorCandidato() {
    List<ContaDeTeste> lote = quatroNaFila();
    CanalDeEventos contado = mock(CanalDeEventos.class, delegatesTo(canal));

    cicloCom(1, config.lote(), abertura, contado).executar();

    verify(contado)
        .conectadas(
            argThat(recebidas ->
                recebidas.size() == lote.size()
                    && Set.copyOf(recebidas)
                        .equals(Set.copyOf(lote.stream().map(ContaDeTeste::id).toList()))));
    verify(contado, never()).conectada(any());
    lote.forEach(conta -> assertThat(linha(conta).orElseThrow().ausenteDesde()).isNull());
  }

  @AfterEach
  void encerrar() {
    executor.shutdownNow();
    // O contexto é dividido: nenhuma sala criada neste caso ocupa vaga no teste seguinte.
    for (ContaId conta : todasAsContas()) {
      abertura.encontroAtivoDe(conta).ifPresent(abertura::cancelar);
    }
  }

  @Test
  void doisCompativeisSaoPareadosEAvisados() throws Exception {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    ContaDeTeste bia = naFila(contas.criar("Bia", NASCIMENTO));

    ciclo.executar();

    JsonNode deAna = ultimo(ana, "fila.pareado");
    JsonNode deBia = ultimo(bia, "fila.pareado");
    assertThat(deAna.propertyNames()).containsExactlyInAnyOrder("encontroId", "cenario");
    assertThat(deAna.get("encontroId").asString()).isEqualTo(deBia.get("encontroId").asString());
    String cenario = deAna.get("cenario").asString();
    assertThat(cenario).isIn("terraco", "praia");
    assertThat(deBia.get("cenario").asString()).isEqualTo(cenario);
    assertThat(cenariosJogados()).isEqualTo(2);
    assertThat(abertura.encontroAtivoDe(ana.id())).contains(deAna.get("encontroId").asString());
  }

  @Test
  void parVetadoContinuaNaFila() {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    ContaDeTeste bia = naFila(contas.criar("Bia", NASCIMENTO));
    vetos.vetar(ParDeContas.de(ana.id(), bia.id()), MotivoVeto.NAO);

    ciclo.executar();

    assertThat(esperando(ana)).isTrue();
    assertThat(esperando(bia)).isTrue();
  }

  @Test
  void contaDeTesteNaoParaComReal() {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    ContaDeTeste bia = naFila(contas.criarReal("Bia", NASCIMENTO));

    ciclo.executar();

    assertThat(esperando(ana)).isTrue();
    assertThat(esperando(bia)).isTrue();
  }

  @Test
  void namoroRevogadoDuranteAEsperaValeNoProximoCiclo() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bruno = contas.criar("Bruno", NASCIMENTO);
    soNamoro(ana, "MULHER", "HOMEM");
    soNamoro(bruno, "HOMEM", "MULHER");
    naFila(ana);
    naFila(bruno);

    namoro.revogar(ana.id());
    ciclo.executar();

    assertThat(esperando(ana)).isTrue();
    assertThat(esperando(bruno)).isTrue();
  }

  @Test
  void capacidadeCheiaNaoParea() {
    CicloDePareamento deUmaVaga = cicloCom(1, abertura);
    naFila(contas.criarReal("Rui", NASCIMENTO));
    naFila(contas.criarReal("Rita", NASCIMENTO));
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    ContaDeTeste bia = naFila(contas.criar("Bia", NASCIMENTO));

    deUmaVaga.executar();
    deUmaVaga.executar();

    assertThat(esperando(ana)).isTrue();
    assertThat(esperando(bia)).isTrue();
    assertThat(ocupacao.ativos()).isEqualTo(1);
  }

  @Test
  void capacidadeCheiaPublicaAguardandoVaga() {
    CicloDePareamento deUmaVaga = cicloCom(1, abertura);
    naFila(contas.criarReal("Rui", NASCIMENTO));
    naFila(contas.criarReal("Rita", NASCIMENTO));
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));

    deUmaVaga.executar();

    JsonNode estado = ultimo(ana, "fila.estado");
    assertThat(estado.get("situacao").asString()).isEqualTo("AGUARDANDO_VAGA");
    assertThat(estado.get("posicao").asInt()).isEqualTo(1);
    assertThat(estado.get("estimativaMinutos").asInt()).isEqualTo(30);
  }

  @Test
  void semStreamPor60sSaiDaFila() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    fila.entrar(ana.id(), Optional.empty());
    ciclo.executar();

    relogio.avancar(Duration.ofSeconds(59));
    ciclo.executar();
    boolean depoisDe59s = linha(ana).isPresent();
    relogio.avancar(Duration.ofSeconds(2));
    ciclo.executar();

    assertThat(depoisDe59s).isTrue();
    assertThat(linha(ana)).isEmpty();
  }

  @Test
  void voltarAoStreamLimpaAAusencia() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    fila.entrar(ana.id(), Optional.empty());
    ciclo.executar();
    Instant ausenteDesde = linha(ana).orElseThrow().ausenteDesde();

    espia.conectar(ana.id());
    relogio.avancar(Duration.ofSeconds(30));
    ciclo.executar();

    assertThat(ausenteDesde).isEqualTo(INICIO);
    assertThat(linha(ana).orElseThrow().ausenteDesde()).isNull();
  }

  @Test
  void contaSuspensaDuranteAEsperaSai() {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    jdbc.sql("update conta set estado = 'SUSPENSA' where id = :conta")
        .param("conta", ana.id().valor())
        .update();

    ciclo.executar();

    assertThat(linha(ana)).isEmpty();
  }

  @Test
  void contaPausadaDuranteAEsperaSai() {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    jdbc.sql("update perfil set pausada_em = :agora where conta_id = :conta")
        .param("agora", OffsetDateTime.parse("2026-11-22T12:00:00Z"))
        .param("conta", ana.id().valor())
        .update();

    ciclo.executar();

    assertThat(linha(ana)).isEmpty();
  }

  @Test
  void osDoisChegamESaemDaFila() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontro = encontrosDeTeste.parear(ana, bia);
    assento(encontro, ana);
    assento(encontro, bia);
    relogio.avancar(Duration.ofSeconds(5));

    ciclo.executar();

    assertThat(linha(ana)).isEmpty();
    assertThat(linha(bia)).isEmpty();
    assertThat(abertura.encontroAtivoDe(ana.id())).contains(encontro);
  }

  @Test
  void desistirDepoisDoParCancelaSemContarEsperaPareada() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    String encontro = encontrosDeTeste.parear(ana, bia);
    assento(encontro, ana);
    fila.desistir(bia.id());

    ciclo.executar();

    assertThat(
            jdbc.sql("select motivo from encontro where id = :id and encerrado_em is not null")
                .param("id", UUID.fromString(encontro))
                .query(String.class)
                .single())
        .isEqualTo("CANCELADA");
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isNoContent());
    assertThat(fila.estado(ana.id()).orElseThrow().situacao())
        .isEqualTo(SituacaoNaFila.AGUARDANDO_COMPATIVEL);
    assertThat(linha(bia)).isEmpty();
    assertThat(esperas.desde(INICIO)).noneMatch(Espera::pareada);
  }

  @Test
  void parceiroForaDoLoteEIncluidoNoAcompanhamentoDoPar() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    String encontro = encontrosDeTeste.parear(ana, bia);
    assento(encontro, ana);
    assento(encontro, bia);

    ContaDeTeste caio = contas.criarAtiva();
    repositorio.inserir(caio.id(), INICIO.minusSeconds(1), true);
    cicloCom(10, 2, abertura).executar();

    assertThat(esperas.desde(INICIO)).hasSize(2).allMatch(Espera::pareada);
    assertThat(linha(ana)).isEmpty();
    assertThat(linha(bia)).isEmpty();
    assertThat(abertura.encontroAtivoDe(ana.id())).contains(encontro);
  }

  @Test
  void parceiroTravadoNaoConcluiEsperaPareada() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    String encontro = encontrosDeTeste.parear(ana, bia);
    assento(encontro, ana);
    assento(encontro, bia);
    CountDownLatch travada = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    Future<?> trava =
        executor.submit(() ->
            transacao.executeWithoutResult(_ -> {
              jdbc.sql("select conta_id from fila_espera where conta_id = :conta for update")
                  .param("conta", bia.id().valor())
                  .query(java.util.UUID.class)
                  .single();
              travada.countDown();
              aguardar(liberar);
            }));
    try {
      assertThat(travada.await(5, TimeUnit.SECONDS)).isTrue();
      ciclo.executar();
      assertThat(esperas.desde(INICIO)).noneMatch(Espera::pareada);
      assertThat(abertura.encontroAtivoDe(ana.id())).contains(encontro);
    } finally {
      liberar.countDown();
      trava.get(10, TimeUnit.SECONDS);
    }
    ciclo.executar();
    assertThat(esperas.desde(INICIO)).hasSize(2).allMatch(Espera::pareada);
    assertThat(linha(ana)).isEmpty();
    assertThat(linha(bia)).isEmpty();
    assertThat(abertura.encontroAtivoDe(ana.id())).contains(encontro);
  }

  @Test
  void conviteAbertoDepoisDaEntradaNaFilaNaoCriaSegundoEncontro() {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    ContaDeTeste bia = naFila(contas.criar("Bia", NASCIMENTO));
    String privado = abertura.abrirPrivado(ana.id(), "terraco").encontroId();

    ciclo.executar();

    assertThat(abertura.encontroAtivoDe(ana.id())).contains(privado);
    assertThat(abertura.encontroAtivoDe(bia.id())).isEmpty();
    assertThat(linha(ana)).isEmpty();
    assertThat(fila.estado(bia.id()).orElseThrow().situacao())
        .isEqualTo(SituacaoNaFila.AGUARDANDO_COMPATIVEL);
  }

  @Test
  void pareadoAusenteCancelaEDevolveOPresente() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontro = encontrosDeTeste.parear(ana, bia);
    assento(encontro, ana);
    relogio.avancar(Duration.ofSeconds(61));

    ciclo.executar();

    assertThat(
            jdbc.sql("select motivo from encontro where id = :id and encerrado_em is not null")
                .param("id", UUID.fromString(encontro))
                .query(String.class)
                .single())
        .isEqualTo("CANCELADA");
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isNoContent());
    assertThat(fila.estado(ana.id())).contains(EstadoNaFila.aguardandoCompativel(entrouEm(ana)));
    assertThat(ultimo(ana, "fila.estado").get("situacao").asString())
        .isEqualTo("AGUARDANDO_COMPATIVEL");
    assertThat(linha(bia)).isEmpty();
    assertThat(jdbc.sql("select count(*) from par_vetado").query(Long.class).single()).isZero();
  }

  @Test
  void osDoisChegamGravamDuasEsperasPareadas() throws Exception {
    ContaDeTeste rui = naFila(contas.criarReal("Rui", NASCIMENTO));
    ContaDeTeste rita = naFila(contas.criarReal("Rita", NASCIMENTO));
    relogio.avancar(Duration.ofMinutes(2));
    ciclo.executar();
    String encontro = abertura.encontroAtivoDe(rui.id()).orElseThrow();
    assento(encontro, rui);
    assento(encontro, rita);
    relogio.avancar(Duration.ofSeconds(5));

    ciclo.executar();

    // Gravada: saída na hora cheia, entrada recuada a espera arredondada a 30 s.
    Espera pareada = new Espera(INICIO.minus(Duration.ofMinutes(2)), INICIO, true);
    assertThat(esperas.desde(INICIO)).containsExactly(pareada, pareada);
  }

  @Test
  void ausenteGravaEsperaNaoPareada() throws Exception {
    ContaDeTeste rui = contas.criarReal("Rui", NASCIMENTO);
    ContaDeTeste rita = contas.criarReal("Rita", NASCIMENTO);
    String encontro = encontrosDeTeste.parear(rui, rita);
    assento(encontro, rui);
    relogio.avancar(Duration.ofSeconds(61));

    ciclo.executar();

    assertThat(esperas.desde(INICIO))
        .containsExactly(new Espera(INICIO.minusSeconds(60), INICIO, false));
  }

  @Test
  void devolvidoNaoGravaEspera() {
    ContaDeTeste rui = contas.criarReal("Rui", NASCIMENTO);
    ContaDeTeste rita = contas.criarReal("Rita", NASCIMENTO);
    encontrosDeTeste.parear(rui, rita);
    jdbc.sql("update fila_espera set encontro_id = 'sumido'").update();

    ciclo.executar();

    assertThat(linha(rui)).isPresent();
    assertThat(esperas.desde(INICIO)).isEmpty();
  }

  @Test
  void semStreamPor60sGravaEsperaNaoPareada() {
    ContaDeTeste rui = contas.criarReal("Rui", NASCIMENTO);
    fila.entrar(rui.id(), Optional.empty());
    ciclo.executar();
    relogio.avancar(Duration.ofSeconds(61));

    ciclo.executar();

    assertThat(esperas.desde(INICIO))
        .containsExactly(new Espera(INICIO.minusSeconds(60), INICIO, false));
  }

  @Test
  void inelegivelGravaEsperaNaoPareada() {
    ContaDeTeste rui = naFila(contas.criarReal("Rui", NASCIMENTO));
    jdbc.sql("update conta set estado = 'SUSPENSA' where id = :conta")
        .param("conta", rui.id().valor())
        .update();
    relogio.avancar(Duration.ofMinutes(1));

    ciclo.executar();

    assertThat(esperas.desde(INICIO))
        .containsExactly(new Espera(INICIO.minus(Duration.ofMinutes(1)), INICIO, false));
  }

  @Test
  void pareadoNoPrazoContinuaEsperandoOOutro() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontro = encontrosDeTeste.parear(ana, bia);
    assento(encontro, ana);
    relogio.avancar(Duration.ofSeconds(60));

    ciclo.executar();

    assertThat(linha(ana).orElseThrow().encontroId()).isEqualTo(encontro);
    assertThat(linha(bia).orElseThrow().encontroId()).isEqualTo(encontro);
  }

  @Test
  void encontroCanceladoPorAusenciaAntesDoCicloDevolveOPresenteERemoveOAusente() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    String encontro = encontrosDeTeste.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    relogio.avancar(Duration.ofSeconds(61));

    // Expira primeiro via GET /api/encontro antes do ciclo de pareamento rodar.
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isNoContent());

    assertThat(
            jdbc.sql("select motivo from encontro where id = :id and encerrado_em is not null")
                .param("id", UUID.fromString(encontro))
                .query(String.class)
                .single())
        .isEqualTo("CANCELADA");
    assertThat(
            jdbc.sql("select count(*) from participante_encontro where encontro_id = :id and ativo")
                .param("id", UUID.fromString(encontro))
                .query(Long.class)
                .single())
        .isZero();
    assertThat(abertura.acompanhar(encontro, List.of(ana.id(), bia.id())))
        .contains(new AberturaDeEncontro.AcompanhamentoDoEncontro(false, true, Set.of(ana.id())));

    ciclo.executar();

    assertThat(fila.estado(ana.id())).contains(EstadoNaFila.aguardandoCompativel(entrouEm(ana)));
    assertThat(linha(ana)).isPresent();
    assertThat(linha(bia)).isEmpty();
    assertThat(esperas.desde(INICIO))
        .containsExactly(new Espera(INICIO.minusSeconds(60), INICIO, false));
  }

  @Test
  void encontroEncerradoPorSaidaAposEntradaDosDoisRemoveAmbosDaFilaSemDevolver() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    encontrosDeTeste.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(ana)))
        .andExpect(status().isNoContent());

    ciclo.executar();

    assertThat(linha(ana)).isEmpty();
    assertThat(linha(bia)).isEmpty();
    assertThat(fila.estado(ana.id())).isEmpty();
    assertThat(fila.estado(bia.id())).isEmpty();
    assertThat(esperas.desde(INICIO))
        .containsExactly(new Espera(INICIO, INICIO, true), new Espera(INICIO, INICIO, true));
  }

  @Test
  void encontroEncerradoPorSaidaAntesDeOOutroChegarNaoDevolveQuemSaiu() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    encontrosDeTeste.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(ana)))
        .andExpect(status().isNoContent());

    ciclo.executar();

    assertThat(linha(ana)).isEmpty();
    assertThat(linha(bia)).isEmpty();
    assertThat(esperas.desde(INICIO))
        .containsExactly(new Espera(INICIO, INICIO, false), new Espera(INICIO, INICIO, false));
  }

  @Test
  void voltarAFilaAntesDoCicloDepoisDoEncontroEncerradoEsperaUmParNovo() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    encontrosDeTeste.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(ana)))
        .andExpect(status().isNoContent());
    relogio.avancar(Duration.ofSeconds(2));
    Instant volta = relogio.instant();

    assertThat(fila.entrar(bia.id(), Optional.empty()))
        .isEqualTo(EstadoNaFila.aguardandoCompativel(volta));
    ciclo.executar();

    assertThat(fila.estado(bia.id())).contains(EstadoNaFila.aguardandoCompativel(volta));
    assertThat(linha(ana)).isEmpty();
    assertThat(esperas.desde(INICIO))
        .containsExactly(new Espera(INICIO, INICIO, true), new Espera(INICIO, INICIO, true));
  }

  @Test
  void consultaDepoisDoEncontroEncerradoDizForaDaFilaSemEsperarOCiclo() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    encontrosDeTeste.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    assertThat(fila.estado(bia.id()).map(EstadoNaFila::situacao)).contains(SituacaoNaFila.PAREADO);

    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(ana)))
        .andExpect(status().isNoContent());

    assertThat(fila.estado(ana.id())).isEmpty();
    assertThat(fila.estado(bia.id())).isEmpty();
  }

  /** Quem chegou vai voltar a esperar no próximo ciclo: dizer "fora da fila" seria falso. */
  @Test
  void consultaDepoisDeOParNaoAparecerNaoDizForaDaFila() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    encontrosDeTeste.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    relogio.avancar(Duration.ofSeconds(61));

    assertThat(fila.estado(ana.id())).isPresent();
  }

  @Test
  void voltarAFilaDepoisDeOParNaoAparecerMantemOLugarDeQuemChegou() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    encontrosDeTeste.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    relogio.avancar(Duration.ofSeconds(61));

    assertThat(fila.entrar(ana.id(), Optional.empty()))
        .isEqualTo(EstadoNaFila.aguardandoCompativel(INICIO));
    assertThat(linha(bia)).isEmpty();
  }

  @Test
  void voltarAFilaComOParceiroTravadoNaoFicaPresoAoEncontroEncerrado() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    encontrosDeTeste.parear(ana, bia);
    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(ana)))
        .andExpect(status().isNoContent());
    CountDownLatch travada = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    Future<?> trava =
        executor.submit(() ->
            transacao.executeWithoutResult(_ -> {
              jdbc.sql("select conta_id from fila_espera where conta_id = :conta for update")
                  .param("conta", bia.id().valor())
                  .query(UUID.class)
                  .single();
              travada.countDown();
              aguardar(liberar);
            }));
    try {
      aguardar(travada);

      assertThat(fila.entrar(ana.id(), Optional.empty()).situacao())
          .isEqualTo(SituacaoNaFila.AGUARDANDO_COMPATIVEL);
    } finally {
      liberar.countDown();
      trava.get(10, TimeUnit.SECONDS);
    }
  }

  @Test
  void encontroSumidoDevolveOsDois() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    encontrosDeTeste.parear(ana, bia);
    // Um reinício perde as salas em memória: a fila aponta para um encontro que não existe mais.
    jdbc.sql("update fila_espera set encontro_id = 'sumido'").update();

    ciclo.executar();

    assertThat(fila.estado(ana.id())).contains(EstadoNaFila.aguardandoCompativel(entrouEm(ana)));
    assertThat(fila.estado(bia.id())).contains(EstadoNaFila.aguardandoCompativel(entrouEm(bia)));
    assertThat(ultimo(bia, "fila.estado").get("situacao").asString())
        .isEqualTo("AGUARDANDO_COMPATIVEL");
  }

  @Test
  void doisCiclosSimultaneosNaoDuplicamPessoa() throws Exception {
    List<ContaDeTeste> quatro = quatroNaFila();

    simultaneos(ciclo, ciclo);

    assertThat(ocupacao.ativos()).isEqualTo(2);
    for (ContaDeTeste conta : quatro) {
      assertThat(linha(conta).orElseThrow().encontroId())
          .isEqualTo(abertura.encontroAtivoDe(conta.id()).orElseThrow());
    }
  }

  @Test
  void doisCiclosSimultaneosNaoPassamDaCapacidade() throws Exception {
    quatroNaFila();
    // Lote de 2: sem a trava do ciclo, cada um pegaria um par diferente (skip locked) e os dois
    // abririam a única vaga, porque calculam as vagas antes de qualquer abertura.
    CountDownLatch osDoisAbrindo = new CountDownLatch(2);
    AberturaDeEncontro esperaOOutro = esperaOOutroAbrir(abertura, osDoisAbrindo);

    simultaneos(cicloCom(1, 2, esperaOOutro), cicloCom(1, 2, esperaOOutro));

    assertThat(ocupacao.ativos()).isEqualTo(1);
    assertThat(
            jdbc.sql("select count(*) from fila_espera where encontro_id is not null")
                .query(Long.class)
                .single())
        .isEqualTo(2);
  }

  @Test
  void falhaAoAbrirRevertETudo() {
    List<ContaDeTeste> quatro = quatroNaFila();
    long eventosAntes = eventos();
    CicloDePareamento comFalha = cicloCom(config.maximoSimultaneos(), falhaNaSegunda(abertura));

    assertThatThrownBy(comFalha::executar).hasMessage("falha simulada");

    assertThat(
            jdbc.sql("select count(*) from fila_espera where encontro_id is not null")
                .query(Long.class)
                .single())
        .isZero();
    assertThat(eventos()).isEqualTo(eventosAntes);
    assertThat(cenariosJogados()).isZero();
    assertThat(ocupacao.ativos()).isZero();
    for (ContaDeTeste conta : quatro) {
      assertThat(abertura.encontroAtivoDe(conta.id())).isEmpty();
    }
  }

  @Test
  void limiteDeSalasDeixaOParNaFilaEOCicloSegue() {
    List<ContaDeTeste> quatro = quatroNaFila();
    CicloDePareamento comLimite =
        cicloCom(config.maximoSimultaneos(), recusaNaPrimeira(abertura, limiteDeSalas()));

    comLimite.executar();

    assertThat(ocupacao.ativos()).isEqualTo(1);
    assertThat(quatro.stream().filter(this::esperando)).hasSize(2);
  }

  @Test
  void perfilPerdidoAntesDeAbrirDeixaOParNaFila() {
    List<ContaDeTeste> quatro = quatroNaFila();
    CicloDePareamento comPerda =
        cicloCom(
            config.maximoSimultaneos(),
            recusaNaPrimeira(abertura, new IllegalStateException("Conta sem perfil público")));

    comPerda.executar();

    assertThat(ocupacao.ativos()).isEqualTo(1);
    assertThat(quatro.stream().filter(this::esperando)).hasSize(2);
  }

  @Test
  void estadoSoEPublicadoQuandoMuda() {
    CicloDePareamento deUmaVaga = cicloCom(1, abertura);
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    deUmaVaga.executar();
    deUmaVaga.executar();
    long semMudanca = eventosDe(ana, "fila.estado").size();

    naFila(contas.criarReal("Rui", NASCIMENTO));
    naFila(contas.criarReal("Rita", NASCIMENTO));
    deUmaVaga.executar();
    deUmaVaga.executar();

    List<JsonNode> estados = eventosDe(ana, "fila.estado");
    assertThat(semMudanca).isEqualTo(1);
    assertThat(estados).hasSize(2);
    assertThat(estados.getLast().get("situacao").asString()).isEqualTo("AGUARDANDO_VAGA");
  }

  @Test
  void estadoPublicadoPorOutraInstanciaEPublicadoDeNovo() {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    ciclo.executar();
    EstadoNaFila outro = EstadoNaFila.aguardandoVaga(INICIO, 3, null);
    transacao.executeWithoutResult(
        _ -> canal.publicar(ana.id(), new Evento(Fila.EVENTO_ESTADO, outro)));

    ciclo.executar();

    List<JsonNode> estados = eventosDe(ana, "fila.estado");
    assertThat(estados).hasSize(3);
    assertThat(estados.getLast().get("situacao").asString()).isEqualTo("AGUARDANDO_COMPATIVEL");
  }

  @Test
  void depoisDoReinicioOEstadoQueMudouEPublicado() {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    ciclo.executar();
    naFila(contas.criarReal("Rui", NASCIMENTO));
    naFila(contas.criarReal("Rita", NASCIMENTO));
    ciclo.executar();
    // Outra instância, sem memória dos ciclos anteriores, e com uma vaga só: Ana espera vaga.
    CicloDePareamento depoisDoReinicio = cicloCom(1, abertura);

    depoisDoReinicio.executar();

    JsonNode estado = ultimo(ana, "fila.estado");
    assertThat(estado.get("situacao").asString()).isEqualTo("AGUARDANDO_VAGA");
    assertThat(estado.get("posicao").asInt()).isEqualTo(1);
  }

  @Test
  void cicloNovoSemMudancaNaoPublica() {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    long antes = eventos();

    cicloCom(config.maximoSimultaneos(), abertura).executar();
    ciclo.executar();

    assertThat(eventos()).isEqualTo(antes);
    assertThat(eventosDe(ana, "fila.estado")).hasSize(1);
  }

  @Test
  void cicloComATravaPresaEPulado() throws Exception {
    ContaDeTeste ana = naFila(contas.criar("Ana", NASCIMENTO));
    naFila(contas.criar("Bia", NASCIMENTO));
    CountDownLatch travado = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    Future<?> outro =
        executor.submit(() ->
            transacao.executeWithoutResult(_ -> {
              repositorio.travarCiclo();
              travado.countDown();
              aguardar(liberar);
            }));
    aguardar(travado);
    double pulados = contagem("pulado");

    ciclo.executar();
    liberar.countDown();
    outro.get(10, TimeUnit.SECONDS);

    assertThat(contagem("pulado")).isEqualTo(pulados + 1);
    assertThat(esperando(ana)).isTrue();
  }

  private CicloDePareamento cicloCom(int maximo, AberturaDeEncontro aberturaDoCiclo) {
    return cicloCom(maximo, config.lote(), aberturaDoCiclo);
  }

  private CicloDePareamento cicloCom(int maximo, int lote, AberturaDeEncontro aberturaDoCiclo) {
    return cicloCom(maximo, lote, aberturaDoCiclo, canal);
  }

  private CicloDePareamento cicloCom(
      int maximo, int lote, AberturaDeEncontro aberturaDoCiclo, CanalDeEventos canalDoCiclo) {
    ConfigDoPareamento comMaximo =
        new ConfigDoPareamento(
            config.ciclo(), config.prazoParaEntrar(), config.ausenciaMaxima(), maximo, lote);
    return new CicloDePareamento(
        repositorio,
        esperas,
        perfis,
        pareamento,
        aberturaDoCiclo,
        ocupacao,
        escolha,
        historico,
        canalDoCiclo,
        transacao,
        comMaximo,
        relogio,
        new SimpleMeterRegistry());
  }

  /** Cada abertura espera a do outro ciclo chegar (até 2 s), para os dois abrirem juntos. */
  private static AberturaDeEncontro esperaOOutroAbrir(
      AberturaDeEncontro real, CountDownLatch osDoisAbrindo) {
    return new AberturaDelegada(real) {
      @Override
      public EncontroAberto abrirPareado(ParPareado par, String cenarioId) {
        osDoisAbrindo.countDown();
        try {
          osDoisAbrindo.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrompida) {
          Thread.currentThread().interrupt();
        }
        return super.abrirPareado(par, cenarioId);
      }
    };
  }

  private static AberturaDeEncontro falhaNaSegunda(AberturaDeEncontro real) {
    AtomicInteger chamadas = new AtomicInteger();
    return new AberturaDelegada(real) {
      @Override
      public EncontroAberto abrirPareado(ParPareado par, String cenarioId) {
        if (chamadas.incrementAndGet() == 2) {
          throw new IllegalArgumentException("falha simulada");
        }
        return super.abrirPareado(par, cenarioId);
      }
    };
  }

  private static AberturaDeEncontro recusaNaPrimeira(
      AberturaDeEncontro real, RuntimeException recusa) {
    AtomicInteger chamadas = new AtomicInteger();
    return new AberturaDelegada(real) {
      @Override
      public EncontroAberto abrirPareado(ParPareado par, String cenarioId) {
        if (chamadas.incrementAndGet() == 1) {
          throw recusa;
        }
        return super.abrirPareado(par, cenarioId);
      }
    };
  }

  /**
   * Uma recusa de negócio da abertura, como o {@code LIMITE_SALAS} da {@code room} (cujo erro não é
   * visível fora dela).
   */
  private static RuntimeException limiteDeSalas() {
    return CodigoSala.CAPACIDADE_CHEIA.erro();
  }

  /** Repassa tudo à abertura real; os testes sobrescrevem só o que muda. */
  private static class AberturaDelegada implements AberturaDeEncontro {

    private final AberturaDeEncontro real;

    AberturaDelegada(AberturaDeEncontro real) {
      this.real = real;
    }

    @Override
    public void travarEstado() {
      real.travarEstado();
    }

    @Override
    public EncontroAberto abrirPareado(ParPareado par, String cenarioId) {
      return real.abrirPareado(par, cenarioId);
    }

    @Override
    public ConvitePrivado abrirPrivado(ContaId criador, String cenarioId) {
      return real.abrirPrivado(criador, cenarioId);
    }

    @Override
    public void prepararPrivadosNaTransacao() {
      real.prepararPrivadosNaTransacao();
    }

    @Override
    public ConvitePrivado abrirPrivadoNaTransacao(ContaId criador, String cenarioId) {
      return real.abrirPrivadoNaTransacao(criador, cenarioId);
    }

    @Override
    public EncontroAberto entrarPrivadoPorId(String id, ContaId criador, ContaId convidado) {
      return real.entrarPrivadoPorId(id, criador, convidado);
    }

    @Override
    public Optional<ConvitePorId> convitePorId(String id, ContaId criador) {
      return real.convitePorId(id, criador);
    }

    @Override
    public EncontroAberto entrarPrivado(String convite, ContaId convidado) {
      return real.entrarPrivado(convite, convidado);
    }

    @Override
    public Optional<ContaId> criadorDoConvite(String convite) {
      return real.criadorDoConvite(convite);
    }

    @Override
    public Optional<String> encontroAtivoDe(ContaId conta) {
      return real.encontroAtivoDe(conta);
    }

    @Override
    public boolean ativo(String encontroId) {
      return real.ativo(encontroId);
    }

    @Override
    public void cancelarDaContaExcluida(ContaId conta) {
      real.cancelarDaContaExcluida(conta);
    }

    @Override
    public void cancelar(String encontroId) {
      real.cancelar(encontroId);
    }

    @Override
    public boolean presente(String encontroId, ContaId conta) {
      return real.presente(encontroId, conta);
    }

    @Override
    public Optional<AcompanhamentoDoEncontro> acompanhar(
        String encontroId, java.util.Collection<ContaId> contas) {
      return real.acompanhar(encontroId, contas);
    }
  }

  private void simultaneos(CicloDePareamento um, CicloDePareamento outro) throws Exception {
    CountDownLatch largada = new CountDownLatch(1);
    Future<?> primeiro =
        executor.submit(() -> {
          aguardar(largada);
          um.executar();
        });
    Future<?> segundo =
        executor.submit(() -> {
          aguardar(largada);
          outro.executar();
        });
    largada.countDown();
    primeiro.get(30, TimeUnit.SECONDS);
    segundo.get(30, TimeUnit.SECONDS);
  }

  private static void aguardar(CountDownLatch trava) {
    try {
      if (!trava.await(10, TimeUnit.SECONDS)) {
        throw new IllegalStateException("A outra thread não chegou");
      }
    } catch (InterruptedException interrompida) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(interrompida);
    }
  }

  private List<ContaDeTeste> quatroNaFila() {
    return List.of(
        naFila(contas.criar("Ana", NASCIMENTO)),
        naFila(contas.criar("Bia", NASCIMENTO)),
        naFila(contas.criar("Caio", NASCIMENTO)),
        naFila(contas.criar("Duda", NASCIMENTO)));
  }

  private ContaDeTeste naFila(ContaDeTeste conta) {
    fila.entrar(conta.id(), Optional.empty());
    espia.conectar(conta.id());
    return conta;
  }

  private void soNamoro(ContaDeTeste conta, String genero, String interesse) {
    jdbc.sql("update perfil set quer_namoro = true where conta_id = :conta")
        .param("conta", conta.id().valor())
        .update();
    jdbc.sql("update perfil set quer_amizade = false where conta_id = :conta")
        .param("conta", conta.id().valor())
        .update();
    jdbc.sql(
            """
            insert into namoro (conta_id, genero, interesses, consentido_em)
            values (:conta, :genero, array[:interesse], :agora)
            """)
        .param("conta", conta.id().valor())
        .param("genero", genero)
        .param("interesse", interesse)
        .param("agora", OffsetDateTime.parse("2026-11-22T12:00:00Z"))
        .update();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] sessao = conta.cookie().split("=", 2);
    return new Cookie(sessao[0], sessao[1]);
  }

  private Cookie assento(String encontro, ContaDeTeste conta) throws Exception {
    String[] sessao = conta.cookie().split("=", 2);
    Cookie assento =
        mvc.perform(
                post("/api/encontros/{id}/assento", encontro)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(new Cookie(sessao[0], sessao[1])))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getCookie("duora_assento");
    assertThat(assento).isNotNull();
    return assento;
  }

  private Optional<EntradaNaFila> linha(ContaDeTeste conta) {
    return repositorio.daConta(conta.id());
  }

  private boolean esperando(ContaDeTeste conta) {
    return linha(conta).map(entrada -> !entrada.pareada()).orElse(false);
  }

  private Instant entrouEm(ContaDeTeste conta) {
    return linha(conta).orElseThrow().entrouEm();
  }

  private List<ContaId> todasAsContas() {
    return jdbc.sql("select id from conta")
        .query((rs, linha) -> new ContaId(rs.getObject("id", UUID.class)))
        .list();
  }

  private long cenariosJogados() {
    return jdbc.sql("select count(*) from cenario_jogado").query(Long.class).single();
  }

  private long eventos() {
    return jdbc.sql("select count(*) from evento_conta").query(Long.class).single();
  }

  private List<JsonNode> eventosDe(ContaDeTeste conta, String nome) {
    return jdbc
        .sql(
            """
            select dados::text from evento_conta
            where conta_id = :conta and nome = :nome order by seq
            """)
        .param("conta", conta.id().valor())
        .param("nome", nome)
        .query(String.class)
        .list()
        .stream()
        .map(json::readTree)
        .toList();
  }

  private JsonNode ultimo(ContaDeTeste conta, String nome) {
    List<JsonNode> todos = eventosDe(conta, nome);
    assertThat(todos).as("eventos %s", nome).isNotEmpty();
    return todos.getLast();
  }

  private double contagem(String resultado) {
    var timer = metricas.find("duora.pareamento.ciclo").tag("resultado", resultado).timer();
    return timer == null ? 0 : timer.count();
  }
}
