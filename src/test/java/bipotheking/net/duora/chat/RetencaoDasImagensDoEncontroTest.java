package bipotheking.net.duora.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class RetencaoDasImagensDoEncontroTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);
  private static final byte[] RETRATO = FotosDeTeste.fixture(FotosDeTeste.RETRATO);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private EntregaEspia espia;
  @Autowired private List<PoliticaDeRetencao> politicas;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private JsonMapper json;

  private final List<UUID> criadas = new ArrayList<>();

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @AfterEach
  void apagarArquivosCriados() {
    criadas.forEach(id -> armazem.apagar("encontro", id));
    criadas.clear();
  }

  @Test
  void trintaDiasEUmSegundoLinhasEArquivosSomem() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = iniciarComImagens(ana, bia);
    UUID imagemId = enviarImagem(ana);
    sair(ana);

    relogio.avancar(Duration.ofDays(30).plusSeconds(1));

    PoliticaDeRetencao politica = politica();
    assertThat(politica.nome()).isEqualTo("imagens-do-encontro");
    assertThat(politica.prazo()).isEqualTo(Duration.parse("P30D"));
    assertThat(politica.tamanho()).isOne();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isOne();
    assertThat(politica.tamanho()).isZero();
    assertThat(contarImagens(encontroId)).isZero();
    assertThat(contarMensagens(encontroId)).isZero();
    assertThat(armazem.ler("encontro", imagemId, Variante.NITIDA)).isEmpty();
    assertThat(armazem.ler("encontro", imagemId, Variante.BORRADA)).isEmpty();
  }

  @Test
  void vinteENoveDiasEVinteETresHorasFica() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = iniciarComImagens(ana, bia);
    UUID imagemId = enviarImagem(ana);
    sair(ana);

    relogio.avancar(Duration.ofDays(29).plusHours(23));

    PoliticaDeRetencao politica = politica();
    assertThat(politica.tamanho()).isZero();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(contarImagens(encontroId)).isOne();
    assertThat(armazem.ler("encontro", imagemId, Variante.NITIDA)).isPresent();
    assertThat(armazem.ler("encontro", imagemId, Variante.BORRADA)).isPresent();
  }

  @Test
  void encontroAbertoFica() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = iniciarComImagens(ana, bia);
    UUID imagemId = enviarImagem(ana);

    relogio.avancar(Duration.ofDays(60));

    PoliticaDeRetencao politica = politica();
    assertThat(politica.tamanho()).isZero();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(contarImagens(encontroId)).isOne();
    assertThat(armazem.ler("encontro", imagemId, Variante.NITIDA)).isPresent();
  }

  @Test
  void milDuzentasImagensSaemEmLotes() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = iniciarComImagens(ana, bia);
    sair(ana);

    jdbc.sql(
            """
            insert into imagem_encontro
                (id, encontro_id, autor, largura, altura, criada_em, versao)
            select
                gen_random_uuid(), :encontro, :autor, 800, 1200, :agora, 0
            from generate_series(1, 1200)
            """)
        .param("encontro", UUID.fromString(encontroId))
        .param("autor", ana.id().valor())
        .param("agora", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();

    relogio.avancar(Duration.ofDays(31));

    PoliticaDeRetencao politica = politica();
    assertThat(politica.tamanho()).isEqualTo(1200L);
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isEqualTo(1200);
    assertThat(politica.tamanho()).isZero();
    assertThat(contarImagens(encontroId)).isZero();
  }

  private PoliticaDeRetencao politica() {
    return politicas.stream()
        .filter(p -> p.nome().equals("imagens-do-encontro"))
        .findFirst()
        .orElseThrow();
  }

  private String iniciarComImagens(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String id = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    consentir(ana);
    consentir(bia);
    return id;
  }

  private void consentir(ContaDeTeste conta) throws Exception {
    mvc.perform(
            post("/api/encontro/imagens/consentimento")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(conta))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isOk());
  }

  private UUID enviarImagem(ContaDeTeste conta) throws Exception {
    MockMultipartFile arquivo = new MockMultipartFile("imagem", "foto.jpg", "image/jpeg", RETRATO);
    MvcResult res =
        mvc.perform(
                multipart("/api/encontro/imagens")
                    .file(arquivo)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(conta)))
            .andExpect(status().isCreated())
            .andReturn();
    UUID id =
        UUID.fromString(
            json.readTree(res.getResponse().getContentAsString())
                .get("imagem")
                .get("id")
                .asString());
    criadas.add(id);
    return id;
  }

  private void sair(ContaDeTeste conta) throws Exception {
    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(conta)))
        .andExpect(status().isNoContent());
  }

  private long contarImagens(String encontroId) {
    return jdbc.sql("select count(*) from imagem_encontro where encontro_id = :id")
        .param("id", UUID.fromString(encontroId))
        .query(Long.class)
        .single();
  }

  private long contarMensagens(String encontroId) {
    return jdbc.sql("select count(*) from mensagem_encontro where encontro_id = :id")
        .param("id", UUID.fromString(encontroId))
        .query(Long.class)
        .single();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
