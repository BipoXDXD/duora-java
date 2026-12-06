package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDenuncias;
import bipotheking.net.duora.moderacao.dominio.SituacaoDenuncia;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.texto.SegmentoVisao;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

@Import({EncontrosDeTeste.class, CapturaDeEvidenciaTest.FalhaNaCaptura.class})
class CapturaDeEvidenciaTest extends BancoDeTeste {

  @TestConfiguration(proxyBeanMethods = false)
  static class FalhaNaCaptura {
    private final AtomicBoolean falhar = new AtomicBoolean(false);

    void falharNaProxima() {
      falhar.set(true);
    }

    void limpar() {
      falhar.set(false);
    }

    @EventListener
    @Order(1000)
    void aoRegistrar(DenunciaRegistrada evento) {
      if (falhar.compareAndSet(true, false)) {
        throw new IllegalStateException("falha na captura");
      }
    }
  }

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private DespachanteDaOutbox outbox;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private FilaDeDenuncias fila;
  @Autowired private RepositorioDeDenuncias denunciasRepo;
  @Autowired private List<PoliticaDeRetencao> politicas;
  @Autowired private JsonMapper json;
  @Autowired private FalhaNaCaptura falhaNaCaptura;

  private final List<UUID> imagensCriadas = new ArrayList<>();

  @AfterEach
  void limparArquivosESpy() {
    falhaNaCaptura.limpar();
    for (UUID id : imagensCriadas) {
      armazem.apagar("encontro", id);
      armazem.apagar("moderacao", id);
    }
    imagensCriadas.clear();
  }

  @Test
  void denunciaGravaEvidenciaNaMesmaTransacao() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    entrarNoEncontro(ana, bia);
    String msgId = enviarMensagem(bia, "chave-bia-1", "conteúdo denunciado");

    UUID denunciaId = denunciar(ana, "ASSEDIO", "MENSAGEM_ENCONTRO", msgId);

