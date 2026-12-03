package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class EncontroAoExcluirContaTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private EntregaEspia espia;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private JsonMapper json;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void excluirNoMeioDoEncontroEncerraEApagaOProprioConteudo() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());

    enviarMensagem(ana, "excl-ana-1", "msg da ana");
    enviarMensagem(bia, "excl-bia-1", "msg da bia");
    consentirImagens(ana);
    consentirImagens(bia);
    UUID imgAna = enviarImagem(ana);
    UUID imgBia = enviarImagem(bia);
    try {
      espia.esquecer();
      exclusao.excluir(ana.id(), true);

      // Encontro encerrado; Bia vê apenas TERMINOU com decisao=false.
      List<JsonNode> evBia = eventos(bia.id(), "encontro.encerrado");
      assertThat(evBia).hasSize(1);
      assertThat(evBia.getFirst().get("motivo").asString()).isEqualTo("TERMINOU");
      assertThat(evBia.getFirst().get("decisao").asBoolean()).isFalse();

      assertThat(
              jdbc.sql("select count(*) from mensagem_encontro where autor = :autor")
                  .param("autor", ana.id().valor())
                  .query(Long.class)
                  .single())
          .isZero();
      assertThat(
              jdbc.sql("select count(*) from imagem_encontro where autor = :autor")
                  .param("autor", ana.id().valor())
                  .query(Long.class)
                  .single())
          .isZero();
      assertThat(armazem.ler("encontro", imgAna, Variante.BORRADA)).isEmpty();
      assertThat(armazem.ler("encontro", imgAna, Variante.NITIDA)).isEmpty();

      // Conteúdo de Bia no encontro continua íntegro até a política de retenção de 30d.
      assertThat(
              jdbc.sql("select count(*) from mensagem_encontro where autor = :autor")
                  .param("autor", bia.id().valor())
                  .query(Long.class)
                  .single())
          .isEqualTo(2L);
      assertThat(armazem.ler("encontro", imgBia, Variante.BORRADA)).isPresent();
      assertThat(
              jdbc.sql("select id from encontro where id = :id and encerrado_em is not null")
                  .param("id", UUID.fromString(encontroId))
                  .query(UUID.class)
                  .list())
          .hasSize(1);
    } finally {
      armazem.apagar("encontro", imgAna);
      armazem.apagar("encontro", imgBia);
    }
  }

  private void enviarMensagem(ContaDeTeste conta, String chave, String texto) throws Exception {
    mvc.perform(
            post("/api/encontro/mensagens")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", chave)
                .cookie(cookie(conta))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("texto", texto))))
        .andExpect(status().isCreated());
  }

  private void consentirImagens(ContaDeTeste conta) throws Exception {
    mvc.perform(
            post("/api/encontro/imagens/consentimento")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(conta))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isOk());
  }

  private UUID enviarImagem(ContaDeTeste conta) throws Exception {
    MockMultipartFile arquivo =
        new MockMultipartFile(
            "imagem", "retrato.jpg", "image/jpeg", FotosDeTeste.fixture(FotosDeTeste.RETRATO));
    MvcResult res =
        mvc.perform(
                multipart("/api/encontro/imagens")
                    .file(arquivo)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(conta)))
            .andExpect(status().isCreated())
            .andReturn();
    return UUID.fromString(
        json.readTree(res.getResponse().getContentAsString()).get("imagem").get("id").asString());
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

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
