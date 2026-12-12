package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.GanchoDeBanimentoDeTeste;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.ResumoDeEmail;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.RepositorioDeBloqueios;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.sala.Fila;
import bipotheking.net.duora.voz.Chamadas;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import({EncontrosDeTeste.class, BanimentosTest.OuvinteDeBanimentos.class})
class BanimentosTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 12);

  @Component
  static class OuvinteDeBanimentos {
    private final List<BanimentoRegistrado> eventos = new CopyOnWriteArrayList<>();

    @EventListener
    void aoRegistrar(BanimentoRegistrado evento) {
      eventos.add(evento);
    }

    List<BanimentoRegistrado> eventos() {
      return List.copyOf(eventos);
    }

    void esquecer() {
      eventos.clear();
    }
  }

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private Banimentos banimentos;
  @Autowired private Chamadas chamadas;
  @Autowired private Sessoes sessoes;
  @Autowired private Conexoes conexoes;
  @Autowired private Fila fila;
  @Autowired private EntregaEspia espia;
  @Autowired private RepositorioDeBloqueios bloqueios;
  @Autowired private ResumoDeEmail resumoDeEmail;
  @Autowired private GanchoDeBanimentoDeTeste gancho;
  @Autowired private OuvinteDeBanimentos ouvinte;
  @Autowired private JsonMapper json;

  @BeforeEach
  void preparar() {
    espia.esquecer();
    gancho.esquecer();
    ouvinte.esquecer();
  }

  @Test
  void banirComVozAtivaCortaVozEncerraEncontroConexaoPushFilaEEncerraOutrasPendentes()
      throws Exception {
    ContaDeTeste admin = contas.criarAdmin("mod@real.example", "Mod");
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    ContaDeTeste davi = conta("Davi");

    String encontroId = entrarNoEncontro(ana, bia);
    chamadas.abrir(
        new ContextoDeVoz(TipoDeContexto.ENCONTRO, encontroId), sessao(ana), UUID.randomUUID());
    UUID conexaoBiaCarol = inserirConexaoAtiva(bia.id(), carol.id());
    inserirPush(bia.id());
    fila.entrar(davi.id(), Optional.empty());
    // Davi está na fila; Bia já saiu da fila ao ser pareada. Verifica fila separadamente com Davi.
    UUID denunciaConfirmada =
        inserirDenuncia(ana.id(), bia.id(), MotivoDenuncia.IMAGEM_SENSIVEL, "CONFIRMADA");
    UUID outraPendente = inserirDenuncia(carol.id(), bia.id(), MotivoDenuncia.ASSEDIO, "PENDENTE");
    UUID jaDescartada = inserirDenuncia(davi.id(), bia.id(), MotivoDenuncia.OUTRO, "DESCARTADA");

    Instant agora = INICIO.plusSeconds(120);
    relogio.ajustar(agora);
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());
    espia.conectar(carol.id());

    boolean baniu =
        banimentos.banir(
            bia.id(),
            MotivoBanimento.DENUNCIA_CONFIRMADA,
            Optional.of(denunciaConfirmada),
            admin.id());

    assertThat(baniu).isTrue();
    assertThat(estadoConta(bia.id())).isEqualTo("BANIDA");
    assertThat(contar("select count(*) from sessao where conta_id = :id", bia.id())).isZero();
    assertThat(bloqueios.bloqueado(resumoDeEmail.de(Email.de(emailDe(bia))))).isTrue();

    Map<String, Object> regBanimento =
        jdbc.sql(
                "select motivo, denuncia_id, admin, banida_em, revertido_em from banimento where conta_id = :id")
            .param("id", bia.id().valor())
            .query()
            .singleRow();
    assertThat(regBanimento.get("motivo")).isEqualTo("DENUNCIA_CONFIRMADA");
    assertThat(regBanimento.get("denuncia_id")).isEqualTo(denunciaConfirmada);
    assertThat(regBanimento.get("admin")).isEqualTo(admin.id().valor());
    assertThat(((Timestamp) regBanimento.get("banida_em")).toInstant()).isEqualTo(agora);
    assertThat(regBanimento.get("revertido_em")).isNull();

    // Outra denúncia pendente vira ENCERRADA; a confirmada e a descartada ficam intactas.
    Map<String, Object> outra =
        jdbc.sql("select situacao, resolvida_por, resolvida_em from denuncia where id = :id")
            .param("id", outraPendente)
            .query()
            .singleRow();
    assertThat(outra.get("situacao")).isEqualTo("ENCERRADA");
    assertThat(outra.get("resolvida_por")).isEqualTo(admin.id().valor());
    assertThat(((Timestamp) outra.get("resolvida_em")).toInstant()).isEqualTo(agora);

    assertThat(
            jdbc.sql("select situacao from denuncia where id = :id")
                .param("id", denunciaConfirmada)
                .query(String.class)
                .single())
        .isEqualTo("CONFIRMADA");
    assertThat(
            jdbc.sql("select situacao from denuncia where id = :id")
                .param("id", jaDescartada)
                .query(String.class)
                .single())
        .isEqualTo("DESCARTADA");

    // Encontro encerrado com BANIMENTO e voz cortada.
    assertThat(
            jdbc.sql("select motivo from encontro where id = :id")
                .param("id", UUID.fromString(encontroId))
                .query(String.class)
                .single())
        .isEqualTo("BANIMENTO");
    assertThat(contarTotal("select count(*) from ocupacao_voz")).isZero();
    assertThat(jdbc.sql("select estado from chamada_voz").query(String.class).single())
        .isEqualTo("ENCERRADA");

    // Conexão desfeita e evento conexao.desfeita entregue para Carol.
    assertThat(conexoes.ativasDe(bia.id())).isEmpty();
    assertThat(eventos(carol.id(), "conexao.desfeita"))
        .anySatisfy(
            ev -> assertThat(ev.get("conexaoId").asString()).isEqualTo(conexaoBiaCarol.toString()));

    // Push removido.
    assertThat(contar("select count(*) from push_inscricao where conta_id = :id", bia.id()))
        .isZero();

    // Evento durável moderacao.conta gravado em evento_conta e stream fechado após commit.
    List<JsonNode> moderacaoBia = eventos(bia.id(), "moderacao.conta");
    assertThat(moderacaoBia).hasSize(1);
    assertThat(moderacaoBia.getFirst().get("situacao").asString()).isEqualTo("BANIDA");
    assertThat(moderacaoBia.getFirst().get("motivo").asString())
        .isEqualTo(TextosDeMotivo.para(MotivoDenuncia.IMAGEM_SENSIVEL));
    assertThat(espia.encerradas()).contains(bia.id());

    // Evento BanimentoRegistrado publicado na transação.
    assertThat(ouvinte.eventos())
        .containsExactly(
            new BanimentoRegistrado(
                bia.id(),
                MotivoBanimento.DENUNCIA_CONFIRMADA,
                Optional.of(denunciaConfirmada),
                Optional.of(MotivoDenuncia.IMAGEM_SENSIVEL),
                agora));

    // Davi na fila também sai da fila ao ser banido.
    assertThat(fila.estado(davi.id())).isPresent();
    assertThat(
            banimentos.banir(
                davi.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id()))
        .isTrue();
    assertThat(fila.estado(davi.id())).isEmpty();
    List<JsonNode> moderacaoDavi = eventos(davi.id(), "moderacao.conta");
    assertThat(moderacaoDavi).hasSize(1);
    assertThat(moderacaoDavi.getFirst().get("motivo").asString())
        .isEqualTo("Foto de perfil com conteúdo proibido.");
  }

  /** A tela mostra o motivo do aviso a quem foi banido. */
  @Test
  void avisoDeBanimentoTrazOMotivoNoIdiomaDaConta() {
    ContaDeTeste admin = contas.criarAdmin("mod@real.example", "Mod");
    ContaDeTeste alvo = conta("Alvo");
    contas.usarIngles(alvo.id());

    banimentos.banir(alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id());

    assertThat(eventos(alvo.id(), "moderacao.conta"))
        .singleElement()
        .satisfies(evento -> {
          assertThat(evento.get("situacao").asString()).isEqualTo("BANIDA");
          assertThat(evento.get("motivo").asString())
              .isEqualTo("Profile photo with content that isn't allowed.");
        });
  }

  @Test
  void banirDuasVezesNaoDuplica() {
    ContaDeTeste admin = contas.criarAdmin("mod@real.example", "Mod");
    ContaDeTeste alvo = conta("Alvo");

    assertThat(
            banimentos.banir(
                alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id()))
        .isTrue();
    assertThat(
            banimentos.banir(
                alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id()))
        .isFalse();

    assertThat(contar("select count(*) from banimento where conta_id = :id", alvo.id())).isOne();
    assertThat(eventos(alvo.id(), "moderacao.conta")).hasSize(1);
    assertThat(ouvinte.eventos()).hasSize(1);
  }

  @Test
  void ouvinteQueFalhaDesfazOBanimentoInteiro() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("mod@real.example", "Mod");
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");

    String encontroId = entrarNoEncontro(ana, bia);
    chamadas.abrir(
        new ContextoDeVoz(TipoDeContexto.ENCONTRO, encontroId), sessao(ana), UUID.randomUUID());
    inserirConexaoAtiva(bia.id(), carol.id());
    inserirPush(bia.id());
    UUID pendente = inserirDenuncia(carol.id(), bia.id(), MotivoDenuncia.ASSEDIO, "PENDENTE");
    long eventosAntes = contarTotal("select count(*) from evento_conta");
    espia.esquecer();

    gancho.falharNoEventoNaProxima();

    assertThatThrownBy(() ->
            banimentos.banir(bia.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id()))
        .isInstanceOf(IllegalStateException.class);

    assertThat(estadoConta(bia.id())).isEqualTo("ATIVA");
    assertThat(contar("select count(*) from sessao where conta_id = :id", bia.id())).isOne();
    assertThat(bloqueios.bloqueado(resumoDeEmail.de(Email.de(emailDe(bia))))).isFalse();
    assertThat(contar("select count(*) from banimento where conta_id = :id", bia.id())).isZero();
    assertThat(
            jdbc.sql("select encerrado_em is null from encontro where id = :id")
                .param("id", UUID.fromString(encontroId))
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(contarTotal("select count(*) from ocupacao_voz")).isEqualTo(2);
    assertThat(jdbc.sql("select estado from chamada_voz").query(String.class).single())
        .isEqualTo("ATIVA");
    assertThat(conexoes.ativasDe(bia.id())).hasSize(1);
    assertThat(contar("select count(*) from push_inscricao where conta_id = :id", bia.id()))
        .isOne();
    assertThat(
            jdbc.sql("select situacao from denuncia where id = :id")
                .param("id", pendente)
                .query(String.class)
                .single())
        .isEqualTo("PENDENTE");
    assertThat(contarTotal("select count(*) from evento_conta")).isEqualTo(eventosAntes);
    assertThat(espia.encerradas()).doesNotContain(bia.id());
    assertThat(ouvinte.eventos()).isEmpty();
  }

  @Test
  void suspensaoPorPareceMenorPublicaModeracaoContaEFechaStream() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = pares.parear(ana, bia);
    espia.esquecer();

    mvc.perform(
            post("/api/denuncias")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"motivo\":\"PARECE_MENOR\",\"contexto\":{\"tipo\":\"ENCONTRO\",\"id\":\""
                        + encontroId
                        + "\"}}"))
        .andExpect(status().isCreated());

    List<JsonNode> ev = eventos(bia.id(), "moderacao.conta");
    assertThat(ev).hasSize(1);
    assertThat(ev.getFirst().get("situacao").asString()).isEqualTo("SUSPENSA");
    assertThat(ev.getFirst().get("motivo").asString())
        .isEqualTo(TextosDeMotivo.para(MotivoDenuncia.PARECE_MENOR));
    assertThat(espia.encerradas()).contains(bia.id());
  }

  private String entrarNoEncontro(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String encontroId = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    jdbc.sql("delete from fila_espera where conta_id in (:a, :b)")
        .param("a", ana.id().valor())
        .param("b", bia.id().valor())
        .update();
    return encontroId;
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, NASCIMENTO);
  }

  private SessaoAtiva sessao(ContaDeTeste conta) {
    return sessoes.validar(token(conta), OrigemDeTeste.LOCAL).orElseThrow();
  }

  private UUID inserirConexaoAtiva(ContaId a, ContaId b) {
    ParDeContas par = ParDeContas.de(a, b);
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into conexao (id, conta_menor, conta_maior, criada_em)
            values (:id, :menor, :maior, :agora)
            """)
        .param("id", id)
        .param("menor", par.menor().valor())
        .param("maior", par.maior().valor())
        .param("agora", OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC))
        .update();
    return id;
  }

  private void inserirPush(ContaId conta) {
    OffsetDateTime agora = OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC);
    jdbc.sql(
            """
            insert into push_inscricao (id, conta_id, endpoint, p256dh, auth, criada_em, atualizada_em)
            values (:id, :conta, :endpoint, 'chave-p256dh', 'chave-auth', :agora, :agora)
            """)
        .param("id", UUID.randomUUID())
        .param("conta", conta.valor())
        .param("endpoint", "https://push.exemplo.invalid/" + UUID.randomUUID())
        .param("agora", agora)
        .update();
  }

  private UUID inserirDenuncia(
      ContaId denunciante, ContaId denunciado, MotivoDenuncia motivo, String situacao) {
    UUID id = UUID.randomUUID();
    OffsetDateTime agora = OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC);
    jdbc.sql(
            """
            insert into denuncia (
                id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                situacao, criada_em, resolvida_em
            )
            values (:id, 'PESSOA', :denunciante, :denunciado, :motivo, 'ENCONTRO', :ref,
                :situacao, :agora, :resolvidaEm)
            """)
        .param("id", id)
        .param("denunciante", denunciante.valor())
        .param("denunciado", denunciado.valor())
        .param("motivo", motivo.name())
        .param("ref", UUID.randomUUID().toString())
        .param("situacao", situacao)
        .param("agora", agora)
        .param("resolvidaEm", "PENDENTE".equals(situacao) ? null : agora)
        .update();
    return id;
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

  private String estadoConta(ContaId conta) {
    return jdbc.sql("select estado from conta where id = :id")
        .param("id", conta.valor())
        .query(String.class)
        .single();
  }

  private long contar(String sql, ContaId conta) {
    return jdbc.sql(sql).param("id", conta.valor()).query(Long.class).single();
  }

  private long contarTotal(String sql) {
    return jdbc.sql(sql).query(Long.class).single();
  }

  private static String emailDe(ContaDeTeste conta) {
    return conta.id().valor() + "@teste.duora.invalid";
  }

  private static String token(ContaDeTeste conta) {
    return conta.cookie().substring("duora_sessao=".length());
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", token(conta));
  }
}