    assertThat(
            jdbc.sql("select count(*) from evidencia_denuncia where denuncia_id = :id")
                .param("id", denunciaId)
                .query(Long.class)
                .single())
        .isOne();
    DetalheDaDenuncia detalhe = fila.detalhe(denunciaId).orElseThrow();
    assertThat(detalhe.conteudo().disponivel()).isTrue();
    assertThat(detalhe.conteudo().itens()).hasSize(1);
    assertThat(detalhe.conteudo().itens().getFirst().segmentos())
        .extracting(SegmentoVisao::texto)
        .containsExactly("conteúdo denunciado");
  }

  @Test
  void falhaNaCapturaDesfazADenuncia() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = entrarNoEncontro(ana, bia);

    falhaNaCaptura.falharNaProxima();

    mvc.perform(
            post("/api/denuncias")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "motivo",
                            "ASSEDIO",
                            "contexto",
                            Map.of("tipo", "ENCONTRO", "id", encontroId)))))
        .andExpect(status().isInternalServerError());

    assertThat(jdbc.sql("select count(*) from denuncia").query(Long.class).single()).isZero();
    assertThat(jdbc.sql("select count(*) from evidencia_denuncia").query(Long.class).single())
        .isZero();
    assertThat(jdbc.sql("select count(*) from outbox").query(Long.class).single()).isZero();
  }

  @Test
  void imagemVaiParaAOutboxEECopiadaECopiaRepetidaNaoFalha() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    UUID imagemId = enviarImagem(bia);

    UUID denunciaId = denunciar(ana, "IMAGEM_SENSIVEL", "IMAGEM_ENCONTRO", imagemId.toString());

    assertThat(
            jdbc.sql("select count(*) from outbox where tipo = :tipo and carga is not null")
                .param("tipo", CopiaDeImagensDaEvidencia.TIPO)
                .query(Long.class)
                .single())
        .isOne();

    assertThat(outbox.despacharAgora()).isEqualTo(1);
    assertThat(armazem.ler("moderacao", imagemId, Variante.NITIDA)).isPresent();
    assertThat(armazem.ler("moderacao", imagemId, Variante.BORRADA)).isPresent();
    assertThat(fila.imagemDaEvidencia(denunciaId, imagemId, Variante.BORRADA)).isPresent();

    // Cópia repetida é idempotente e não falha.
    assertThat(armazem.copiar("encontro", "moderacao", imagemId)).isTrue();
  }

  @Test
  void origemApagadaAntesDaCopiaMarcaItemComoIndisponivelSemErro() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    UUID imagemId = enviarImagem(bia);

    UUID denunciaId = denunciar(ana, "IMAGEM_SENSIVEL", "IMAGEM_ENCONTRO", imagemId.toString());
    armazem.apagar("encontro", imagemId);

    assertThat(outbox.despacharAgora()).isEqualTo(1);
    DetalheDaDenuncia detalhe = fila.detalhe(denunciaId).orElseThrow();
    assertThat(detalhe.conteudo().disponivel()).isFalse();
    assertThat(detalhe.conteudo().itens().getFirst().imagemId()).isEmpty();
  }

  @Test
  void evidenciaSobreviveAExpiracaoDoChatERetencaoExpiraSoResolvida() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    enviarMensagem(bia, "chave-bia-surv", "texto de bia");
    UUID imagemId = enviarImagem(bia);

    UUID denunciaId = denunciar(ana, "ASSEDIO", "ENCONTRO", encontroId);
    assertThat(outbox.despacharAgora()).isEqualTo(1);

    // Encontro já foi encerrado pela denúncia; avança 31 dias e roda retenção do chat e imagens.
    relogio.avancar(Duration.ofDays(31));
    PoliticaDeRetencao chatRetencao = politica("chat-do-encontro");
    PoliticaDeRetencao imgEncontroRetencao = politica("imagens-do-encontro");
    PoliticaDeRetencao evidenciasRetencao = politica("evidencias-de-denuncia");

    chatRetencao.expirar(relogio.instant().minus(chatRetencao.prazo()));
    imgEncontroRetencao.expirar(relogio.instant().minus(imgEncontroRetencao.prazo()));

    assertThat(armazem.ler("encontro", imagemId, Variante.NITIDA)).isEmpty();
    DetalheDaDenuncia aindaPendente = fila.detalhe(denunciaId).orElseThrow();
    assertThat(aindaPendente.conteudo().disponivel()).isTrue();
    assertThat(aindaPendente.conteudo().itens()).hasSize(2);
    assertThat(armazem.ler("moderacao", imagemId, Variante.NITIDA)).isPresent();

    // Pendente nunca expira, mesmo após 31 dias.
    assertThat(evidenciasRetencao.expirar(relogio.instant().minus(evidenciasRetencao.prazo())))
        .isZero();
    assertThat(armazem.ler("moderacao", imagemId, Variante.NITIDA)).isPresent();

    // Resolve e avança mais 30 dias + 1s -> agora expira e apaga arquivos de moderacao após commit.
    denunciasRepo.resolver(denunciaId, SituacaoDenuncia.CONFIRMADA, 0, relogio.instant());
    relogio.avancar(Duration.ofDays(30).plusSeconds(1));
    assertThat(evidenciasRetencao.tamanho()).isOne();
    assertThat(evidenciasRetencao.expirar(relogio.instant().minus(evidenciasRetencao.prazo())))
        .isOne();

    assertThat(jdbc.sql("select count(*) from evidencia_denuncia").query(Long.class).single())
        .isZero();
    assertThat(armazem.ler("moderacao", imagemId, Variante.NITIDA)).isEmpty();
    assertThat(armazem.ler("moderacao", imagemId, Variante.BORRADA)).isEmpty();
    assertThat(fila.detalhe(denunciaId).orElseThrow().conteudo().disponivel()).isFalse();
  }

  @Test
  void evidenciaNuncaTrazConteudoDeQuemDenunciou() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    String encontroId = entrarNoEncontro(ana, bia);
    String canario = "CANARY-" + UUID.randomUUID();
    enviarMensagem(ana, "chave-ana-can", canario);
    enviarMensagem(bia, "chave-bia-ok", "mensagem de bia");

    UUID denunciaId = denunciar(ana, "ASSEDIO", "ENCONTRO", encontroId);

    String jsonItens =
        jdbc.sql("select itens::text from evidencia_denuncia where denuncia_id = :id")
            .param("id", denunciaId)
            .query(String.class)
            .single();
    assertThat(jsonItens).doesNotContain(canario);
    assertThat(jsonItens).contains("mensagem de bia");
  }

  private PoliticaDeRetencao politica(String nome) {
    return politicas.stream().filter(p -> p.nome().equals(nome)).findFirst().orElseThrow();
  }

  private String entrarNoEncontro(ContaDeTeste a, ContaDeTeste b) throws Exception {
    String id = pares.parear(a, b);
    mvc.perform(get("/api/encontro").cookie(cookie(a))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(b))).andExpect(status().isOk());
    return id;
  }

  private String enviarMensagem(ContaDeTeste conta, String chave, String texto) throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/encontro/mensagens")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .header("Idempotency-Key", chave)
                    .cookie(cookie(conta))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("texto", texto))))
            .andExpect(status().isCreated())
            .andReturn();
    return json.readTree(res.getResponse().getContentAsString()).get("id").asString();
  }

  private void habilitarImagens(ContaDeTeste a, ContaDeTeste b) throws Exception {
    for (ContaDeTeste c : List.of(a, b)) {
      mvc.perform(
              post("/api/encontro/imagens/consentimento")
                  .header(MesmaOrigem.CABECALHO, "1")
                  .cookie(cookie(c))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"aceito\":true}"))
          .andExpect(status().isOk());
    }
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
    UUID id =
        UUID.fromString(
            json.readTree(res.getResponse().getContentAsString())
                .get("imagem")
                .get("id")
                .asString());
    imagensCriadas.add(id);
    return id;
  }

  private UUID denunciar(ContaDeTeste quem, String motivo, String tipo, String ref)
      throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/denuncias")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(quem))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of("motivo", motivo, "contexto", Map.of("tipo", tipo, "id", ref)))))
            .andExpect(status().isCreated())
            .andReturn();
    return UUID.fromString(
        json.readTree(res.getResponse().getContentAsString()).get("id").asString());
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
