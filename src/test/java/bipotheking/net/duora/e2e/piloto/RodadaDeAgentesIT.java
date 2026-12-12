package bipotheking.net.duora.e2e.piloto;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.e2e.RegexDoNavegador;
import bipotheking.net.duora.e2e.piloto.PerfisDaRodada.Agente;
import bipotheking.net.duora.e2e.piloto.PerfisDaRodada.EspecificacaoDePerfil;
import bipotheking.net.duora.e2e.piloto.PerfisDaRodada.EstadoFilaJson;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.assertions.LocatorAssertions;
import com.microsoft.playwright.assertions.PageAssertions;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.RequestOptions;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Rodada controlada com agentes sintéticos {@code @teste.duora.invalid} executada pelo perfil
 * {@code -Ppiloto} contra {@code -Dduora.url}, limpando todas as contas criadas via {@code POST
 * /api/conta/exclusao} e gravando {@code target/piloto/rodada-<data>/relatorio.json}.
 */
class RodadaDeAgentesIT {

  private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
  private static final Duration ESPERA_CICLO = Duration.ofSeconds(20);
  private static final long ESPERA_INCOMPATIVEIS_MS = 7_000L;

  private static RelatorioDaRodada relatorio;

  private PerfisDaRodada perfis;
  private Playwright playwright;
  private final List<Agente> agentes = new ArrayList<>();

  @BeforeAll
  static void iniciarRelatorio() {
    PerfisDaRodada ambiente = PerfisDaRodada.carregar();
    relatorio = new RelatorioDaRodada(ambiente.alvoSemPii());
  }

  @BeforeEach
  void preparar() {
    perfis = PerfisDaRodada.carregar();
    playwright = Playwright.create();
  }

  /**
   * A exclusão das contas usa a sessão de cada contexto: nenhum teste fecha o navegador, que só cai
   * com o {@code playwright.close()} daqui, depois da limpeza.
   */
  @AfterEach
  void limparContas() {
    Throwable falha = null;
    long criadas = agentes.size();
    long excluidas = 0L;
    for (Agente agente : agentes) {
      try {
        agente.sairDoEncontroSeAtivo();
      } catch (Throwable erro) {
        if (falha == null) falha = erro;
      }
      try {
        agente.desistirDaFila();
      } catch (Throwable erro) {
        if (falha == null) falha = erro;
      }
      try {
        agente.excluir();
        excluidas++;
      } catch (Throwable erro) {
        if (falha == null) falha = erro;
      }
    }
    relatorio.registrarContas(criadas, excluidas);
    agentes.clear();
    if (playwright != null) {
      playwright.close();
    }
    if (falha != null) {
      throw new AssertionError("Falha na limpeza das contas da rodada piloto", falha);
    }
  }

  @AfterAll
  static void gravarRelatorio() throws IOException {
    if (relatorio != null) {
      relatorio.gravar();
    }
  }

