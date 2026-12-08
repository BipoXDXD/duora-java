package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.perfil.UrlDaFoto;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.ConvitePrivado;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.CodigoWeb;
import bipotheking.net.duora.web.MesmaOrigem;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

/** A fila forma o par real; nenhuma operação desta API depende de reivindicar um cookie. */
@Import(EncontrosDeTeste.class)
class EncontroAutenticadoApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private FotosDeTeste fotosDeTeste;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private EntregaEspia espia;
  @Autowired private Encontros salas;
  @Autowired private AberturaDeEncontro abertura;
  @Autowired private Sessoes sessoes;
  @Autowired private AcessoAoEncontro acesso;
  @MockitoSpyBean private RepositorioDeEncontros encontrosRepo;

  @BeforeEach
  void preparar() {
    espia.esquecer();
    reset(encontrosRepo);
  }

  @Test
  void semSessaoRecebe401NoGet() throws Exception {
    mvc.perform(get("/api/encontro"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"pecas", "sinal", "pronto", "ajustar", "ajustar/recusar", "abertura", "sair"})
  void semSessaoRecebe401NasMutacoes(String acao) throws Exception {
    mvc.perform(post("/api/encontro/" + acao).header(MesmaOrigem.CABECALHO, "1"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
  }

  @Test
  void contaSemEncontroRecebe204SemCorpoNemEtag() throws Exception {
    consultar(conta("Ana"))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""))
        .andExpect(header().doesNotExist(HttpHeaders.ETAG))
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
  }

  @Test
  void parRecemPareadoEntraPelaContaSemReivindicarAssento() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = pares.parear(ana, bia);

    consultar(ana)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.encontroId").value(id))
        .andExpect(jsonPath("$.voce.assento").value("A"))
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    consultar(bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.voce.assento").value("B"))
        .andExpect(jsonPath("$.parceiro.nome").value("Ana"))
        .andExpect(jsonPath("$.fase").value("MONTANDO"))
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    consultar(ana).andExpect(status().isOk()).andExpect(jsonPath("$.parceiro.nome").value("Bia"));
    assertThat(salas.presente(id, ana.id())).isTrue();
    assertThat(salas.presente(id, bia.id())).isTrue();
  }

  @Test
  void etagRevalidaDepoisDaAutorizacao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    pares.parear(ana, bia);
    consultar(bia).andExpect(status().isOk());
    String etag = consultar(ana).andReturn().getResponse().getHeader(HttpHeaders.ETAG);

    assertThat(etag).isNotBlank();
    mvc.perform(get("/api/encontro").cookie(cookie(ana)).header(HttpHeaders.IF_NONE_MATCH, etag))
        .andExpect(status().isNotModified())
        .andExpect(content().string(""));
    mvc.perform(
            get("/api/encontro")
                .cookie(cookie(conta("Carla")))
                .header(HttpHeaders.IF_NONE_MATCH, etag))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "pecas|{\"peca\":\"telescopio\",\"lugar\":\"C1\",\"versaoEsperada\":0}",
        "sinal|{\"peca\":\"telescopio\",\"lugar\":\"C1\"}",
        "pronto|{\"pronto\":true,\"versao\":0}",
        "ajustar|{}",
        "ajustar/recusar|{}",
        "abertura|{}"
      })
  void terceiraContaNaoPodeAgirMesmoComCookieDoPar(String acao, String corpo) throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carla = conta("Carla");
    String id = pares.parear(ana, bia);
    Cookie assento = assentoLegado(id, ana);

    mvc.perform(get("/api/encontro").cookie(cookie(carla), assento))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));
    mvc.perform(
            post("/api/encontro/" + acao)
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo)
                .cookie(cookie(carla), assento))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FORA_DE_ENCONTRO"))
        .andExpect(content().string(not(containsString("Ana"))))
        .andExpect(content().string(not(containsString("Bia"))));
    assertThat(salas.salaAtivaDe(ana.id())).contains(id);
  }

  @Test
  void cookieAlheioNaoTrocaOAssentoDaConta() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = pares.parear(ana, bia);
    Cookie deBia = assentoLegado(id, bia);

    mvc.perform(get("/api/encontro").cookie(cookie(ana), deBia))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.voce.nome").value("Ana"))
        .andExpect(jsonPath("$.voce.assento").value("A"))
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "pecas", "sinal", "pronto", "ajustar", "ajustar/recusar", "abertura", "sair"})
  void cookieLegadoDeContaNaoContornaRevogacao(String acao) throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = pares.parear(ana, bia);
    Cookie legado = assentoLegado(id, ana);
    var antes = salas.salaAtivaDe(ana.id());
    String snapshot =
        jdbc.sql("select estado::text from encontro where id = :id")
            .param("id", java.util.UUID.fromString(id))
            .query(String.class)
            .single();
    sessoes.revogarTodas(ana.id());

    var pedido = acao.isEmpty() ? get("/api/sala") : post("/api/sala/" + acao);
    String corpo =
        switch (acao) {
          case "pecas" -> "{\"peca\":\"telescopio\",\"lugar\":\"C1\",\"versaoEsperada\":0}";
          case "sinal" -> "{\"peca\":\"telescopio\",\"lugar\":\"C1\"}";
          case "pronto" -> "{\"pronto\":true,\"versao\":0}";
          default -> "{}";
        };
    mvc.perform(
            pedido
                .cookie(legado)
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("SALA_INEXISTENTE"))
        .andExpect(content().string(not(containsString("Ana"))))
        .andExpect(content().string(not(containsString("Bia"))));
    consultar(ana).andExpect(status().isUnauthorized());
    assertThat(salas.salaAtivaDe(ana.id())).isEqualTo(antes);
    assertThat(
            jdbc.sql("select estado::text from encontro where id = :id")
                .param("id", java.util.UUID.fromString(id))
                .query(String.class)
                .single())
        .isEqualTo(snapshot);
  }

  @Test
  void parMovePecaPelaContaEPreservaConflitoDeVersao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    pares.parear(ana, bia);
    consultar(bia).andExpect(status().isOk());
    consultar(ana).andExpect(status().isOk());
    TrioDePecas pecas = pecasDoCenario(ana);
    agir(ana, "abertura", "{}").andExpect(status().isOk());
    agir(bia, "abertura", "{}").andExpect(status().isOk());
    long versao = salas.consultar(ana.id()).orElseThrow().versao();
    String pedido =
        "{\"peca\":\"" + pecas.centroA() + "\",\"lugar\":\"C1\",\"versaoEsperada\":" + versao + "}";

    agir(ana, "pecas", pedido)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pecas[?(@.peca == '" + pecas.centroA() + "')].lugar").value("C1"))
        .andExpect(jsonPath("$.versao").value(versao + 1));
    agir(ana, "pecas", pedido)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pecas[?(@.peca == '" + pecas.centroA() + "')].lugar").value("C1"))
        .andExpect(jsonPath("$.versao").value(versao + 1));
    String mudancaObsoleta =
        "{\"peca\":\"" + pecas.centroA() + "\",\"lugar\":\"C2\",\"versaoEsperada\":" + versao + "}";
    agir(ana, "pecas", mudancaObsoleta)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("VERSAO_OBSOLETA"));
    consultar(bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pecas[?(@.peca == '" + pecas.centroA() + "')].lugar").value("C1"))
        .andExpect(jsonPath("$.versao").value(versao + 1));
  }

  @Test
  void sairEncerraOsDoisERepetirPermanece204() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    pares.parear(ana, bia);

    agir(ana, "sair", "{}")
        .andExpect(status().isNoContent())
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    agir(ana, "sair", "{}").andExpect(status().isNoContent());
    consultar(bia).andExpect(status().isNoContent()).andExpect(content().string(""));
    assertThat(salas.salaAtivaDe(ana.id())).isEmpty();
    assertThat(salas.salaAtivaDe(bia.id())).isEmpty();
  }

  @Test
  void saidaDeTerceiroComCookieDoParNaoEncerraEncontro() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carla = conta("Carla");
    String id = pares.parear(ana, bia);
    Cookie assento = assentoLegado(id, ana);

    mvc.perform(
            post("/api/encontro/sair")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(carla), assento))
        .andExpect(status().isNoContent());

    assertThat(salas.salaAtivaDe(ana.id())).contains(id);
    consultar(ana).andExpect(status().isOk());
  }

  @Test
  void sessaoRevogadaDepoisDaAutenticacaoNaoEntraNoEncontro() {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = pares.parear(ana, bia);
    SessaoAtiva sessao =
        sessoes.validar(ana.cookie().split("=", 2)[1], OrigemDeTeste.LOCAL).orElseThrow();
    sessoes.revogarTodas(ana.id());

    assertThatThrownBy(() -> acesso.executar(sessao, () -> salas.consultar(ana.id())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoWeb.NAO_AUTENTICADO));
    assertThat(salas.presente(id, ana.id())).isFalse();
  }

  @Test
  void contaIndisponivelContinua403() throws Exception {
    ContaDeTeste suspensa = contas.criar(EstadoConta.SUSPENSA, NASCIMENTO);

    consultar(suspensa)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"));
  }

  @Test
  void falhaDoBancoNaoMudaOEstado() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    pares.parear(ana, bia);
    consultar(bia).andExpect(status().isOk());
    consultar(ana).andExpect(status().isOk());
    TrioDePecas pecas = pecasDoCenario(ana);
    agir(ana, "abertura", "{}").andExpect(status().isOk());
    agir(bia, "abertura", "{}").andExpect(status().isOk());
    agir(
            ana,
            "pecas",
            "{\"peca\":\"" + pecas.centroA() + "\",\"lugar\":\"C1\",\"versaoEsperada\":0}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.versao").value(1));
    agir(
            bia,
            "pecas",
            "{\"peca\":\"" + pecas.centroB() + "\",\"lugar\":\"C2\",\"versaoEsperada\":1}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.versao").value(2));
    String antes =
        consultar(ana)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    doThrow(new TransientDataAccessResourceException("banco indisponível"))
        .when(encontrosRepo)
        .salvar(anyString(), anyLong(), any());
    try {
      agir(
              ana,
              "pecas",
              "{\"peca\":\"" + pecas.lateralA() + "\",\"lugar\":\"L1\",\"versaoEsperada\":2}")
          .andExpect(status().isServiceUnavailable())
          .andExpect(jsonPath("$.codigo").value("INDISPONIVEL"));
    } finally {
      reset(encontrosRepo);
    }

    String depois =
        consultar(ana)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    assertThat(depois).isEqualTo(antes);
    consultar(bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.versao").value(2))
        .andExpect(jsonPath("$.pecas[?(@.peca == '" + pecas.centroA() + "')].lugar").value("C1"))
        .andExpect(jsonPath("$.pecas[?(@.peca == '" + pecas.centroB() + "')].lugar").value("C2"));
  }

  @Test
  void conflitoDePersistenciaEmPrivadoComEntradaTardiaDevolveVisaoRecarregada() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    Encontros.Privada criada = salas.criarPrivada(ana.id(), Apelido.de("Ana"), Terraco.CENARIO);
    consultar(ana).andExpect(status().isOk());
    relogio.avancar(Duration.ofMinutes(25));
    salas.entrarPrivado(criada.convite().valor(), bia.id(), Apelido.de("Bia"));
    consultar(bia).andExpect(status().isOk());
    relogio.avancar(Duration.ofMinutes(10));
    agir(ana, "abertura", "{}").andExpect(status().isOk());
    agir(bia, "abertura", "{}").andExpect(status().isOk());

    doThrow(new ConflitoDePersistencia()).when(encontrosRepo).salvar(anyString(), anyLong(), any());
    try {
      agir(ana, "pecas", "{\"peca\":\"telescopio\",\"lugar\":\"C1\",\"versaoEsperada\":0}")
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.codigo").value("VERSAO_OBSOLETA"))
          .andExpect(jsonPath("$.visao.encontroId").value(criada.id()))
          .andExpect(jsonPath("$.visao.versao").value(0));
    } finally {
      reset(encontrosRepo);
    }
  }

  @Test
  void parComFotoAprovadaExibeUrlBorradaEParSemFotoOmite() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carla = conta("Carla");
    FotoId fotoAna = fotosDeTeste.enviarAprovada(ana.id());
    pares.parear(ana, bia);

    String urlBorrada = UrlDaFoto.de(fotoAna, Variante.BORRADA);
    consultar(bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.parceiro.fotoBorradaUrl").value(urlBorrada));
    consultar(ana)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.parceiro.fotoBorradaUrl").doesNotExist());

    mvc.perform(get(urlBorrada).cookie(cookie(bia))).andExpect(status().isOk());
    mvc.perform(get(UrlDaFoto.de(fotoAna, Variante.NITIDA)).cookie(cookie(bia)))
        .andExpect(status().isNotFound());

    mvc.perform(get(urlBorrada).cookie(cookie(carla))).andExpect(status().isNotFound());
    mvc.perform(get("/api/perfis/{id}", ana.id().valor()).cookie(cookie(carla)))
        .andExpect(status().isNotFound());
  }

  @Test
  void parEncerradoVeBorradaAteVinteEQuatroHorasESomeDepois() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carla = conta("Carla");
    FotoId fotoAna = fotosDeTeste.enviarAprovada(ana.id());
    pares.parear(ana, bia);
    consultar(ana).andExpect(status().isOk());
    consultar(bia).andExpect(status().isOk());
    agir(bia, "sair", "{}").andExpect(status().isNoContent());

    String urlBorrada = UrlDaFoto.de(fotoAna, Variante.BORRADA);
    String urlPerfil = "/api/perfis/" + ana.id().valor();

    relogio.avancar(Duration.ofHours(24));
    mvc.perform(get(urlBorrada).cookie(cookie(bia))).andExpect(status().isOk());
    mvc.perform(get(urlPerfil).cookie(cookie(bia)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.foto").value(urlBorrada));
    mvc.perform(get(UrlDaFoto.de(fotoAna, Variante.NITIDA)).cookie(cookie(bia)))
        .andExpect(status().isNotFound());
    mvc.perform(get(urlBorrada).cookie(cookie(carla))).andExpect(status().isNotFound());
    mvc.perform(get(urlPerfil).cookie(cookie(carla))).andExpect(status().isNotFound());

    relogio.avancar(Duration.ofSeconds(1));
    mvc.perform(get(urlBorrada).cookie(cookie(bia))).andExpect(status().isNotFound());
    mvc.perform(get(urlPerfil).cookie(cookie(bia))).andExpect(status().isNotFound());
  }

  @Test
  void privadoPreservaFotoBorradaParaOParBloqueandoEstranho() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste estranho = conta("Estranho");
    FotoId fotoAna = fotosDeTeste.enviarAprovada(ana.id());
    FotoId fotoBia = fotosDeTeste.enviarAprovada(bia.id());

    ConvitePrivado convite = abertura.abrirPrivado(ana.id(), Terraco.ID);
    mvc.perform(get(UrlDaFoto.borrada(fotoAna)).cookie(cookie(estranho)))
        .andExpect(status().isNotFound());

    abertura.entrarPrivado(convite.convite(), bia.id());

    consultar(bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.parceiro.fotoBorradaUrl").value(UrlDaFoto.borrada(fotoAna)));
    consultar(ana)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.parceiro.fotoBorradaUrl").value(UrlDaFoto.borrada(fotoBia)));
    mvc.perform(get(UrlDaFoto.borrada(fotoAna)).cookie(cookie(bia))).andExpect(status().isOk());
    mvc.perform(get(UrlDaFoto.de(fotoAna, Variante.NITIDA)).cookie(cookie(bia)))
        .andExpect(status().isNotFound());
    mvc.perform(get(UrlDaFoto.borrada(fotoAna)).cookie(cookie(estranho)))
        .andExpect(status().isNotFound());
  }

  private record TrioDePecas(String centroA, String centroB, String lateralA) {}

  private TrioDePecas pecasDoCenario(ContaDeTeste conta) {
    String cenario = salas.consultar(conta.id()).orElseThrow().cenario();
    return "praia".equals(cenario)
        ? new TrioDePecas("cadeira", "fogueira", "guarda-sol")
        : new TrioDePecas("telescopio", "banco", "manta");
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, NASCIMENTO);
  }

  private ResultActions consultar(ContaDeTeste conta) throws Exception {
    return mvc.perform(get("/api/encontro").cookie(cookie(conta)));
  }

  private ResultActions agir(ContaDeTeste conta, String acao, String corpo) throws Exception {
    return mvc.perform(
        post("/api/encontro/" + acao)
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(corpo));
  }

  private Cookie assentoLegado(String id, ContaDeTeste conta) throws Exception {
    String valor =
        mvc.perform(
                post("/api/encontros/{id}/assento", id)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(conta)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getHeader(HttpHeaders.SET_COOKIE);
    String token = valor.split(";", 2)[0].split("=", 2)[1];
    return new Cookie("duora_assento", token);
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
