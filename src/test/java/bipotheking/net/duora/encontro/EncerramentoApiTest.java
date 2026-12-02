package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class EncerramentoApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private Encontros encontros;
  @Autowired private RelogioDosEncontros relogioDosEncontros;
  @Autowired private VetosDePar vetos;
  @Autowired private EntregaEspia espia;
  @Autowired private MeterRegistry metricas;
  @Autowired private JsonMapper json;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void sairAvisaOOutroComTerminou() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = entrarNoEncontro(ana, bia);
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    sair(ana).andExpect(status().isNoContent());

    List<JsonNode> eventosAna = eventos(ana.id(), "encontro.encerrado");
    List<JsonNode> eventosBia = eventos(bia.id(), "encontro.encerrado");
    assertThat(eventosAna).hasSize(1);
    assertThat(eventosBia).hasSize(1);
    assertThat(eventosAna.getFirst().get("encontroId").asString()).isEqualTo(id);
    assertThat(eventosAna.getFirst().get("motivo").asString()).isEqualTo("SAIU");
    assertThat(eventosAna.getFirst().get("decisao").asBoolean()).isTrue();
    assertThat(eventosBia.getFirst().get("encontroId").asString()).isEqualTo(id);
    assertThat(eventosBia.getFirst().get("motivo").asString()).isEqualTo("TERMINOU");
    assertThat(eventosBia.getFirst().get("decisao").asBoolean()).isTrue();
    assertThat(espia.acordadas()).containsExactlyInAnyOrder(ana.id(), bia.id());
    consultar(ana).andExpect(status().isNoContent());
    consultar(bia).andExpect(status().isNoContent());
  }

  @Test
  void sairVetaOParNaMesmaTransacao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = entrarNoEncontro(ana, bia);

    sair(ana).andExpect(status().isNoContent());

    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.SAIDA);
    assertThat(motivoSql(id)).isEqualTo("SAIU");
  }

  @Test
  void sairDuasVezesE204() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    double antes = contagemMetrica("SAIU");

    sair(ana).andExpect(status().isNoContent());
    sair(ana).andExpect(status().isNoContent());

    assertThat(eventos(ana.id(), "encontro.encerrado")).hasSize(1);
    assertThat(eventos(bia.id(), "encontro.encerrado")).hasSize(1);
    assertThat(contagemMetrica("SAIU")).isEqualTo(antes + 1.0);
  }

  @Test
  void acordoLevaOsDoisADecisao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = entrarNoEncontro(ana, bia);

    pedirEncerramento(ana, "chave-acordo-0001")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.encontro.id").value(id))
        .andExpect(jsonPath("$.encontro.pedidoDeEncerrar.deVoce").value(true));
    consultar(bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.encontro.pedidoDeEncerrar.deVoce").value(false));

    responderEncerramento(bia, true).andExpect(status().isNoContent());

    assertThat(motivoSql(id)).isEqualTo("ACORDO");
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).isEmpty();
    for (ContaDeTeste participante : List.of(ana, bia)) {
      List<JsonNode> encerrados = eventos(participante.id(), "encontro.encerrado");
      assertThat(encerrados).hasSize(1);
      assertThat(encerrados.getFirst().get("encontroId").asString()).isEqualTo(id);
      assertThat(encerrados.getFirst().get("motivo").asString()).isEqualTo("ACORDO");
      assertThat(encerrados.getFirst().get("decisao").asBoolean()).isTrue();
      consultar(participante).andExpect(status().isNoContent());
    }
  }

  @Test
  void recusaPedidoRemoveSemEncerrar() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = entrarNoEncontro(ana, bia);

    pedirEncerramento(ana, "chave-recusa-0001").andExpect(status().isOk());
    responderEncerramento(bia, false)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.encontro.pedidoDeEncerrar").isEmpty());

    assertThat(encontros.encontroAtivo(id)).isTrue();
    assertThat(eventos(ana.id(), "encontro.encerrado")).isEmpty();
    assertThat(eventos(bia.id(), "encontro.encerrado")).isEmpty();
    consultar(ana)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.encontro.pedidoDeEncerrar").isEmpty());
    List<JsonNode> estadosAna = eventos(ana.id(), "encontro.estado");
    assertThat(estadosAna).hasSize(2);
    assertThat(estadosAna.getLast().get("encontro").get("pedidoDeEncerrar").isNull()).isTrue();
  }

  @Test
  void tempoEsgotadoLevaOsDoisADecisao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = pares.parear(ana, bia);
    consultar(ana).andExpect(status().isOk());
    relogio.avancar(Duration.ofSeconds(10));
    Instant inicio = relogio.instant();
    consultar(bia)
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.encontro.terminaEm").value(inicio.plus(Duration.ofMinutes(30)).toString()));

    relogio.avancar(Duration.ofMinutes(29).plusSeconds(59));
    relogioDosEncontros.verificar();
    assertThat(encontros.encontroAtivo(id)).isTrue();

    relogio.avancar(Duration.ofSeconds(1));
    relogioDosEncontros.verificar();

    assertThat(motivoSql(id)).isEqualTo("TEMPO_ESGOTADO");
    for (ContaDeTeste participante : List.of(ana, bia)) {
      List<JsonNode> encerrados = eventos(participante.id(), "encontro.encerrado");
      assertThat(encerrados).hasSize(1);
      assertThat(encerrados.getFirst().get("motivo").asString()).isEqualTo("TEMPO_ESGOTADO");
      assertThat(encerrados.getFirst().get("decisao").asBoolean()).isTrue();
      consultar(participante).andExpect(status().isNoContent());
    }
  }

  @Test
  void avisoChegaUmaVez() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    relogio.avancar(Duration.ofMinutes(24).plusSeconds(59));
    relogioDosEncontros.verificar();
    assertThat(eventos(ana.id(), "encontro.aviso")).isEmpty();
    consultar(ana)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.encontro.avisoFinal").value(false));

    relogio.avancar(Duration.ofSeconds(1));
    relogioDosEncontros.verificar();
    relogio.avancar(Duration.ofSeconds(5));
    relogioDosEncontros.verificar();

    for (ContaDeTeste participante : List.of(ana, bia)) {
      List<JsonNode> avisos = eventos(participante.id(), "encontro.aviso");
      assertThat(avisos).hasSize(1);
      assertThat(avisos.getFirst().get("restanteSegundos").asInt()).isEqualTo(300);
    }
    consultar(ana)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.encontro.avisoFinal").value(true));
  }

  @Test
  void pedidoVencidoAos60sSomeENaoAceita() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    pedirEncerramento(ana, "chave-expira-0001").andExpect(status().isOk());

    relogio.avancar(Duration.ofSeconds(60));
    relogioDosEncontros.verificar();

    consultar(bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.encontro.pedidoDeEncerrar").isEmpty());
    responderEncerramento(bia, true)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ACAO_DE_ENCONTRO_INVALIDA"));

    // Mesmo antes de o relógio rodar de novo, a regra de resposta recusa pedido já vencido.
    pedirEncerramento(ana, "chave-expira-0002").andExpect(status().isOk());
    relogio.avancar(Duration.ofSeconds(60));
    responderEncerramento(bia, true)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ACAO_DE_ENCONTRO_INVALIDA"));
  }

  @Test
  void conviteSemConvidadoVenceEm30Min() throws Exception {
    ContaDeTeste ana = conta("Ana");
    Encontros.Privada privada =
        encontros.criarPrivada(ana.id(), Apelido.de("Ana"), Terraco.CENARIO);

    relogio.avancar(Duration.ofMinutes(29).plusSeconds(59));
    relogioDosEncontros.verificar();
    assertThat(encontros.criadorDoConvite(privada.convite().valor())).contains(ana.id());

    relogio.avancar(Duration.ofSeconds(1));
    relogioDosEncontros.verificar();

    assertThat(motivoSql(privada.id())).isEqualTo("CONVITE_EXPIROU");
    assertThat(encontros.criadorDoConvite(privada.convite().valor())).isEmpty();
    List<JsonNode> encerrados = eventos(ana.id(), "encontro.encerrado");
    assertThat(encerrados).hasSize(1);
    assertThat(encerrados.getFirst().get("motivo").asString()).isEqualTo("CONVITE_EXPIROU");
    assertThat(encerrados.getFirst().get("decisao").asBoolean()).isFalse();
    consultar(ana).andExpect(status().isNoContent());
  }

  @Test
  void ausenciaAposPareamentoCancelaAos60s() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = pares.parear(ana, bia);
    consultar(ana).andExpect(status().isOk());

    relogio.avancar(Duration.ofSeconds(60));
    relogioDosEncontros.verificar();
    assertThat(encontros.encontroAtivo(id)).isTrue();

    relogio.avancar(Duration.ofSeconds(1));
    relogioDosEncontros.verificar();

    assertThat(motivoSql(id)).isEqualTo("CANCELADA");
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).isEmpty();
    for (ContaDeTeste participante : List.of(ana, bia)) {
      List<JsonNode> encerrados = eventos(participante.id(), "encontro.encerrado");
      assertThat(encerrados).hasSize(1);
      assertThat(encerrados.getFirst().get("motivo").asString()).isEqualTo("CANCELADO");
      assertThat(encerrados.getFirst().get("decisao").asBoolean()).isFalse();
    }
  }

  @Test
  void pedidoRepetidoComAMesmaChaveNaoDuplica() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    String chave = "chave-idempotente-01";

    String primeira =
        pedirEncerramento(ana, chave)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.encontro.pedidoDeEncerrar.deVoce").value(true))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    String segunda =
        pedirEncerramento(ana, chave)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    assertThat(json.readTree(segunda)).isEqualTo(json.readTree(primeira));
    assertThat(eventos(bia.id(), "encontro.estado")).hasSize(1);
  }

  @Test
  void acaoForaDaFaseRetorna409AcaoInvalida() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    pares.parear(ana, bia);
    consultar(ana).andExpect(status().isOk());

    // Ainda em AguardandoPresenca porque Bia não chegou: pedir encerramento retorna 409.
    pedirEncerramento(ana, "chave-antes-0001")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ACAO_DE_ENCONTRO_INVALIDA"));

    consultar(bia).andExpect(status().isOk());
    // Sem pedido aberto: responder retorna 409.
    responderEncerramento(bia, true)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ACAO_DE_ENCONTRO_INVALIDA"));

    // Pedido aberto por Ana: Bia não pode abrir segundo, e Ana não pode aceitar o próprio.
    pedirEncerramento(ana, "chave-antes-0002").andExpect(status().isOk());
    pedirEncerramento(bia, "chave-antes-0003")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ACAO_DE_ENCONTRO_INVALIDA"));
    responderEncerramento(ana, true)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ACAO_DE_ENCONTRO_INVALIDA"));
  }

  @Test
  void metricaContaPorMotivo() throws Exception {
    double saiuAntes = contagemMetrica("SAIU");
    double acordoAntes = contagemMetrica("ACORDO");
    double tempoAntes = contagemMetrica("TEMPO_ESGOTADO");

    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarPareadaDireta(ana, "Ana", bia, "Bia");
    sair(ana).andExpect(status().isNoContent());

    ContaDeTeste caio = conta("Caio");
    ContaDeTeste dora = conta("Dora");
    entrarPareadaDireta(caio, "Caio", dora, "Dora");
    pedirEncerramento(caio, "chave-metr-0001").andExpect(status().isOk());
    responderEncerramento(dora, true).andExpect(status().isNoContent());

    ContaDeTeste eva = conta("Eva");
    ContaDeTeste feli = conta("Feli");
    entrarPareadaDireta(eva, "Eva", feli, "Feli");
    relogio.avancar(Duration.ofMinutes(30));
    relogioDosEncontros.verificar();

    assertThat(contagemMetrica("SAIU")).isEqualTo(saiuAntes + 1.0);
    assertThat(contagemMetrica("ACORDO")).isEqualTo(acordoAntes + 1.0);
    assertThat(contagemMetrica("TEMPO_ESGOTADO")).isEqualTo(tempoAntes + 1.0);
  }

  @Test
  void publicoEmAguardandoPresencaAposSessentaSegundosExpiraNoGetENoBoot() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String idConsulta = pares.parear(ana, bia);
    consultar(ana).andExpect(status().isOk());

    relogio.avancar(Duration.ofSeconds(60));
    consultar(ana).andExpect(status().isOk());

    relogio.avancar(Duration.ofSeconds(1));
    consultar(ana).andExpect(status().isNoContent());
    assertThat(motivoSql(idConsulta)).isEqualTo("CANCELADA");
    assertThat(eventos(ana.id(), "encontro.encerrado")).hasSize(1);
    assertThat(eventos(bia.id(), "encontro.encerrado")).hasSize(1);

    ContaDeTeste caio = conta("Caio");
    ContaDeTeste dora = conta("Dora");
    String idBoot = pares.parear(caio, dora);
    relogio.avancar(Duration.ofSeconds(61));
    assertThat(encontros.carregarNoBoot()).isZero();
    assertThat(motivoSql(idBoot)).isEqualTo("CANCELADA");
  }

  @Test
  void expiracaoAoLancarForaDeEncontroEmComContaEResponderNaoSofreRollback() throws Exception {
    double tempoAntes = contagemMetrica("TEMPO_ESGOTADO");
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String idPedido = entrarNoEncontro(ana, bia);
    relogio.avancar(Duration.ofMinutes(30));

    pedirEncerramento(ana, "chave-rollback-01")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FORA_DE_ENCONTRO"));

    assertThat(encontros.encontroAtivo(idPedido)).isFalse();
    assertThat(motivoSql(idPedido)).isEqualTo("TEMPO_ESGOTADO");
    assertThat(eventos(ana.id(), "encontro.encerrado")).hasSize(1);
    assertThat(contagemMetrica("TEMPO_ESGOTADO")).isEqualTo(tempoAntes + 1.0);

    ContaDeTeste caio = conta("Caio");
    ContaDeTeste dora = conta("Dora");
    String idResposta = entrarNoEncontro(caio, dora);
    pedirEncerramento(caio, "chave-rollback-02").andExpect(status().isOk());
    relogio.avancar(Duration.ofMinutes(30));

    responderEncerramento(dora, true)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FORA_DE_ENCONTRO"));

    assertThat(encontros.encontroAtivo(idResposta)).isFalse();
    assertThat(motivoSql(idResposta)).isEqualTo("TEMPO_ESGOTADO");
    assertThat(eventos(dora.id(), "encontro.encerrado")).hasSize(1);
    assertThat(contagemMetrica("TEMPO_ESGOTADO")).isEqualTo(tempoAntes + 2.0);
  }

  @Test
  void relogioDosEncontrosPreservaPresentesParaAcompanharAposCancelarPorAusencia()
      throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = pares.parear(ana, bia);
    consultar(ana).andExpect(status().isOk());

    relogio.avancar(Duration.ofSeconds(61));
    relogioDosEncontros.verificar();

    assertThat(motivoSql(id)).isEqualTo("CANCELADA");
    assertThat(encontros.acompanhar(id, List.of(ana.id(), bia.id())))
        .contains(
            new bipotheking.net.duora.sala.AberturaDeEncontro.AcompanhamentoDoEncontro(
                false, true, java.util.Set.of(ana.id())));
  }

  private void entrarPareadaDireta(ContaDeTeste a, String apelidoA, ContaDeTeste b, String apelidoB)
      throws Exception {
    encontros.criarPareada(
        a.id(), Apelido.de(apelidoA), b.id(), Apelido.de(apelidoB), Terraco.CENARIO);
    consultar(a).andExpect(status().isOk());
    consultar(b).andExpect(status().isOk());
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, NASCIMENTO);
  }

  private String entrarNoEncontro(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String id = pares.parear(ana, bia);
    consultar(ana).andExpect(status().isOk());
    consultar(bia).andExpect(status().isOk());
    return id;
  }

  private ResultActions consultar(ContaDeTeste conta) throws Exception {
    return mvc.perform(get("/api/encontro").cookie(cookie(conta)));
  }

  private ResultActions pedirEncerramento(ContaDeTeste conta, String chave) throws Exception {
    return mvc.perform(
        post("/api/encontro/encerrar")
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", chave)
            .cookie(cookie(conta)));
  }

  private ResultActions responderEncerramento(ContaDeTeste conta, boolean aceito) throws Exception {
    return mvc.perform(
        post("/api/encontro/encerrar/resposta")
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"aceito\":" + aceito + "}"));
  }

  private ResultActions sair(ContaDeTeste conta) throws Exception {
    return mvc.perform(
        post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(conta)));
  }

  private List<JsonNode> eventos(ContaId conta, String nome) {
    return jdbc
        .sql(
            """
            select dados::text from evento_conta
            where conta_id = :conta and nome = :nome
            order by seq
            """)
        .param("conta", conta.valor())
        .param("nome", nome)
        .query(String.class)
        .list()
        .stream()
        .map(json::readTree)
        .toList();
  }

  private String motivoSql(String encontroId) {
    return jdbc.sql("select motivo from encontro where id = :id and encerrado_em is not null")
        .param("id", UUID.fromString(encontroId))
        .query(String.class)
        .single();
  }

  private double contagemMetrica(String motivo) {
    Counter counter = metricas.find("duora.encontros.encerrados").tag("motivo", motivo).counter();
    return counter == null ? 0.0 : counter.count();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