  @Test
  void paresCompativeisSaoPareadosEIncompativeisNao() throws InterruptedException {
    long inicio = System.currentTimeMillis();
    boolean sucesso = false;
    Map<String, Long> contagens = new LinkedHashMap<>();
    Map<String, Object> evidencias = new LinkedHashMap<>();
    try {
      List<Agente> lote = perfis.criarLote24(playwright, agentes);
      assertThat(lote).hasSize(24);
      contagens.put("contasLote24", (long) lote.size());

      Map<String, List<Agente>> porGrupo =
          lote.stream()
              .collect(
                  Collectors.groupingBy(Agente::grupo, LinkedHashMap::new, Collectors.toList()));

      long paresFormados = 0L;
      for (String grupo :
          List.of(
              "AMIZADE_SP",
              "NAMORO_COMPATIVEL",
              "FAIXA_COMPATIVEL",
              "RAIO_SP_COMPATIVEL",
              "CAMPINAS_COMPATIVEL")) {
        List<Agente> grupoAgentes = porGrupo.get(grupo);
        assertThat(grupoAgentes).isNotEmpty();
        paresFormados += validarGrupoCompativel(grupoAgentes);
      }
      contagens.put("paresCompativeisFormados", paresFormados);
      assertThat(paresFormados).isEqualTo(7L);

      List<Agente> incompativeis = porGrupo.get("INCOMPATIVEIS");
      assertThat(incompativeis).hasSize(10);
      for (Agente agente : incompativeis) {
        agente.entrarNaFila();
      }
      Thread.sleep(ESPERA_INCOMPATIVEIS_MS);

      for (Agente agente : incompativeis) {
        EstadoFilaJson estado = agente.estadoNaFila();
        assertThat(estado).as("estado na fila de conta incompatível").isNotNull();
        assertThat(estado.situacao()).isEqualTo("AGUARDANDO_COMPATIVEL");
        assertThat(estado.encontroId()).isNull();
      }
      incompativeis.forEach(Agente::desistirDaFila);
      contagens.put("incompativeisMantidosSemPar", (long) incompativeis.size());
      evidencias.put(
          "gruposValidados",
          List.of(
              "AMIZADE_SP",
              "NAMORO_COMPATIVEL",
              "FAIXA_COMPATIVEL",
              "RAIO_SP_COMPATIVEL",
              "CAMPINAS_COMPATIVEL",
              "INCOMPATIVEIS"));
      sucesso = true;
    } finally {
      relatorio.registrar(
          "paresCompativeisSaoPareadosEIncompativeisNao",
          sucesso,
          System.currentTimeMillis() - inicio,
          contagens,
          evidencias);
    }
  }

  @Test
  void excedenteEsperaComPosicao() {
    long inicio = System.currentTimeMillis();
    boolean sucesso = false;
    Map<String, Long> contagens = new LinkedHashMap<>();
    Map<String, Object> evidencias = new LinkedHashMap<>();
    Agente admin = null;
    Integer capacidadeOriginal = null;
    try {
      int capacidadeAlvo = 10;
      if (perfis.ehLocalhost() && perfis.adminEmail().endsWith("@teste.duora.invalid")) {
        admin = perfis.abrirSessaoAdmin(playwright, perfis.adminEmail(), agentes);
        int atual = consultarCapacidadePiloto(admin);
        if (atual > 10) {
          capacidadeOriginal = atual;
          definirCapacidadePiloto(admin, 2);
          capacidadeAlvo = 2;
        } else {
          capacidadeAlvo = atual;
        }
      }

      int totalPares = capacidadeAlvo + 1;
      List<Agente> participantes = new ArrayList<>(totalPares * 2);
      for (int i = 1; i <= totalPares * 2; i++) {
        EspecificacaoDePerfil spec =
            PerfisDaRodada.amizadeSemLimite("EXCEDENTE", "Excedente " + i, "1948-03-10", 77, 80);
        participantes.add(perfis.criarAgente(playwright, agentes, spec));
      }

      for (Agente agente : participantes) {
        agente.entrarNaFila();
      }

      AtomicReference<Map<String, EstadoFilaJson>> snapshotRef = new AtomicReference<>();
      await()
          .atMost(ESPERA_CICLO)
          .pollInterval(Duration.ofMillis(400))
          .untilAsserted(() -> {
            Map<String, EstadoFilaJson> estados = new LinkedHashMap<>();
            int pareados = 0;
            int aguardandoVaga = 0;
            for (Agente agente : participantes) {
              EstadoFilaJson estado = agente.estadoNaFila();
              if (estado == null) {
                continue;
              }
              estados.put(agente.contaId(), estado);
              if ("PAREADO".equals(estado.situacao())) {
                pareados++;
                assertThat(agente.consultarEncontroStatus()).isEqualTo(200);
              } else if ("AGUARDANDO_VAGA".equals(estado.situacao())) {
                aguardandoVaga++;
                assertThat(estado.posicao()).isNotNull().isGreaterThanOrEqualTo(1);
              }
            }
            assertThat(pareados).as("contas pareadas até o teto").isGreaterThanOrEqualTo(2);
            assertThat(aguardandoVaga)
                .as("contas excedentes em AGUARDANDO_VAGA")
                .isGreaterThanOrEqualTo(2);
            snapshotRef.set(estados);
          });

      Map<String, EstadoFilaJson> estados = snapshotRef.get();
      long totalPareados =
          estados.values().stream().filter(e -> "PAREADO".equals(e.situacao())).count();
      long totalAguardando =
          estados.values().stream().filter(e -> "AGUARDANDO_VAGA".equals(e.situacao())).count();
      List<Integer> posicoes =
          estados.values().stream()
              .filter(e -> "AGUARDANDO_VAGA".equals(e.situacao()))
              .map(EstadoFilaJson::posicao)
              .filter(Objects::nonNull)
              .sorted()
              .toList();

      contagens.put("contasNaRodada", (long) participantes.size());
      contagens.put("contasPareadas", totalPareados);
      contagens.put("contasAguardandoVaga", totalAguardando);
      evidencias.put("posicoesObservadas", posicoes);
      sucesso = true;
    } finally {
      if (admin != null && capacidadeOriginal != null) {
        definirCapacidadePiloto(admin, capacidadeOriginal);
      }
      relatorio.registrar(
          "excedenteEsperaComPosicao",
          sucesso,
          System.currentTimeMillis() - inicio,
          contagens,
          evidencias);
    }
  }

