package bipotheking.net.duora.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.chat.dominio.RepositorioDeImagensDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeMensagensDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.LimitesDeContaNova;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.encontro.ConsultaDeEncontros;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.nucleo.Origem;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.ConfigDeImagens;
import bipotheking.net.duora.web.LimiteDeTaxa;
import bipotheking.net.duora.web.MesmaOrigem;
import bipotheking.net.duora.web.ModeracaoDeImagem;
import bipotheking.net.duora.web.ProcessadorDeImagem;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class ImagensDoEncontroApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);
  private static final byte[] RETRATO = FotosDeTeste.fixture(FotosDeTeste.RETRATO);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private EntregaEspia espia;
  @Autowired private JsonMapper json;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private ConfigDeImagens configDeImagens;
  @Autowired private ImagensDoEncontro imagensDoEncontro;
  @Autowired private RepositorioDeImagensDoEncontro repoImagens;
  @Autowired private RepositorioDeMensagensDoEncontro repoMensagens;
  @Autowired private ConsultaDeEncontros consultaDeEncontros;
  @Autowired private LimiteDeTaxa limiteDeTaxa;
  @Autowired private LimitesDeContaNova limitesDeContaNova;
  @Autowired private ProcessadorDeImagem processador;
  @Autowired private CanalDeEventos canalDeEventos;
  @Autowired private GeradorDeIds geradorDeIds;
  @Autowired private Clock relogioSistema;
  @Autowired private Sessoes sessoes;
  @Autowired private PlatformTransactionManager transacoes;

  private final List<UUID> imagensCriadas = new ArrayList<>();

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @AfterEach
  void limparImagens() {
    for (UUID id : imagensCriadas) {
      armazem.apagar("encontro", id);
    }
    imagensCriadas.clear();
  }

  @Test
  void semOsDoisAceitaremRecebe409() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    enviarImagem(ana, retratoFile())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("IMAGENS_DESLIGADAS"));

    consentir(ana, true)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.imagens.voce").value(true))
        .andExpect(jsonPath("$.imagens.parceiro").value(false))
        .andExpect(jsonPath("$.imagens.habilitadas").value(false));

    enviarImagem(ana, retratoFile())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("IMAGENS_DESLIGADAS"));
  }

  @Test
  void osDoisAceitamEAImagemChegaComoMensagem() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    consentir(ana, true).andExpect(status().isOk());
    consentir(bia, true)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.imagens.voce").value(true))
        .andExpect(jsonPath("$.imagens.parceiro").value(true))
        .andExpect(jsonPath("$.imagens.habilitadas").value(true));

    assertThat(
            eventos(ana.id(), "encontro.estado")
                .getLast()
                .get("imagens")
                .get("habilitadas")
                .asBoolean())
        .isTrue();

    MvcResult resultado =
        enviarImagem(ana, retratoFile())
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.tipo").value("IMAGEM"))
            .andExpect(jsonPath("$.minha").value(true))
            .andExpect(jsonPath("$.imagem.largura").value(800))
            .andExpect(jsonPath("$.imagem.altura").value(1200))
            .andReturn();
    JsonNode criada = json.readTree(resultado.getResponse().getContentAsString());
    UUID imagemId = UUID.fromString(criada.get("imagem").get("id").asString());
    imagensCriadas.add(imagemId);

    assertThat(criada.get("imagem").get("urlBorrada").asString())
        .isEqualTo("/api/encontro/imagens/" + imagemId + "/borrada");
    assertThat(criada.get("imagem").get("urlNitida").asString())
        .isEqualTo("/api/encontro/imagens/" + imagemId + "/nitida");

    List<JsonNode> mensagensAna = eventos(ana.id(), "chat.encontro.mensagem");
    List<JsonNode> mensagensBia = eventos(bia.id(), "chat.encontro.mensagem");
    assertThat(mensagensAna).hasSize(1);
    assertThat(mensagensBia).hasSize(1);
    assertThat(mensagensAna.getFirst().get("minha").asBoolean()).isTrue();
    assertThat(mensagensBia.getFirst().get("minha").asBoolean()).isFalse();
    assertThat(mensagensBia.getFirst().get("tipo").asString()).isEqualTo("IMAGEM");
    assertThat(mensagensBia.getFirst().get("imagem").get("id").asString())
        .isEqualTo(imagemId.toString());

    mvc.perform(get("/api/encontro/mensagens").param("depois", "0").cookie(cookie(bia)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mensagens[0].tipo").value("IMAGEM"))
        .andExpect(jsonPath("$.mensagens[0].minha").value(false))
        .andExpect(jsonPath("$.mensagens[0].imagem.id").value(imagemId.toString()));
  }

  @Test
  void qualquerUmDesligaNaHora() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    espia.esquecer();

    consentir(bia, false)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.imagens.voce").value(false))
        .andExpect(jsonPath("$.imagens.parceiro").value(true))
        .andExpect(jsonPath("$.imagens.habilitadas").value(false));

    assertThat(
            eventos(ana.id(), "encontro.estado")
                .getLast()
                .get("imagens")
                .get("habilitadas")
                .asBoolean())
        .isFalse();

    enviarImagem(ana, retratoFile())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("IMAGENS_DESLIGADAS"));
  }

  @Test
  void jpegComGpsSaiSemMetadados() throws Exception {
    assertThat(new String(RETRATO, StandardCharsets.US_ASCII)).contains("Exif");
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);

    UUID imagemId = enviarERetornarId(ana);
    byte[] nitida =
        armazem.ler("encontro", imagemId, Variante.NITIDA).orElseThrow().getContentAsByteArray();
    byte[] borrada =
        armazem.ler("encontro", imagemId, Variante.BORRADA).orElseThrow().getContentAsByteArray();

    for (byte[] bytes : List.of(nitida, borrada)) {
      String ascii = new String(bytes, StandardCharsets.US_ASCII);
      assertThat(ascii).doesNotContain("Exif").doesNotContain("GPS");
    }
    Path arquivoNitida =
        armazem.ler("encontro", imagemId, Variante.NITIDA).orElseThrow().getFile().toPath();
    Process vips =
        new ProcessBuilder(configDeImagens.vipsheader(), "-a", arquivoNitida.toString()).start();
    String cabecalhos = new String(vips.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertThat(vips.waitFor()).isZero();
    assertThat(cabecalhos)
        .doesNotContain("exif-data")
        .doesNotContain("gps")
        .doesNotContain("xmp-data");
  }

  @Test
  void htmlComoPngRecebe415ENadaNoDisco() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    long antesDisco = contarArquivosEncontro();

    MockMultipartFile htmlComoPng =
        new MockMultipartFile(
            "imagem",
            "falso.png",
            "image/png",
            "<html><body>nao eh imagem</body></html>".getBytes(StandardCharsets.UTF_8));

    enviarImagem(ana, htmlComoPng)
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(jsonPath("$.codigo").value("FORMATO_NAO_SUPORTADO"));

    assertThat(contarImagensNoBanco(encontroId)).isZero();
    assertThat(contarArquivosEncontro()).isEqualTo(antesDisco);
  }

  @Test
  void cincoMbMaisUmByteRecebe413() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);

    byte[] grande = new byte[5_242_881];
    grande[0] = (byte) 0xFF;
    grande[1] = (byte) 0xD8;
    grande[2] = (byte) 0xFF;
    MockMultipartFile arquivo = new MockMultipartFile("imagem", "grande.jpg", "image/jpeg", grande);

    enviarImagem(ana, arquivo)
        .andExpect(status().isContentTooLarge())
        .andExpect(jsonPath("$.codigo").value("IMAGEM_GRANDE_DEMAIS"));
    assertThat(contarImagensNoBanco(encontroId)).isZero();
  }

  @Test
  void sextaImagemEm10MinRecebe429() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);

    for (int i = 0; i < 5; i++) {
      enviarERetornarId(ana);
    }

    enviarImagem(ana, retratoFile())
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_TAXA"));

    relogio.avancar(Duration.ofMinutes(10).plusSeconds(1));
    enviarERetornarId(ana);
  }

  @Test
  void terceiroRecebe404() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    ContaDeTeste davi = conta("Davi");
    entrarNoEncontro(ana, bia);
    entrarNoEncontro(carol, davi);
    habilitarImagens(ana, bia);

    UUID imagemId = enviarERetornarId(ana);

    mvc.perform(get("/api/encontro/imagens/" + imagemId + "/borrada").cookie(cookie(carol)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("IMAGEM_INEXISTENTE"));
    mvc.perform(get("/api/encontro/imagens/" + imagemId + "/nitida").cookie(cookie(carol)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("IMAGEM_INEXISTENTE"));
  }

  @Test
  void depoisDoFimRecebe404() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    UUID imagemId = enviarERetornarId(ana);

    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(ana)))
        .andExpect(status().isNoContent());

    mvc.perform(get("/api/encontro/imagens/" + imagemId + "/borrada").cookie(cookie(bia)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("IMAGEM_INEXISTENTE"));
    mvc.perform(get("/api/encontro/imagens/" + imagemId + "/nitida").cookie(cookie(bia)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("IMAGEM_INEXISTENTE"));
  }

  @Test
  void cabecalhosDaImagem() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    UUID imagemId = enviarERetornarId(ana);

    for (String variante : List.of("borrada", "nitida")) {
      MockHttpServletResponse resp =
          mvc.perform(get("/api/encontro/imagens/" + imagemId + "/" + variante).cookie(cookie(bia)))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse();
      assertThat(resp.getContentType()).isEqualTo("image/webp");
      assertThat(resp.getHeaders(HttpHeaders.CACHE_CONTROL)).containsExactly("private, no-store");
      assertThat(resp.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
      assertThat(resp.getHeader(HttpHeaders.CONTENT_DISPOSITION)).isEqualTo("inline");
    }
  }

  @Test
  void falhaNoCommitApagaOsArquivos() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    long antesDisco = contarArquivosEncontro();
    SessaoAtiva sessaoAna =
        sessoes.validar(valorCookie(ana), new Origem("127.0.0.1", 0)).orElseThrow();

    jdbc.sql(
            """
            create function falhar_no_commit_img() returns trigger language plpgsql as
            'begin raise exception ''falha simulada no commit de imagem''; end'
            """)
        .update();
    jdbc.sql(
            """
            create constraint trigger falha_no_commit_img after insert on imagem_encontro
            deferrable initially deferred for each row execute function falhar_no_commit_img()
            """)
        .update();
    try {
      assertThatThrownBy(() -> imagensDoEncontro.enviar(sessaoAna, RETRATO))
          .isNotInstanceOf(ErroDeNegocio.class);
    } finally {
      jdbc.sql("drop trigger falha_no_commit_img on imagem_encontro").update();
      jdbc.sql("drop function falhar_no_commit_img()").update();
    }

    assertThat(contarImagensNoBanco(encontroId)).isZero();
    assertThat(contarArquivosEncontro()).isEqualTo(antesDisco);
  }

  @Test
  void contaNovaNaDecimaPrimeiraImagemDoDiaRecebe429() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);

    LocalDate hoje = LocalDate.ofInstant(relogio.instant(), ZoneId.of("America/Sao_Paulo"));
    jdbc.sql(
            """
            insert into uso_conta_nova (conta_id, dia, tipo, usados)
            values (:conta, :dia, 'IMAGEM', 9)
            """)
        .param("conta", ana.id().valor())
        .param("dia", hoje)
        .update();

    enviarERetornarId(ana);

    enviarImagem(ana, retratoFile())
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_CONTA_NOVA"));
  }

  @Test
  void moderacaoSinalizadaRecusaCom422ENadaGrava() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    long antesDisco = contarArquivosEncontro();
    SessaoAtiva sessaoAna =
        sessoes.validar(valorCookie(ana), new Origem("127.0.0.1", 0)).orElseThrow();
    ImagensDoEncontro comBloqueio =
        new ImagensDoEncontro(
            repoImagens,
            repoMensagens,
            consultaDeEncontros,
            sessoes,
            limiteDeTaxa,
            limitesDeContaNova,
            processador,
            _ -> ModeracaoDeImagem.Veredito.SINALIZADA,
            armazem,
            canalDeEventos,
            geradorDeIds,
            relogioSistema,
            new TransactionTemplate(transacoes));

    assertThatThrownBy(() -> comBloqueio.enviar(sessaoAna, RETRATO))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoChat.IMAGEM_RECUSADA));
    assertThat(contarImagensNoBanco(encontroId)).isZero();
    assertThat(contarArquivosEncontro()).isEqualTo(antesDisco);
  }

  @Test
  void imagemOcultaSomeSoParaQuemOcultou() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    UUID imagemId = enviarERetornarId(ana);

    imagensDoEncontro.ocultarPara(imagemId, bia.id());

    mvc.perform(get("/api/encontro/imagens/" + imagemId + "/borrada").cookie(cookie(bia)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("IMAGEM_INEXISTENTE"));
    mvc.perform(get("/api/encontro/mensagens").param("depois", "0").cookie(cookie(bia)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mensagens").isEmpty());

    mvc.perform(get("/api/encontro/imagens/" + imagemId + "/borrada").cookie(cookie(ana)))
        .andExpect(status().isOk());
    mvc.perform(get("/api/encontro/mensagens").param("depois", "0").cookie(cookie(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mensagens.length()").value(1));
  }

  @Test
  void expiracaoDuranteProcessamentoDevolve409SemDeadlockENadaGrava() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    long antesDisco = contarArquivosEncontro();
    SessaoAtiva sessaoAna =
        sessoes.validar(valorCookie(ana), new Origem("127.0.0.1", 0)).orElseThrow();
    ProcessadorDeImagem expirandoDuranteProcessamento =
        entrada -> {
          var processada = processador.processar(entrada);
          relogio.avancar(Duration.ofMinutes(31));
          return processada;
        };
    ImagensDoEncontro comExpiracao =
        new ImagensDoEncontro(
            repoImagens,
            repoMensagens,
            consultaDeEncontros,
            sessoes,
            limiteDeTaxa,
            limitesDeContaNova,
            expirandoDuranteProcessamento,
            _ -> ModeracaoDeImagem.Veredito.LIBERADA,
            armazem,
            canalDeEventos,
            geradorDeIds,
            relogioSistema,
            new TransactionTemplate(transacoes));

    long inicio = System.nanoTime();
    assertThatThrownBy(() -> comExpiracao.enviar(sessaoAna, RETRATO))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoChat.ENCONTRO_SEM_CHAT));
    assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(5));
    assertThat(contarImagensNoBanco(encontroId)).isZero();
    assertThat(contarArquivosEncontro()).isEqualTo(antesDisco);
    assertThat(
            jdbc.sql("select motivo from encontro where id = :id")
                .param("id", UUID.fromString(encontroId))
                .query(String.class)
                .single())
        .isEqualTo("TEMPO_ESGOTADO");
  }

  @Test
  void planosDeConsultaUsamIndices() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    UUID imagemId = enviarERetornarId(ana);

    TransactionTemplate tx = new TransactionTemplate(transacoes);
    tx.executeWithoutResult(status -> {
      jdbc.sql("set local enable_seqscan = off").update();
      TabelaDeEncontrosCheia.preparar(jdbc, status);
      List<String> planoOculta =
          jdbc.sql(
                  """
                  explain (format text)
                  select imagem_id from imagem_oculta
                  where conta_id = :conta and imagem_id = :imagem
                  """)
              .param("conta", ana.id().valor())
              .param("imagem", imagemId)
              .query(String.class)
              .list();
      List<String> planoRetencao =
          jdbc.sql(
                  """
                  explain (format text)
                  select i.id from imagem_encontro i
                  join encontro e on e.id = i.encontro_id
                  where e.encerrado_em is not null and e.encerrado_em < :limite
                  order by i.id
                  limit 1000
                  """)
              .param("limite", relogio.instant().atOffset(java.time.ZoneOffset.UTC))
              .query(String.class)
              .list();
      assertThat(String.join("\n", planoOculta)).contains("Index");
      assertThat(String.join("\n", planoRetencao)).contains("encontro_encerrado_em");
    });
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, NASCIMENTO);
  }

  private String entrarNoEncontro(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String id = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    return id;
  }

  private void habilitarImagens(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    consentir(ana, true).andExpect(status().isOk());
    consentir(bia, true).andExpect(status().isOk());
  }

  private ResultActions consentir(ContaDeTeste conta, boolean aceito) throws Exception {
    return mvc.perform(
        post("/api/encontro/imagens/consentimento")
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"aceito\":" + aceito + "}"));
  }

  private ResultActions enviarImagem(ContaDeTeste conta, MockMultipartFile arquivo)
      throws Exception {
    return mvc.perform(
        multipart("/api/encontro/imagens")
            .file(arquivo)
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta)));
  }

  private UUID enviarERetornarId(ContaDeTeste conta) throws Exception {
    MvcResult res = enviarImagem(conta, retratoFile()).andExpect(status().isCreated()).andReturn();
    UUID id =
        UUID.fromString(
            json.readTree(res.getResponse().getContentAsString())
                .get("imagem")
                .get("id")
                .asString());
    imagensCriadas.add(id);
    return id;
  }

  private MockMultipartFile retratoFile() {
    return new MockMultipartFile("imagem", "retrato.jpg", "image/jpeg", RETRATO);
  }

  private long contarImagensNoBanco(String encontroId) {
    return jdbc.sql("select count(*) from imagem_encontro where encontro_id = :id")
        .param("id", UUID.fromString(encontroId))
        .query(Long.class)
        .single();
  }

  private long contarArquivosEncontro() throws Exception {
    Path pasta = configDeImagens.dir().resolve("encontro");
    if (!Files.isDirectory(pasta)) {
      return 0;
    }
    try (var arquivos = Files.walk(pasta)) {
      return arquivos.filter(Files::isRegularFile).count();
    }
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

  private static String valorCookie(ContaDeTeste conta) {
    return conta.cookie().split("=", 2)[1];
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
