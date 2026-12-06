package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDenuncias;
import bipotheking.net.duora.moderacao.dominio.SituacaoDenuncia;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class ClipeDeVozApiTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private Conexoes conexoes;
  @Autowired private AberturaDeEncontro aberturaDeEncontro;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private RepositorioDeDenuncias denuncias;
  @Autowired private ClipesDeVoz clipesDeVoz;
  @Autowired private List<PoliticaDeRetencao> politicas;
  @Autowired private DataSource dataSource;
  @Autowired private TransactionTemplate transacao;
  @Autowired private JsonMapper json;

  @BeforeEach
  void sincronizarRelogioComPostgres() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void autorEnviaClipeValidoComCommitEReleituraIndependenteEDuplicadoRecebe409() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste terceiro = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID denuncia = denunciarConexao(ana, conexao);
    byte[] wav = wavValido(1_500);

    // Mesmo após desfazer a conexão, o autor da denúncia continua autorizado a enviar o clipe.
    conexoes.desfazer(conexao, bia.id());

    enviarClipe(ana, denuncia, wav, "true").andExpect(status().isCreated());

    // Releitura por conexão JDBC independente comprova commit real dos bytes e metadados.
    try (Connection conn = dataSource.getConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "select conteudo, duracao_ms, bytes from clipe_de_voz where denuncia_id = ?")) {
      ps.setObject(1, denuncia);
      try (ResultSet rs = ps.executeQuery()) {
        assertThat(rs.next()).isTrue();
        assertThat(rs.getBytes("conteudo")).isEqualTo(wav);
        assertThat(rs.getInt("duracao_ms")).isEqualTo(1_500);
        assertThat(rs.getInt("bytes")).isEqualTo(wav.length);
      }
    }

    // Segundo upload para a mesma denúncia recebe 409 e não altera os bytes originais.
    enviarClipe(ana, denuncia, wavValido(2_000), "true").andExpect(status().isConflict());

    // Terceiro não vê a denúncia nem envia clipe -> 404.
    enviarClipe(terceiro, denuncia, wav, "true").andExpect(status().isNotFound());

    // Participante não acessa o download do clipe (nenhuma URL pública para usuário).
    mvc.perform(get("/api/denuncias/{id}/clipe", denuncia).cookie(cookie(ana)))
        .andExpect(status().isMethodNotAllowed());
    mvc.perform(get("/api/admin/denuncias/{id}/clipe", denuncia).cookie(cookie(ana)))
        .andExpect(status().isForbidden());
  }

  @Test
  void enviosSimultaneosResolvemPorUnicidadeSemDuplicar() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID denuncia = denunciarConexao(ana, conectar(ana, bia));
    byte[] wav1 = wavValido(1_200);
    byte[] wav2 = wavValido(1_300);

    CountDownLatch largada = new CountDownLatch(1);
    CompletableFuture<Integer> f1 =
        CompletableFuture.supplyAsync(() -> {
          try {
            largada.await(5, TimeUnit.SECONDS);
            return enviarClipe(ana, denuncia, wav1, "true").andReturn().getResponse().getStatus();
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
    CompletableFuture<Integer> f2 =
        CompletableFuture.supplyAsync(() -> {
          try {
            largada.await(5, TimeUnit.SECONDS);
            return enviarClipe(ana, denuncia, wav2, "true").andReturn().getResponse().getStatus();
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });

    largada.countDown();
    int s1 = f1.get(15, TimeUnit.SECONDS);
    int s2 = f2.get(15, TimeUnit.SECONDS);
    assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(201, 409);
    assertThat(contar("clipe_de_voz")).isOne();
  }

  @Test
  void consentimentoFalsoEJanelas600s() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID denuncia = denunciarConexao(ana, conectar(ana, bia));
    byte[] wav = wavValido(1_000);

    // Consentimento falso -> 422.
    enviarClipe(ana, denuncia, wav, "false").andExpect(status().isUnprocessableContent());
    assertThat(contar("clipe_de_voz")).isZero();

    // Exatamente 600s + 1ms após denuncia.criada_em (por horaPG) -> 422.
    jdbc.sql(
            "update denuncia set criada_em = clock_timestamp() - interval '600 seconds 1 millisecond' where id = :id")
        .param("id", denuncia)
        .update();
    enviarClipe(ana, denuncia, wav, "true").andExpect(status().isUnprocessableContent());
    assertThat(contar("clipe_de_voz")).isZero();

    // Dentro de 600s (ex.: 599s para absorver o tempo do request contra clock_timestamp()) -> 201.
    jdbc.sql(
            "update denuncia set criada_em = clock_timestamp() - interval '598 seconds' where id = :id")
        .param("id", denuncia)
        .update();
    enviarClipe(ana, denuncia, wav, "true").andExpect(status().isCreated());
    assertThat(contar("clipe_de_voz")).isOne();
  }

  @Test
  void formatosETamanhosInvalidosRecebem413Ou422IgnorandoNomeEMime() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID denuncia = denunciarConexao(ana, conectar(ana, bia));

    // > 2.000.000 bytes -> 413.
    byte[] grandeDemais = new byte[2_000_001];
    enviarClipeComNomeETipo(ana, denuncia, "audio.wav", "audio/wav", grandeDemais, "true")
        .andExpect(status().isContentTooLarge());

    // Duração 999ms (< 1.000ms) -> 422 CLIPE_INVALIDO.
    enviarClipe(ana, denuncia, wavValido(999), "true")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("CLIPE_INVALIDO"));

    // Duração 61.001ms (> 61.000ms) -> 422 CLIPE_INVALIDO.
    enviarClipe(ana, denuncia, wavValido(61_001), "true")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("CLIPE_INVALIDO"));

    // Estéreo (2 canais) -> 422 CLIPE_INVALIDO.
    enviarClipe(ana, denuncia, wavCustomizado(16_000, 2, 16, 1_500), "true")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("CLIPE_INVALIDO"));

    // Taxa incorreta (48kHz) -> 422 CLIPE_INVALIDO.
    enviarClipe(ana, denuncia, wavCustomizado(48_000, 1, 16, 1_500), "true")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("CLIPE_INVALIDO"));

    // MP3/lixo disfarçado com nome .wav e Content-Type audio/wav -> 422 CLIPE_INVALIDO.
    byte[] mp3Disfarcado = "ID3\u0003\u0000lixo-mp3-invalido".getBytes(StandardCharsets.US_ASCII);
    enviarClipeComNomeETipo(ana, denuncia, "falso.wav", "audio/wav", mp3Disfarcado, "true")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("CLIPE_INVALIDO"));

    // WAV válido com filename .bin e Content-Type application/octet-stream -> 201 (ignora
    // nome/MIME).
    enviarClipeComNomeETipo(
            ana,
            denuncia,
            "blob.bin",
            MediaType.APPLICATION_OCTET_STREAM_VALUE,
            wavValido(1_000),
            "true")
        .andExpect(status().isCreated());
  }

  @Test
  void aceitaEncontroMensagemEncontroConexaoEMensagemConexaoMasRecusaImagem() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", java.time.LocalDate.of(1990, 5, 10));
    ContaDeTeste bia = contas.criarReal("Bia", java.time.LocalDate.of(1990, 5, 10));
    byte[] wav = wavValido(1_000);

    // 1) CONEXAO
    UUID conexao = conectar(ana, bia);
    UUID denConexao = denunciar(ana, "CONEXAO", conexao.toString());
    enviarClipe(ana, denConexao, wav, "true").andExpect(status().isCreated());

    // 2) MENSAGEM_CONEXAO
    UUID mensagemConexao = inserirMensagemConexao(conexao, bia, "mensagem");
    UUID denMsgConexao = denunciar(ana, "MENSAGEM_CONEXAO", mensagemConexao.toString());
    enviarClipe(ana, denMsgConexao, wav, "true").andExpect(status().isCreated());

    // 3) ENCONTRO, MENSAGEM_ENCONTRO e IMAGEM_ENCONTRO (recusada)
    var aberto = aberturaDeEncontro.abrirPrivado(ana.id(), "terraco");
    aberturaDeEncontro.entrarPrivado(aberto.convite(), bia.id());
    String encontroId = aberto.encontroId();
    UUID msgEncontro = inserirMensagemEncontro(encontroId, bia);
    UUID imgEncontro = inserirImagemEncontro(encontroId, bia);

    UUID denImgEncontro = denunciar(ana, "IMAGEM_ENCONTRO", imgEncontro.toString());
    enviarClipe(ana, denImgEncontro, wav, "true").andExpect(status().isUnprocessableContent());

    UUID denMsgEncontro = denunciar(ana, "MENSAGEM_ENCONTRO", msgEncontro.toString());
    enviarClipe(ana, denMsgEncontro, wav, "true").andExpect(status().isCreated());

    UUID denEncontro = denunciar(ana, "ENCONTRO", encontroId);
    enviarClipe(ana, denEncontro, wav, "true").andExpect(status().isCreated());
  }

  @Test
  void retencaoPreservaPendentesEExcluidosEExpiraApos30DiasDaResolucao() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID denuncia = denunciarConexao(ana, conectar(ana, bia));
    byte[] wav = wavValido(1_200);
    enviarClipe(ana, denuncia, wav, "true").andExpect(status().isCreated());

    // Exclusão (lápide) da conta denunciada preserva o clipe pendente.
    exclusao.excluir(bia.id(), true);
    PoliticaDeRetencao politica = politica();
    assertThat(politica.prazo()).isEqualTo(Duration.ofDays(30));
    assertThat(politica.expirar(Instant.now().plus(Duration.ofDays(365)))).isZero();
    assertThat(contar("clipe_de_voz")).isOne();

    // Resolve a denúncia.
    Instant resolvidaEm = Instant.parse("2026-11-01T12:00:00Z");
    assertThat(denuncias.resolver(denuncia, SituacaoDenuncia.CONFIRMADA, 0, resolvidaEm)).isTrue();

    // 29d 23h 59m 59s após resolução -> ainda presente!
    Instant antes = resolvidaEm.plus(Duration.ofDays(30)).minusSeconds(1);
    assertThat(politica.expirar(antes.minus(politica.prazo()))).isZero();
    assertThat(contar("clipe_de_voz")).isOne();

    // 30d + 1s após resolução -> removido!
    Instant depois = resolvidaEm.plus(Duration.ofDays(30)).plusSeconds(1);
    assertThat(politica.expirar(depois.minus(politica.prazo()))).isOne();
    assertThat(contar("clipe_de_voz")).isZero();
  }

  @Test
  void retencaoEmLotesDeMilERollbackNaoPersisteClipe() {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID denunciaRollback = UUID.randomUUID();
    jdbc.sql(
            """
            insert into denuncia (id,origem,denunciante,denunciado,motivo,contexto_tipo,contexto_ref,
              situacao,criada_em)
            values (:id,'PESSOA',:ana,:bia,'ASSEDIO','CONEXAO',:ref,'PENDENTE',clock_timestamp())
            """)
        .param("id", denunciaRollback)
        .param("ana", ana.id().valor())
        .param("bia", bia.id().valor())
        .param("ref", UUID.randomUUID().toString())
        .update();

    byte[] wav = wavValido(1_000);
    try {
      transacao.executeWithoutResult(_ -> {
        clipesDeVoz.receber(denunciaRollback, ana.id(), wav, true);
        throw new IllegalStateException("falha forçada para testar rollback");
      });
    } catch (IllegalStateException _) {
    }
    assertThat(contar("clipe_de_voz")).isZero();

    // Lote 1001 clipes resolvidos há mais de 30 dias.
    Instant resolvida = Instant.parse("2026-10-01T00:00:00Z");
    jdbc.sql(
            """
            insert into denuncia (id,origem,denunciante,denunciado,motivo,contexto_tipo,contexto_ref,
              situacao,criada_em,resolvida_em)
            select gen_random_uuid(),'PESSOA',:ana,:bia,'ASSEDIO','CONEXAO',
              gen_random_uuid()::text,'DESCARTADA',:em,:em from generate_series(1,1001)
            """)
        .param("ana", ana.id().valor())
        .param("bia", bia.id().valor())
        .param("em", resolvida.atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into clipe_de_voz (denuncia_id,conteudo,duracao_ms,bytes,recebido_em,consentimento_em)
            select id,:conteudo,1000,:bytes,:em,:em from denuncia where resolvida_em is not null
            """)
        .param("conteudo", wav)
        .param("bytes", wav.length)
        .param("em", resolvida.atOffset(ZoneOffset.UTC))
        .update();

    PoliticaDeRetencao politica = politica();
    assertThat(
            politica.expirar(
                resolvida.plus(Duration.ofDays(30)).plusSeconds(1).minus(politica.prazo())))
        .isEqualTo(1001);
    assertThat(contar("clipe_de_voz")).isZero();
  }

  private PoliticaDeRetencao politica() {
    return politicas.stream()
        .filter(p -> p.nome().equals("clipes-de-voz"))
        .findFirst()
        .orElseThrow();
  }

  private ResultActions enviarClipe(
      ContaDeTeste quem, UUID denunciaId, byte[] wav, String consentimento) throws Exception {
    return enviarClipeComNomeETipo(quem, denunciaId, "clipe.wav", "audio/wav", wav, consentimento);
  }

  private ResultActions enviarClipeComNomeETipo(
      ContaDeTeste quem,
      UUID denunciaId,
      String nomeArquivo,
      String contentType,
      byte[] conteudo,
      String consentimento)
      throws Exception {
    return mvc.perform(
        multipart("/api/denuncias/{id}/clipe", denunciaId)
            .file(new MockMultipartFile("audio", nomeArquivo, contentType, conteudo))
            .param("consentimento", consentimento)
            .cookie(cookie(quem))
            .header(MesmaOrigem.CABECALHO, "1"));
  }

  private UUID denunciarConexao(ContaDeTeste quem, UUID conexaoId) throws Exception {
    return denunciar(quem, "CONEXAO", conexaoId.toString());
  }

  private UUID denunciar(ContaDeTeste quem, String tipo, String id) throws Exception {
    String resposta =
        mvc.perform(
                post("/api/denuncias")
                    .cookie(cookie(quem))
                    .header(MesmaOrigem.CABECALHO, "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "motivo", "ASSEDIO", "contexto", Map.of("tipo", tipo, "id", id)))))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return UUID.fromString(json.readTree(resposta).get("id").asString());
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

  private UUID inserirMensagemConexao(UUID conexao, ContaDeTeste autor, String texto) {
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

  private UUID inserirMensagemEncontro(String encontroId, ContaDeTeste autor) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into mensagem_encontro (id,encontro_id,autor,tipo,texto,sinalizada,criada_em,versao)
            values (:id,:encontro,:autor,'TEXTO','oi',false,:em,0)
            """)
        .param("id", id)
        .param("encontro", UUID.fromString(encontroId))
        .param("autor", autor.id().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }

  private UUID inserirImagemEncontro(String encontroId, ContaDeTeste autor) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into imagem_encontro (id,encontro_id,autor,largura,altura,criada_em,versao)
            values (:id,:encontro,:autor,100,100,:em,0)
            """)
        .param("id", id)
        .param("encontro", UUID.fromString(encontroId))
        .param("autor", autor.id().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }

  private long contar(String tabela) {
    return jdbc.sql("select count(*) from " + tabela).query(Long.class).single();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }

  static byte[] wavValido(int duracaoMs) {
    return wavCustomizado(16_000, 1, 16, duracaoMs);
  }

  static byte[] wavCustomizado(int sampleRate, int canais, int bitsPerSample, int duracaoMs) {
    int blockAlign = canais * (bitsPerSample / 8);
    int byteRate = sampleRate * blockAlign;
    long amostras = (sampleRate * (long) duracaoMs) / 1000L;
    int dataSize = Math.toIntExact(amostras * blockAlign);
    ByteArrayOutputStream out = new ByteArrayOutputStream(44 + dataSize);
    out.writeBytes("RIFF".getBytes(StandardCharsets.US_ASCII));
    out.writeBytes(leInt(36 + dataSize));
    out.writeBytes("WAVE".getBytes(StandardCharsets.US_ASCII));
    out.writeBytes("fmt ".getBytes(StandardCharsets.US_ASCII));
    out.writeBytes(leInt(16));
    out.writeBytes(leShort(1));
    out.writeBytes(leShort(canais));
    out.writeBytes(leInt(sampleRate));
    out.writeBytes(leInt(byteRate));
    out.writeBytes(leShort(blockAlign));
    out.writeBytes(leShort(bitsPerSample));
    out.writeBytes("data".getBytes(StandardCharsets.US_ASCII));
    out.writeBytes(leInt(dataSize));
    out.writeBytes(new byte[dataSize]);
    return out.toByteArray();
  }

  private static byte[] leInt(int v) {
    return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array();
  }

  private static byte[] leShort(int v) {
    return ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((short) v).array();
  }
}
