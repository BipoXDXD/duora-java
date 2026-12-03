package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.perfil.UrlDaFoto;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class BloqueioApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private FotosDeTeste fotos;
  @Autowired private VetosDePar vetos;
  @Autowired private Bloqueios bloqueios;
  @Autowired private EntregaEspia espia;
  @Autowired private JsonMapper json;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void bloquearEncerraEVetaEOBloqueadoVeTerminou() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    bloquear(ana, encontroId).andExpect(status().isNoContent());

    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.BLOQUEIO);
    assertThat(
            jdbc.sql("select motivo from encontro where id = :id")
                .param("id", java.util.UUID.fromString(encontroId))
                .query(String.class)
                .single())
        .isEqualTo("BLOQUEIO");

    List<JsonNode> evAna = eventos(ana.id(), "encontro.encerrado");
    List<JsonNode> evBia = eventos(bia.id(), "encontro.encerrado");
    assertThat(evAna).hasSize(1);
    assertThat(evAna.getFirst().get("motivo").asString()).isEqualTo("BLOQUEIO");
    assertThat(evAna.getFirst().get("decisao").asBoolean()).isFalse();
    assertThat(evBia).hasSize(1);
    assertThat(evBia.getFirst().get("motivo").asString()).isEqualTo("TERMINOU");
    assertThat(evBia.getFirst().get("decisao").asBoolean()).isTrue();
  }

  @Test
  void bloqueioValeNosDoisSentidos() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);

    bloquear(ana, encontroId).andExpect(status().isNoContent());

    assertThat(bloqueios.bloqueado(ana.id(), bia.id())).isTrue();
    assertThat(bloqueios.bloqueado(bia.id(), ana.id())).isTrue();
  }

  @Test
  void bloquearDuasVezesE204() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);

    bloquear(ana, encontroId).andExpect(status().isNoContent());
    bloquear(ana, encontroId).andExpect(status().isNoContent());
  }

  @Test
  void bloqueadoNaoVeAFoto() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    var fotoDaAna = fotos.enviarAprovada(ana.id());
    var fotoDeBia = fotos.enviarAprovada(bia.id());
    String encontroId = entrarNoEncontro(ana, bia);

    mvc.perform(get(UrlDaFoto.de(fotoDeBia, Variante.BORRADA)).cookie(cookie(ana)))
        .andExpect(status().isOk());
    mvc.perform(get(UrlDaFoto.de(fotoDaAna, Variante.BORRADA)).cookie(cookie(bia)))
        .andExpect(status().isOk());

    bloquear(ana, encontroId).andExpect(status().isNoContent());

    mvc.perform(get(UrlDaFoto.de(fotoDeBia, Variante.BORRADA)).cookie(cookie(ana)))
        .andExpect(status().isNotFound());
    mvc.perform(get(UrlDaFoto.de(fotoDaAna, Variante.BORRADA)).cookie(cookie(bia)))
        .andExpect(status().isNotFound());
  }

  @Test
  void contextoDeOutroParRecebe404EContextoInvalidoRecebe400() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    String encontroId = entrarNoEncontro(ana, bia);

    bloquear(carol, encontroId)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONTEXTO_INEXISTENTE"));

    String corpoTipoInvalido =
        json.writeValueAsString(
            java.util.Map.of(
                "contexto", java.util.Map.of("tipo", "MENSAGEM_ENCONTRO", "id", encontroId)));
    mvc.perform(
            post("/api/bloqueios")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpoTipoInvalido))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.codigo").value("CORPO_INVALIDO"));
  }

  private ResultActions bloquear(ContaDeTeste conta, String encontroId) throws Exception {
    String corpo =
        json.writeValueAsString(
            java.util.Map.of("contexto", java.util.Map.of("tipo", "ENCONTRO", "id", encontroId)));
    return mvc.perform(
        post("/api/bloqueios")
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(corpo));
  }

  private String entrarNoEncontro(ContaDeTeste a, ContaDeTeste b) throws Exception {
    String id = pares.parear(a, b);
    mvc.perform(get("/api/encontro").cookie(cookie(a))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(b))).andExpect(status().isOk());
    return id;
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, NASCIMENTO);
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }

  private List<JsonNode> eventos(bipotheking.net.duora.conta.ContaId conta, String nome) {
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
}
