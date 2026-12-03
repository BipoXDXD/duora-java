package bipotheking.net.duora.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class RetencaoDoChatDoEncontroTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private EntregaEspia espia;
  @Autowired private List<PoliticaDeRetencao> politicas;
  @Autowired private JsonMapper json;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void trintaDiasEUmSegundoSai() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = iniciarEncontro(ana, bia);
    enviarMensagem(ana, "chave-ret-1", "oi");
    sair(ana);

    relogio.avancar(Duration.ofDays(30).plusSeconds(1));

    PoliticaDeRetencao politica = politica();
    assertThat(politica.nome()).isEqualTo("chat-do-encontro");
    assertThat(politica.prazo()).isEqualTo(Duration.parse("P30D"));
    assertThat(politica.tamanho()).isOne();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isOne();
    assertThat(politica.tamanho()).isZero();
    assertThat(contarMensagens(encontroId)).isZero();
  }

  @Test
  void vinteENoveDiasEVinteETresHorasFica() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = iniciarEncontro(ana, bia);
    enviarMensagem(ana, "chave-ret-2", "fica");
    sair(ana);

    relogio.avancar(Duration.ofDays(29).plusHours(23));

    PoliticaDeRetencao politica = politica();
    assertThat(politica.tamanho()).isZero();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(contarMensagens(encontroId)).isOne();
  }

  @Test
  void encontroAbertoNuncaExpira() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = iniciarEncontro(ana, bia);
    enviarMensagem(ana, "chave-ret-3", "aberto");

    relogio.avancar(Duration.ofDays(60));

    PoliticaDeRetencao politica = politica();
    assertThat(politica.tamanho()).isZero();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(contarMensagens(encontroId)).isOne();
  }

  @Test
  void doisMilEQuinhentosMensagensSaemInteiras() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = iniciarEncontro(ana, bia);
    sair(ana);

    jdbc.sql(
            """
            insert into mensagem_encontro
                (id, encontro_id, autor, tipo, texto, sinalizada, criada_em, versao)
            select
                gen_random_uuid(), :encontro, :autor, 'TEXTO', 'lote', false, :agora, 0
            from generate_series(1, 2500)
            """)
        .param("encontro", UUID.fromString(encontroId))
        .param("autor", ana.id().valor())
        .param("agora", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();

    relogio.avancar(Duration.ofDays(31));

    PoliticaDeRetencao politica = politica();
    assertThat(politica.tamanho()).isEqualTo(2500L);
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isEqualTo(2500);
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(politica.tamanho()).isZero();
    assertThat(contarMensagens(encontroId)).isZero();
  }

  private PoliticaDeRetencao politica() {
    return politicas.stream()
        .filter(p -> p.nome().equals("chat-do-encontro"))
        .findFirst()
        .orElseThrow();
  }

  private String iniciarEncontro(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String id = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    return id;
  }

  private void enviarMensagem(ContaDeTeste conta, String chave, String texto) throws Exception {
    String jsonCorpo = json.writeValueAsString(java.util.Map.of("texto", texto));
    mvc.perform(
            post("/api/encontro/mensagens")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", chave)
                .cookie(cookie(conta))
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonCorpo))
        .andExpect(status().isCreated());
  }

  private void sair(ContaDeTeste conta) throws Exception {
    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(conta)))
        .andExpect(status().isNoContent());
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