  @Test
  void jornadaCompletaComFeedback() {
    long inicio = System.currentTimeMillis();
    boolean sucesso = false;
    Map<String, Long> contagens = new LinkedHashMap<>();
    Map<String, Object> evidencias = new LinkedHashMap<>();
    Browser browser = perfis.abrirChromium(playwright);
    try {
      Agente ana =
          perfis.criarAgenteNoBrowser(
              browser,
              agentes,
              PerfisDaRodada.amizadeSemLimite("FEEDBACK", "Piloto Ana", "1942-05-10", 83, 85));
      Agente bruno =
          perfis.criarAgenteNoBrowser(
              browser,
              agentes,
              PerfisDaRodada.amizadeSemLimite("FEEDBACK", "Piloto Bruno", "1942-05-11", 83, 85));

      Page pageA = ana.browserContext().newPage();
      Page pageB = bruno.browserContext().newPage();

      entrarNaFilaPelaUi(pageA);
      entrarNaFilaPelaUi(pageB);

      assertNoEncontroCom(pageA, "Piloto Bruno");
      assertNoEncontroCom(pageB, "Piloto Ana");

      pageA
          .getByRole(
              AriaRole.BUTTON,
              new Page.GetByRoleOptions().setName("Pedir para encerrar").setExact(true))
          .click();
      pageB
          .getByRole(
              AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Encerrar").setExact(true))
          .click();

      assertThat(pageA)
          .hasURL(
              Pattern.compile("/encontros/.+/decisao"),
              new PageAssertions.HasURLOptions().setTimeout(10_000));
      assertThat(pageB)
          .hasURL(
              Pattern.compile("/encontros/.+/decisao"),
              new PageAssertions.HasURLOptions().setTimeout(10_000));

      pageA
          .getByRole(
              AriaRole.BUTTON,
              new Page.GetByRoleOptions().setName("Sim, quero me conectar").setExact(true))
          .click();
      String pergunta = "Você gostaria de fazer algo assim de novo com alguém?";
      assertThat(pageA.getByText(pergunta, new Page.GetByTextOptions().setExact(true))).isVisible();
      pageA
          .getByRole(AriaRole.RADIO, new Page.GetByRoleOptions().setName("Sim").setExact(true))
          .check();
      pageA.getByLabel(Pattern.compile("^Quer contar mais\\?")).fill("Rodada piloto completa.");
      pageA
          .getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Enviar").setExact(true))
          .click();
      assertThat(
              pageA.getByText(
                  "Recebemos sua resposta. Ela ajuda a melhorar o Duora.",
                  new Page.GetByTextOptions().setExact(true)))
          .isVisible();

      pageB
          .getByRole(
              AriaRole.BUTTON,
              new Page.GetByRoleOptions().setName("Sim, quero me conectar").setExact(true))
          .click();
      assertThat(
              pageB.getByRole(
                  AriaRole.HEADING,
                  new Page.GetByRoleOptions().setName("Vocês se conectaram.").setExact(true)))
          .isVisible();
      assertThat(pageB.getByText(pergunta, new Page.GetByTextOptions().setExact(true))).isVisible();
      pageB
          .getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Pular").setExact(true))
          .click();
      assertThat(pageB.getByText(pergunta, new Page.GetByTextOptions().setExact(true))).hasCount(0);

      contagens.put("feedbacksEnviados", 1L);
      contagens.put("feedbacksPulados", 1L);
      evidencias.put("fluxo", "fila->encontro->encerramento->decisao->feedback");
      sucesso = true;
    } finally {
      relatorio.registrar(
          "jornadaCompletaComFeedback",
          sucesso,
          System.currentTimeMillis() - inicio,
          contagens,
          evidencias);
    }
  }

  @Test
  void sairEBloquearValemNaHora() throws InterruptedException {
    long inicio = System.currentTimeMillis();
    boolean sucesso = false;
    Map<String, Long> contagens = new LinkedHashMap<>();
    Map<String, Object> evidencias = new LinkedHashMap<>();
    try {
      // 1. Saída unilateral encerra na hora e libera decisão
      Agente a =
          perfis.criarAgente(
              playwright,
              agentes,
              PerfisDaRodada.amizadeSemLimite("SAIR", "Sair A", "1940-02-01", 85, 87));
      Agente b =
          perfis.criarAgente(
              playwright,
              agentes,
              PerfisDaRodada.amizadeSemLimite("SAIR", "Sair B", "1940-02-02", 85, 87));

      a.entrarNaFila();
      b.entrarNaFila();
      String encontroSair = aguardarParUnico(a, b);
      assertThat(a.consultarEncontroStatus()).isEqualTo(200);
      assertThat(b.consultarEncontroStatus()).isEqualTo(200);

      a.sairDoEncontroSeAtivo();
      assertThat(b.consultarEncontroStatus()).isEqualTo(204);
      assertThat(b.consultarDecisaoStatus(encontroSair)).isEqualTo(200);

      // 2. Bloqueio encerra na hora e impede novo pareamento na fila
      Agente c =
          perfis.criarAgente(
              playwright,
              agentes,
              PerfisDaRodada.amizadeSemLimite("BLOQUEAR", "Bloq C", "1938-02-01", 87, 89));
      Agente d =
          perfis.criarAgente(
              playwright,
              agentes,
              PerfisDaRodada.amizadeSemLimite("BLOQUEAR", "Bloq D", "1938-02-02", 87, 89));

      c.entrarNaFila();
      d.entrarNaFila();
      String encontroBloqueio = aguardarParUnico(c, d);
      assertThat(c.consultarEncontroStatus()).isEqualTo(200);
      assertThat(d.consultarEncontroStatus()).isEqualTo(200);

      c.bloquearEncontro(encontroBloqueio);
      assertThat(d.consultarEncontroStatus()).isEqualTo(204);

      c.entrarNaFila();
      d.entrarNaFila();
      Thread.sleep(ESPERA_INCOMPATIVEIS_MS);

      EstadoFilaJson estadoC = c.estadoNaFila();
      EstadoFilaJson estadoD = d.estadoNaFila();
      assertThat(estadoC).isNotNull();
      assertThat(estadoD).isNotNull();
      assertThat(estadoC.situacao()).isEqualTo("AGUARDANDO_COMPATIVEL");
      assertThat(estadoD.situacao()).isEqualTo("AGUARDANDO_COMPATIVEL");
      c.desistirDaFila();
      d.desistirDaFila();

      contagens.put("saidasImediatas", 1L);
      contagens.put("bloqueiosComVetoNaFila", 1L);
      evidencias.put("vetoNaFilaConfirmado", true);
      sucesso = true;
    } finally {
      relatorio.registrar(
          "sairEBloquearValemNaHora",
          sucesso,
          System.currentTimeMillis() - inicio,
          contagens,
          evidencias);
    }
  }

  @Test
  void conversaDepoisDaConexao() {
    long inicio = System.currentTimeMillis();
    boolean sucesso = false;
    Map<String, Long> contagens = new LinkedHashMap<>();
    Map<String, Object> evidencias = new LinkedHashMap<>();
    Browser browser = perfis.abrirChromium(playwright);
    try {
      Agente ana =
          perfis.criarAgenteNoBrowser(
              browser,
              agentes,
              PerfisDaRodada.amizadeSemLimite("CONEXAO", "Conexao Ana", "1936-04-01", 89, 91));
      Agente bia =
          perfis.criarAgenteNoBrowser(
              browser,
              agentes,
              PerfisDaRodada.amizadeSemLimite("CONEXAO", "Conexao Bia", "1936-04-02", 89, 91));

      ana.entrarNaFila();
      bia.entrarNaFila();
      String encontroId = aguardarParUnico(ana, bia);
      assertThat(ana.consultarEncontroStatus()).isEqualTo(200);
      assertThat(bia.consultarEncontroStatus()).isEqualTo(200);

      ana.pedirEncerramento("encerrar-" + encontroId);
      bia.responderEncerramento(true);
      ana.votarDecisao(encontroId, "SIM");
      bia.votarDecisao(encontroId, "SIM");

      Page pageA = ana.browserContext().newPage();
      Page pageB = bia.browserContext().newPage();
      pageA.navigate(perfis.url("conexoes"));
      assertThat(
              pageA.getByRole(
                  AriaRole.HEADING, new Page.GetByRoleOptions().setName("Conexões").setExact(true)))
          .isVisible();
      pageA
          .getByRole(AriaRole.LINK)
          .filter(
              new com.microsoft.playwright.Locator.FilterOptions()
                  .setHas(
                      pageA.getByText("Conexao Bia", new Page.GetByTextOptions().setExact(true))))
          .click();
      assertThat(
              pageA.getByRole(
                  AriaRole.HEADING,
                  new Page.GetByRoleOptions().setName("Conversa com Conexao Bia").setExact(true)))
          .isVisible();

      String mensagem = "Olá pela conexão pós-encontro!";
      pageA.getByLabel("Mensagem", new Page.GetByLabelOptions().setExact(true)).fill(mensagem);
      pageA
          .getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Enviar").setExact(true))
          .click();
      assertThat(pageA.getByLabel("Mensagem", new Page.GetByLabelOptions().setExact(true)))
          .hasValue("");

      pageB.navigate(perfis.url("conexoes"));
      pageB
          .getByRole(AriaRole.LINK)
          .filter(
              new com.microsoft.playwright.Locator.FilterOptions()
                  .setHas(
                      pageB.getByText("Conexao Ana", new Page.GetByTextOptions().setExact(true))))
          .click();
      assertThat(
              pageB.getByRole(
                  AriaRole.LIST, new Page.GetByRoleOptions().setName("Mensagens").setExact(true)))
          .containsText(mensagem);
      pageB.reload();
      assertThat(
              pageB.getByRole(
                  AriaRole.LIST, new Page.GetByRoleOptions().setName("Mensagens").setExact(true)))
          .containsText(mensagem);

      contagens.put("mensagensPersistidas", 1L);
      evidencias.put("persistenciaAposRecarga", true);
      sucesso = true;
    } finally {
      relatorio.registrar(
          "conversaDepoisDaConexao",
          sucesso,
          System.currentTimeMillis() - inicio,
          contagens,
          evidencias);
    }
  }

  @Test
  @EnabledIfSystemProperty(named = "duora.piloto.admin.email", matches = ".+")
  void metricasReaisNaoMudam() {
    Assumptions.assumeTrue(perfis.ehLocalhost(), "metricasReaisNaoMudam só roda contra localhost");
    Assumptions.assumeTrue(
        perfis.adminEmail().endsWith("@teste.duora.invalid"),
        "duora.piloto.admin.email deve ser uma conta de teste @teste.duora.invalid");

    long inicio = System.currentTimeMillis();
    boolean sucesso = false;
    Map<String, Long> contagens = new LinkedHashMap<>();
    Map<String, Object> evidencias = new LinkedHashMap<>();
    try {
      Agente admin = perfis.abrirSessaoAdmin(playwright, perfis.adminEmail(), agentes);
      String hoje = LocalDate.now(FUSO).toString();
      Map<String, Object> antes = consultarMetricasHoje(admin, hoje);

      Agente ana =
          perfis.criarAgente(
              playwright,
              agentes,
              PerfisDaRodada.amizadeSemLimite("METRICAS", "Metr A", "1934-01-10", 91, 93));
      Agente bia =
          perfis.criarAgente(
              playwright,
              agentes,
              PerfisDaRodada.amizadeSemLimite("METRICAS", "Metr B", "1934-01-11", 91, 93));

      ana.entrarNaFila();
      bia.entrarNaFila();
      String encontroId = aguardarParUnico(ana, bia);
      assertThat(ana.consultarEncontroStatus()).isEqualTo(200);
      assertThat(bia.consultarEncontroStatus()).isEqualTo(200);

      ana.pedirEncerramento("metricas-" + encontroId);
      bia.responderEncerramento(true);
      ana.votarDecisao(encontroId, "SIM");
      bia.votarDecisao(encontroId, "SIM");
      ana.enviarFeedback(encontroId, "SIM", "Teste de isolamento");
      String conexaoId = ana.primeiraConexaoId();
      ana.enviarMensagemConexao(conexaoId, "Mensagem sintética");

      ana.excluir();
      bia.excluir();

      Map<String, Object> depois = consultarMetricasHoje(admin, hoje);
      assertThat(depois).isEqualTo(antes);

      contagens.put("metricasComparadas", (long) antes.size());
      evidencias.put("metricasReaisInalteradas", true);
      sucesso = true;
    } finally {
      relatorio.registrar(
          "metricasReaisNaoMudam",
          sucesso,
          System.currentTimeMillis() - inicio,
          contagens,
          evidencias);
    }
  }

  private long validarGrupoCompativel(List<Agente> grupo) {
    assertThat(grupo.size() % 2).isZero();
    for (Agente agente : grupo) {
      agente.entrarNaFila();
    }
    try {
      await()
          .atMost(ESPERA_CICLO)
          .pollInterval(Duration.ofMillis(400))
          .untilAsserted(() -> {
            Map<String, Long> porEncontro = new HashMap<>();
            for (Agente agente : grupo) {
              EstadoFilaJson estado = agente.estadoNaFila();
              assertThat(estado).isNotNull();
              assertThat(estado.situacao()).isEqualTo("PAREADO");
              assertThat(estado.encontroId()).isNotBlank();
              porEncontro.merge(estado.encontroId(), 1L, Long::sum);
            }
            assertThat(porEncontro).hasSize(grupo.size() / 2);
            assertThat(porEncontro.values()).allMatch(contagem -> contagem == 2L);
          });
      for (Agente agente : grupo) {
        assertThat(agente.consultarEncontroStatus()).isEqualTo(200);
      }
      return grupo.size() / 2L;
    } finally {
      grupo.forEach(Agente::sairDoEncontroSeAtivo);
      grupo.forEach(Agente::desistirDaFila);
    }
  }

  private String aguardarParUnico(Agente a, Agente b) {
    AtomicReference<String> encontroRef = new AtomicReference<>();
    await()
        .atMost(ESPERA_CICLO)
        .pollInterval(Duration.ofMillis(400))
        .untilAsserted(() -> {
          EstadoFilaJson ea = a.estadoNaFila();
          EstadoFilaJson eb = b.estadoNaFila();
          assertThat(ea).isNotNull();
          assertThat(eb).isNotNull();
          assertThat(ea.situacao()).isEqualTo("PAREADO");
          assertThat(eb.situacao()).isEqualTo("PAREADO");
          assertThat(ea.encontroId()).isNotBlank().isEqualTo(eb.encontroId());
          encontroRef.set(ea.encontroId());
        });
    return Objects.requireNonNull(encontroRef.get());
  }

  private void entrarNaFilaPelaUi(Page page) {
    page.navigate(perfis.url("encontrar"));
    assertThat(
            page.getByRole(
                AriaRole.HEADING,
                new Page.GetByRoleOptions().setName("Encontrar alguém").setExact(true).setLevel(1)))
        .isVisible();
    page.getByRole(
            AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Entrar na fila").setExact(true))
        .click();
    assertThat(
            page.getByRole(
                AriaRole.HEADING,
                new Page.GetByRoleOptions().setName("Na fila").setExact(true).setLevel(1)))
        .isVisible();
  }

  private void assertNoEncontroCom(Page page, String apelidoDoPar) {
    assertThat(page)
        .hasURL(
            perfis.url("encontro"),
            new PageAssertions.HasURLOptions().setTimeout(ESPERA_CICLO.toMillis()));
    assertThat(
            page.getByRole(AriaRole.LISTITEM)
                .filter(
                    new com.microsoft.playwright.Locator.FilterOptions()
                        .setHasText(
                            Pattern.compile(
                                "^"
                                    + RegexDoNavegador.literal(apelidoDoPar)
                                    + "( · sem sinal)?$"))))
        .isVisible(new LocatorAssertions.IsVisibleOptions().setTimeout(ESPERA_CICLO.toMillis()));
  }

  private int consultarCapacidadePiloto(Agente admin) {
    APIResponse resp = admin.request().get(perfis.url("api/admin/piloto"));
    try {
      if (resp.status() != 200) {
        throw new IllegalStateException(
            "Falha ao ler GET /api/admin/piloto: HTTP " + resp.status());
      }
      DocumentContext json = JsonPath.parse(resp.text());
      return json.<Number>read("$.maximoSimultaneos").intValue();
    } finally {
      resp.dispose();
    }
  }

  private void definirCapacidadePiloto(Agente admin, int maximo) {
    APIResponse resp =
        admin
            .request()
            .put(
                perfis.url("api/admin/piloto/capacidade"),
                RequestOptions.create()
                    .setHeader("X-Duora", "1")
                    .setData(Map.of("maximo", maximo)));
    try {
      if (resp.status() != 204) {
        throw new IllegalStateException(
            "Falha ao atualizar capacidade do piloto: HTTP " + resp.status());
      }
    } finally {
      resp.dispose();
    }
  }

  private Map<String, Object> consultarMetricasHoje(Agente admin, String hoje) {
    APIResponse resp =
        admin.request().get(perfis.url("api/admin/metricas?de=" + hoje + "&ate=" + hoje));
    try {
      if (resp.status() != 200) {
        throw new IllegalStateException(
            "Falha ao ler GET /api/admin/metricas: HTTP " + resp.status());
      }
      DocumentContext json = JsonPath.parse(resp.text());
      return new LinkedHashMap<>(json.<Map<String, Object>>read("$.hoje.valores"));
    } finally {
      resp.dispose();
    }
  }
}
