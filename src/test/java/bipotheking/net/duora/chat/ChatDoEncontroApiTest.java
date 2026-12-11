package bipotheking.net.duora.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class ChatDoEncontroApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private EntregaEspia espia;
  @Autowired private JsonMapper json;
  @Autowired private PlatformTransactionManager transacoes;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void mensagemChegaAoOutroPeloSse() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    enviar(ana, "chave-sse-0001", "oi https://exemplo.com/a.")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.tipo").value("TEXTO"))
        .andExpect(jsonPath("$.segmentos[0].tipo").value("TEXTO"))
        .andExpect(jsonPath("$.segmentos[0].texto").value("oi "))
        .andExpect(jsonPath("$.segmentos[1].tipo").value("LINK"))
        .andExpect(jsonPath("$.segmentos[1].dominio").value("exemplo.com"))
        .andExpect(jsonPath("$.segmentos[2].texto").value("."));

    List<JsonNode> eventosAna = eventos(ana.id(), "chat.encontro.mensagem");
    List<JsonNode> eventosBia = eventos(bia.id(), "chat.encontro.mensagem");
    assertThat(eventosAna).hasSize(1);
    assertThat(eventosBia).hasSize(1);
    assertThat(eventosBia.getFirst().get("segmentos").get(1).get("url").asString())
        .isEqualTo("https://exemplo.com/a");
    assertThat(espia.acordadas()).containsExactlyInAnyOrder(ana.id(), bia.id());
  }

  @Test
  void minhaSoParaQuemEnviou() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    espia.esquecer();

    enviar(ana, "chave-minha-0001", "olá")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.minha").value(true));

    assertThat(eventos(ana.id(), "chat.encontro.mensagem").getFirst().get("minha").asBoolean())
        .isTrue();
    assertThat(eventos(bia.id(), "chat.encontro.mensagem").getFirst().get("minha").asBoolean())
        .isFalse();
    listar(ana, 0)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mensagens[0].minha").value(true));
    listar(bia, 0)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mensagens[0].minha").value(false));
  }

  @Test
  void terceiroRecebe404() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    entrarNoEncontro(ana, bia);

    enviar(carol, "chave-terc-0001", "oi")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FORA_DE_ENCONTRO"));
    listar(carol, 0)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FORA_DE_ENCONTRO"));
  }

  @Test
  void antesDoInicioRecebe409() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    pares.parear(ana, bia);

    enviar(ana, "chave-antes-0001", "oi")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ENCONTRO_SEM_CHAT"));
    listar(ana, 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ENCONTRO_SEM_CHAT"));
  }

  @Test
  void depoisDoFimRecebe409() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(ana)))
        .andExpect(status().isNoContent());

    enviar(ana, "chave-depois-0001", "oi")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ENCONTRO_SEM_CHAT"));
    listar(bia, 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ENCONTRO_SEM_CHAT"));
  }

  @Test
  void depoisDoTempoEsgotadoRecebe409() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    relogio.avancar(Duration.ofMinutes(31));

    enviar(ana, "chave-tempo-0001", "oi")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ENCONTRO_SEM_CHAT"));
    listar(bia, 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ENCONTRO_SEM_CHAT"));
  }

  @Test
  void sextaEm10sRecebe429() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    for (int i = 1; i <= 5; i++) {
      enviar(ana, "chave-taxa-000" + i, "msg " + i).andExpect(status().isCreated());
    }

    enviar(ana, "chave-taxa-0006", "msg 6")
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_TAXA"));

    relogio.avancar(Duration.ofSeconds(11));
    enviar(ana, "chave-taxa-0007", "msg 7").andExpect(status().isCreated());
  }

  @Test
  void depoisPaginaPeloSeq() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    long seq1 = enviarERetornar(ana, "chave-pag-0001", "um").get("seq").asLong();
    long seq2 = enviarERetornar(bia, "chave-pag-0002", "dois").get("seq").asLong();
    long seq3 = enviarERetornar(ana, "chave-pag-0003", "três").get("seq").asLong();

    listar(bia, seq1)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mensagens.length()").value(2))
        .andExpect(jsonPath("$.mensagens[0].seq").value(seq2))
        .andExpect(jsonPath("$.mensagens[1].seq").value(seq3));
  }

  @Test
  void mesmaChaveUmaMensagemSo() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    espia.esquecer();

    JsonNode primeira = enviarERetornar(ana, "chave-idem-0001", "olá");
    JsonNode segunda = enviarERetornar(ana, "chave-idem-0001", "olá");

    assertThat(segunda).isEqualTo(primeira);
    long linhas =
        jdbc.sql("select count(*) from mensagem_encontro where encontro_id = :id")
            .param("id", UUID.fromString(encontroId))
            .query(Long.class)
            .single();
    assertThat(linhas).isOne();
    assertThat(eventos(ana.id(), "chat.encontro.mensagem")).hasSize(1);
    assertThat(eventos(bia.id(), "chat.encontro.mensagem")).hasSize(1);

    enviar(ana, "chave-idem-0001", "outro texto")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("CHAVE_DE_IDEMPOTENCIA_REUSADA"));
  }

  @Test
  void corpoComCampoExtraRecebe400() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    mvc.perform(
            post("/api/encontro/mensagens")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", "chave-extra-0001")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"oi\",\"extra\":1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.codigo").value("CORPO_INVALIDO"));
  }

  @Test
  void chavesDoJsonExatas() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    JsonNode corpo = enviarERetornar(ana, "chave-chaves-0001", "olá");

    List<String> chaves = new ArrayList<>();
    corpo.propertyNames().forEach(chaves::add);
    assertThat(chaves)
        .containsExactlyInAnyOrder("id", "seq", "minha", "tipo", "segmentos", "imagem", "criadaEm");
    assertThat(corpo.toString())
        .doesNotContain("autor")
        .doesNotContain(ana.id().valor().toString());
  }

  @Test
  void contaNovaNaDuzentesimaPrimeiraRecebe429() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    LocalDate hoje = LocalDate.ofInstant(relogio.instant(), ZoneId.of("America/Sao_Paulo"));
    jdbc.sql(
            """
            insert into uso_conta_nova (conta_id, dia, tipo, usados)
            values (:conta, :dia, 'MENSAGEM', 199)
            """)
        .param("conta", ana.id().valor())
        .param("dia", hoje)
        .update();

    enviar(ana, "chave-nova-0200", "200").andExpect(status().isCreated());
    enviar(ana, "chave-nova-0201", "201")
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_CONTA_NOVA"));
  }

  @Test
  void textoInvalidoRecebe422() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    enviar(ana, "chave-inv-0001", "   ")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("TEXTO_INVALIDO"));
    enviar(ana, "chave-inv-0002", "oi\u202Emundo")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("TEXTO_INVALIDO"));
    enviar(ana, "chave-inv-0003", "a".repeat(501))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("TEXTO_INVALIDO"));
  }

  @Test
  void depoisNegativoRecebe400() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    listar(ana, -1)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.codigo").value("REQUISICAO_INVALIDA"));
  }

  @Test
  void semSessaoRecebe401() throws Exception {
    mvc.perform(
            post("/api/encontro/mensagens")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", "chave-401-0001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"oi\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
    mvc.perform(get("/api/encontro/mensagens"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
  }

  @Test
  void encontroEncerradoHaMaisDe24hRecebe404() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);

    mvc.perform(post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(ana)))
        .andExpect(status().isNoContent());

    relogio.avancar(Duration.ofHours(25));

    enviar(ana, "chave-25h-0001", "oi")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FORA_DE_ENCONTRO"));
    listar(bia, 0)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FORA_DE_ENCONTRO"));
  }

  @Test
  void planosDeConsultaUsamIndice() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    enviar(ana, "chave-plan-0001", "oi").andExpect(status().isCreated());

    TransactionTemplate tx = new TransactionTemplate(transacoes);
    tx.executeWithoutResult(status -> {
      jdbc.sql("set local enable_seqscan = off").update();
      TabelaDeEncontrosCheia.preparar(jdbc, status);
      List<String> planoListagem =
          jdbc.sql(
                  """
                  explain (format text)
                  select id, seq, encontro_id, autor, tipo, texto, imagem_id, sinalizada, criada_em, versao
                  from mensagem_encontro
                  where encontro_id = :id and seq > 0
                  order by seq asc
                  limit 100
                  """)
              .param("id", UUID.fromString(encontroId))
              .query(String.class)
              .list();
      List<String> planoRetencao =
          jdbc.sql(
                  """
                  explain (format text)
                  select m.id from mensagem_encontro m
                  join encontro e on e.id = m.encontro_id
                  where e.encerrado_em < :limite
                  limit 1000
                  """)
              .param("limite", INICIO.atOffset(java.time.ZoneOffset.UTC))
              .query(String.class)
              .list();
      List<String> planoEncerradoRecente =
          jdbc.sql(
                  """
                  explain (format text)
                  select exists (
                    select 1
                    from participante_encontro p
                    join encontro e on e.id = p.encontro_id
                    where p.conta_id = :conta
                      and e.encerrado_em is not null
                      and e.encerrado_em >= :limite
                  )
                  """)
              .param("conta", ana.id().valor())
              .param(
                  "limite", INICIO.minus(Duration.ofHours(24)).atOffset(java.time.ZoneOffset.UTC))
              .query(String.class)
              .list();
      assertThat(String.join("\n", planoListagem)).contains("mensagem_encontro_encontro_seq");
      assertThat(String.join("\n", planoRetencao)).contains("encontro_encerrado_em");
      assertThat(String.join("\n", planoEncerradoRecente)).contains("participante_encontro_conta");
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

  private ResultActions enviar(ContaDeTeste conta, String chave, String texto) throws Exception {
    String jsonCorpo = json.writeValueAsString(java.util.Map.of("texto", texto));
    return mvc.perform(
        post("/api/encontro/mensagens")
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", chave)
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonCorpo));
  }

  private JsonNode enviarERetornar(ContaDeTeste conta, String chave, String texto)
      throws Exception {
    MvcResult resultado = enviar(conta, chave, texto).andExpect(status().isCreated()).andReturn();
    return json.readTree(resultado.getResponse().getContentAsString());
  }

  private ResultActions listar(ContaDeTeste conta, long depois) throws Exception {
    return mvc.perform(
        get("/api/encontro/mensagens")
            .param("depois", Long.toString(depois))
            .cookie(cookie(conta)));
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
