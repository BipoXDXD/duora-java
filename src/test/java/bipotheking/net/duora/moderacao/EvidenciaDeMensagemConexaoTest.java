package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDenuncias;
import bipotheking.net.duora.moderacao.dominio.SituacaoDenuncia;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

class EvidenciaDeMensagemConexaoTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private Conexoes conexoes;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private Sessoes sessoes;
  @Autowired private List<PoliticaDeRetencao> politicas;
  @Autowired private JsonMapper json;
  @Autowired private RepositorioDeDenuncias denuncias;
  @Autowired private Denuncias servicoDenuncias;
  @MockitoSpyBean private VetosDePar vetos;

  @AfterEach
  void restaurarVetos() {
    reset(vetos);
  }

  @Test
  void denunciaDoOutroPersisteSnapshot() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID mensagem = mensagem(conexao, bia, "evidência restrita 🦊");

    UUID denuncia = denunciar(ana, mensagem);

    assertThat(
            jdbc.sql("select count(*) from evidencia_mensagem_conexao where denuncia_id = :id")
                .param("id", denuncia)
                .query(Long.class)
                .single())
        .as("denúncia guarda snapshot restrito")
        .isOne();
    Map<String, Object> snapshot =
        jdbc.sql("select * from evidencia_mensagem_conexao where denuncia_id = :id")
            .param("id", denuncia)
            .query()
            .singleRow();
    assertThat(snapshot)
        .containsEntry("conexao_id", conexao)
        .containsEntry("mensagem_id", mensagem)
        .containsEntry("tipo", "TEXTO")
        .containsEntry("texto", "evidência restrita 🦊");
    assertThat(snapshot.get("seq"))
        .isEqualTo(
            jdbc.sql("select seq from mensagem_conexao where id = :id")
                .param("id", mensagem)
                .query(Long.class)
                .single());
    assertThat(snapshot.get("encontro_id")).isNull();
    assertThat(snapshot).doesNotContainKeys("autor", "apelido", "denunciado");
    jdbc.sql("update mensagem_conexao set texto = 'fonte alterada' where id = :id")
        .param("id", mensagem)
        .update();
    assertThat(denunciar(ana, mensagem)).isEqualTo(denuncia);
    assertThat(
            jdbc.sql("select texto from evidencia_mensagem_conexao where denuncia_id = :id")
                .param("id", denuncia)
                .query(String.class)
                .single())
        .isEqualTo("evidência restrita 🦊");
  }

  @Test
  void denunciaDeConexaoResolveOutroSemCopiarConversa() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    mensagem(conexao, bia, "conteúdo que não foi denunciado");

    String resposta =
        mvc.perform(
                post("/api/denuncias")
                    .cookie(cookie(ana))
                    .header(MesmaOrigem.CABECALHO, "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "motivo",
                                "ASSEDIO",
                                "contexto",
                                Map.of("tipo", "CONEXAO", "id", conexao)))))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

    UUID denuncia = UUID.fromString(json.readTree(resposta).get("id").asString());
    assertThat(
            jdbc.sql("select denunciado from denuncia where id = :id")
                .param("id", denuncia)
                .query(UUID.class)
                .single())
        .isEqualTo(bia.id().valor());
    assertThat(contar("evidencia_mensagem_conexao")).isZero();
    assertThat(resposta).doesNotContain("conteúdo que não foi denunciado");
  }

  @Test
  void mensagemBloqueadaContinuaDenunciavelSemHistorico() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID mensagem = mensagem(conexao, bia, "conteúdo anterior ao bloqueio");
    mvc.perform(
            post("/api/bloqueios")
                .cookie(cookie(ana))
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("contexto", Map.of("tipo", "CONEXAO", "id", conexao)))))
        .andExpect(status().isNoContent());

    denunciar(ana, mensagem);

    assertThat(contar("evidencia_mensagem_conexao")).isOne();
    mvc.perform(
            get("/api/conexoes/{id}/mensagens/{mensagem}", conexao, mensagem).cookie(cookie(ana)))
        .andExpect(status().isNotFound());
  }

  @Test
  void denunciaSemBloquearMantemEnvioAutorizado() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID mensagem = mensagem(conexao, bia, "mensagem anterior à denúncia");
    denunciar(ana, mensagem);

    exigirConexaoAtivaEHistoricoVisivel(conexao, mensagem, ana);
    enviarDepoisDaDenuncia(conexao, ana).andExpect(status().isCreated());

    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.DENUNCIA);
  }

  @Test
  void denunciaSemBloquearMantemMarcoAutorizado() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID mensagem = mensagem(conexao, bia, "mensagem recebida");
    long seq = sequencia(mensagem);
    denunciar(ana, mensagem);

    exigirConexaoAtivaEHistoricoVisivel(conexao, mensagem, ana);
    marcarDepoisDaDenuncia(conexao, ana, seq).andExpect(status().isNoContent());

    assertThat(
            jdbc.sql(
                    "select ultima_lida_seq from leitura_conexao where conexao_id = :id and conta_id = :conta")
                .param("id", conexao)
                .param("conta", ana.id().valor())
                .query(Long.class)
                .single())
        .isEqualTo(seq);
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.DENUNCIA);
  }

  @ParameterizedTest
  @ValueSource(strings = {"BLOQUEIO", "DESFAZER"})
  void revogacaoDepoisDaDenunciaNegaHistoricoEnvioEMarco(String revogacao) throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID mensagem = mensagem(conexao, bia, "conteúdo antes de revogar");
    long seq = sequencia(mensagem);
    denunciar(ana, mensagem);
    exigirConexaoAtivaEHistoricoVisivel(conexao, mensagem, ana);
    if (revogacao.equals("BLOQUEIO")) {
      mvc.perform(
              post("/api/bloqueios")
                  .cookie(cookie(ana))
                  .header(MesmaOrigem.CABECALHO, "1")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      json.writeValueAsString(
                          Map.of("contexto", Map.of("tipo", "CONEXAO", "id", conexao)))))
          .andExpect(status().isNoContent());
    } else {
      mvc.perform(
              delete("/api/conexoes/{id}", conexao)
                  .cookie(cookie(ana))
                  .header(MesmaOrigem.CABECALHO, "1"))
          .andExpect(status().isNoContent());
    }

    mvc.perform(
            get("/api/conexoes/{id}/mensagens/{mensagem}", conexao, mensagem).cookie(cookie(ana)))
        .andExpect(status().isNotFound());
    enviarDepoisDaDenuncia(conexao, ana).andExpect(status().isNotFound());
    marcarDepoisDaDenuncia(conexao, ana, seq).andExpect(status().isNotFound());
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.DENUNCIA);
    assertThat(contar("evidencia_mensagem_conexao")).isOne();
  }

  private void exigirConexaoAtivaEHistoricoVisivel(UUID conexao, UUID mensagem, ContaDeTeste quem)
      throws Exception {
    assertThat(
            jdbc.sql("select count(*) from conexao where id = :id and desfeita_em is null")
                .param("id", conexao)
                .query(Long.class)
                .single())
        .isOne();
    mvc.perform(
            get("/api/conexoes/{id}/mensagens/{mensagem}", conexao, mensagem).cookie(cookie(quem)))
        .andExpect(status().isOk());
  }

  private ResultActions enviarDepoisDaDenuncia(UUID conexao, ContaDeTeste quem) throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/mensagens", conexao)
            .cookie(cookie(quem))
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", "apos-denuncia-" + conexao)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"texto\":\"resposta na conexão ativa\"}"));
  }

  private ResultActions marcarDepoisDaDenuncia(UUID conexao, ContaDeTeste quem, long seq)
      throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/lidas", conexao)
            .cookie(cookie(quem))
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("ate", seq))));
  }

  private long sequencia(UUID mensagem) {
    return jdbc.sql("select seq from mensagem_conexao where id = :id")
        .param("id", mensagem)
        .query(Long.class)
        .single();
  }

  @Test
  void conviteHistoricoMantemReferenciaAusenteNoSnapshot() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID mensagem = UUID.randomUUID();
    jdbc.sql(
            """
            insert into mensagem_conexao (id,conexao_id,autor,tipo,criada_em)
            values (:id,:conexao,:autor,'CONVITE',:em)
            """)
        .param("id", mensagem)
        .param("conexao", conexao)
        .param("autor", bia.id().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();

    UUID denuncia = denunciar(ana, mensagem);

    Map<String, Object> snapshot =
        jdbc.sql(
                "select tipo,texto,encontro_id from evidencia_mensagem_conexao where denuncia_id = :id")
            .param("id", denuncia)
            .query()
            .singleRow();
    assertThat(snapshot)
        .containsEntry("tipo", "CONVITE")
        .containsEntry("texto", null)
        .containsEntry("encontro_id", null);
  }

  @ParameterizedTest
  @ValueSource(strings = {"SUSPENSA", "BANIDA"})
  void alvoIndisponivelContinuaDenunciavel(String estado) throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID mensagem = mensagem(conectar(ana, bia), bia, "evidência anterior à sanção");
    jdbc.sql("update conta set estado = :estado where id = :id")
        .param("estado", estado)
        .param("id", bia.id().valor())
        .update();

    denunciar(ana, mensagem);

    assertThat(contar("evidencia_mensagem_conexao")).isOne();
  }

  @Test
  void falhaDepoisDaEvidenciaDesfazDenunciaSnapshotEVeto() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID mensagem = mensagem(conectar(ana, bia), bia, "não deve escapar da transação");
    doAnswer(
            chamada -> {
              chamada.callRealMethod();
              throw new IllegalStateException("falha depois do snapshot");
            })
        .when(vetos)
        .vetar(any(ParDeContas.class), eq(MotivoVeto.DENUNCIA));

    pedido(ana, mensagem).andExpect(status().isInternalServerError());

    assertThat(contar("denuncia")).isZero();
    assertThat(contar("evidencia_mensagem_conexao")).isZero();
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).isEmpty();
  }

  @Test
  void uuidEmMaiusculasNaoImpedeSnapshot() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID mensagem = mensagem(conectar(ana, bia), bia, "mesma identidade UUID");

    mvc.perform(
            post("/api/denuncias")
                .cookie(cookie(ana))
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "motivo",
                            "ASSEDIO",
                            "contexto",
                            Map.of(
                                "tipo",
                                "MENSAGEM_CONEXAO",
                                "id",
                                mensagem.toString().toUpperCase(java.util.Locale.ROOT))))))
        .andExpect(status().isCreated());

    assertThat(
            jdbc.sql("select mensagem_id from evidencia_mensagem_conexao").query(UUID.class).list())
        .containsExactly(mensagem);
  }

  @Test
  void registroDiretoNaoAssociaMensagemAOutroDenunciado() {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste carol = contas.criarAtiva();
    UUID mensagem = mensagem(conectar(ana, bia), bia, "autoria imutável");
    NovaDenuncia adulterada =
        new NovaDenuncia(
            ana.id(),
            carol.id(),
            MotivoDenuncia.ASSEDIO,
            Optional.empty(),
            new ContextoDenuncia(TipoDeContextoDenuncia.MENSAGEM_CONEXAO, mensagem.toString()));

    assertThatThrownBy(() -> servicoDenuncias.registrar(adulterada))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.CONTEXTO_INEXISTENTE));
    assertThat(contar("denuncia")).isZero();
    assertThat(contar("evidencia_mensagem_conexao")).isZero();
  }

  @Test
  void propriaMensagem404() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste carol = contas.criarAtiva();
    UUID mensagem = mensagem(conectar(ana, bia), ana, "minha");

    pedido(ana, mensagem).andExpect(status().isNotFound());
    pedido(carol, mensagem).andExpect(status().isNotFound());
    assertThat(contar("denuncia")).isZero();
  }

  @Test
  void desfeitaPermiteDenunciaSemExporHistorico() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID mensagem = mensagem(conexao, bia, "retida para denúncia");
    conexoes.desfazer(conexao, ana.id());
    relogio.avancar(Duration.ofDays(29));

    mvc.perform(
            get("/api/conexoes/{id}/mensagens/{mensagem}", conexao, mensagem).cookie(cookie(ana)))
        .andExpect(status().isNotFound());
    denunciar(ana, mensagem);
    relogio.avancar(Duration.ofDays(1).plusSeconds(1));
    pedido(ana, mensagem).andExpect(status().isNotFound());
    assertThat(contar("evidencia_mensagem_conexao")).isOne();
  }

  @Test
  void excluirAutorPreservaSomenteEvidenciaRestrita() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID denunciada = mensagem(conexao, bia, "prova");
    UUID alheia = mensagem(conexao, ana, "da outra pessoa");
    UUID denuncia = denunciar(ana, denunciada);

    exclusao.excluir(bia.id(), true);

    assertThat(jdbc.sql("select id from mensagem_conexao").query(UUID.class).list())
        .containsExactly(alheia);
    assertThat(
            jdbc.sql("select texto from evidencia_mensagem_conexao where denuncia_id = :id")
                .param("id", denuncia)
                .query(String.class)
                .single())
        .isEqualTo("prova");
    mvc.perform(
            get("/api/conexoes/{id}/mensagens/{mensagem}", conexao, denunciada).cookie(cookie(ana)))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/denuncias/{id}/evidencia", denuncia).cookie(cookie(ana)))
        .andExpect(status().isNotFound());
    relogio.avancar(Duration.ofDays(300));
    PoliticaDeRetencao politica = politica();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(contar("evidencia_mensagem_conexao")).isOne();
  }

  @Test
  void resolucaoPorCasIniciaPrazoDaEvidencia() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID mensagem = mensagem(conectar(ana, bia), bia, "evidência");
    UUID denuncia = denunciar(ana, mensagem);
    relogio.avancar(Duration.ofDays(10));
    var resolvidaEm = relogio.instant();
    assertThatThrownBy(
            () -> denuncias.resolver(denuncia, SituacaoDenuncia.PENDENTE, 0, resolvidaEm))
        .hasRootCauseInstanceOf(IllegalArgumentException.class);
    Map<String, Object> pendente =
        jdbc.sql("select situacao,versao,resolvida_em from denuncia where id = :id")
            .param("id", denuncia)
            .query()
            .singleRow();
    assertThat(pendente)
        .containsEntry("situacao", "PENDENTE")
        .containsEntry("versao", 0L)
        .containsEntry("resolvida_em", null);
    assertThat(denuncias.resolver(denuncia, SituacaoDenuncia.CONFIRMADA, 1, resolvidaEm)).isFalse();
    assertThat(denuncias.resolver(denuncia, SituacaoDenuncia.CONFIRMADA, 0, resolvidaEm)).isTrue();
    relogio.avancar(Duration.ofDays(29));
    assertThat(denuncias.resolver(denuncia, SituacaoDenuncia.DESCARTADA, 1, relogio.instant()))
        .isFalse();
    assertThat(
            jdbc.sql("select versao from denuncia where id = :id")
                .param("id", denuncia)
                .query(Long.class)
                .single())
        .isEqualTo(1L);
    assertThat(
            jdbc.sql("select resolvida_em from denuncia where id = :id")
                .param("id", denuncia)
                .query(java.time.OffsetDateTime.class)
                .single()
                .toInstant())
        .isEqualTo(resolvidaEm);
    PoliticaDeRetencao politica = politica();
    assertThat(politica.prazo()).isEqualTo(Duration.ofDays(30));
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    relogio.avancar(Duration.ofDays(1));
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    relogio.avancar(Duration.ofSeconds(1));
    assertThat(politica.tamanho()).isOne();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isOne();
    assertThat(contar("denuncia")).isOne();
    assertThat(contar("evidencia_mensagem_conexao")).isZero();
    // O cenário avançou 40 dias: autentica a mesma conta com uma sessão nova.
    ContaDeTeste anaAtual =
        new ContaDeTeste(ana.id(), "duora_sessao=" + sessoes.abrir(ana.id(), OrigemDeTeste.LOCAL));
    // Repetir uma denúncia resolvida não recria a cópia já expirada.
    assertThat(denunciar(anaAtual, mensagem)).isEqualTo(denuncia);
    assertThat(contar("evidencia_mensagem_conexao")).isZero();
  }

  @Test
  void descartadaSemDataResolvidaERecusadaPelaConstraint() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID denuncia = denunciar(ana, mensagem(conectar(ana, bia), bia, "legada"));
    assertThatThrownBy(() ->
            jdbc.sql("update denuncia set situacao = 'DESCARTADA' where id = :id")
                .param("id", denuncia)
                .update())
        .isInstanceOf(DataIntegrityViolationException.class);
    relogio.avancar(Duration.ofDays(300));
    PoliticaDeRetencao politica = politica();
    assertThat(politica.tamanho()).isZero();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(contar("evidencia_mensagem_conexao")).isOne();
  }

  @Test
  void retencaoDeEvidenciaContinuaDepoisDoLote1000() {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    jdbc.sql(
            """
            insert into denuncia (id,origem,denunciante,denunciado,motivo,contexto_tipo,contexto_ref,
              situacao,criada_em,resolvida_em)
            select gen_random_uuid(),'PESSOA',:ana,:bia,'ASSEDIO','MENSAGEM_CONEXAO',
              gen_random_uuid()::text,'DESCARTADA',:em,:em from generate_series(1,1001)
            """)
        .param("ana", ana.id().valor())
        .param("bia", bia.id().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into evidencia_mensagem_conexao
              (denuncia_id,conexao_id,mensagem_id,seq,tipo,texto,criada_em)
            select id,gen_random_uuid(),contexto_ref::uuid,1,'TEXTO','lote',criada_em from denuncia
            """)
        .update();
    relogio.avancar(Duration.ofDays(30).plusSeconds(1));
    PoliticaDeRetencao politica = politica();
    assertThat(politica.tamanho()).isEqualTo(1001);
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isEqualTo(1001);
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(contar("denuncia")).isEqualTo(1001);
    assertThat(contar("evidencia_mensagem_conexao")).isZero();
  }

  private PoliticaDeRetencao politica() {
    var encontrada =
        politicas.stream().filter(p -> p.nome().equals("evidencias-de-denuncia")).findFirst();
    assertThat(encontrada).as("política de evidência com prazo próprio").isPresent();
    return encontrada.orElseThrow();
  }

  private UUID conectar(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a.id(), b.id());
    jdbc.sql("insert into conexao (id,conta_menor,conta_maior,criada_em) values (:id,:a,:b,:em)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }

  private UUID mensagem(UUID conexao, ContaDeTeste autor, String texto) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into mensagem_conexao (id,conexao_id,autor,tipo,texto,criada_em)
            values (:id,:conexao,:autor,'TEXTO',:texto,:em)
            """)
        .param("id", id)
        .param("conexao", conexao)
        .param("autor", autor.id().valor())
        .param("texto", texto)
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }

  private UUID denunciar(ContaDeTeste quem, UUID mensagem) throws Exception {
    String resposta =
        pedido(quem, mensagem)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return UUID.fromString(json.readTree(resposta).get("id").asString());
  }

  private ResultActions pedido(ContaDeTeste quem, UUID mensagem) throws Exception {
    return mvc.perform(
        post("/api/denuncias")
            .cookie(cookie(quem))
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                json.writeValueAsString(
                    Map.of(
                        "motivo",
                        "ASSEDIO",
                        "contexto",
                        Map.of("tipo", "MENSAGEM_CONEXAO", "id", mensagem)))));
  }

  private long contar(String tabela) {
    return jdbc.sql("select count(*) from " + tabela).query(Long.class).single();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
