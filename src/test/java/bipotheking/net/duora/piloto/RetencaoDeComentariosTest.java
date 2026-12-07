package bipotheking.net.duora.piloto;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class RetencaoDeComentariosTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1994, 4, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private List<PoliticaDeRetencao> politicas;

  private PoliticaDeRetencao politica() {
    return politicas.stream()
        .filter(p -> p.nome().equals("feedback-comentarios"))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void noventaDiasEUmSegundoZeraComentarioPreservandoResposta() {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    UUID vencido = inserirEncontro();
    UUID vigente = inserirEncontro();

    inserirFeedback(
        vencido,
        ana.id(),
        "SIM",
        "Texto antigo",
        INICIO.minus(Duration.ofDays(90)).minusSeconds(1));
    inserirFeedback(vigente, bia.id(), "NAO", "Texto recente", INICIO.minus(Duration.ofDays(90)));

    PoliticaDeRetencao p = politica();
    assertThat(p.tamanho()).isEqualTo(1L);

    int zerados = p.expirar(INICIO.minus(p.prazo()));
    assertThat(zerados).isEqualTo(1);
    assertThat(p.tamanho()).isZero();

    String comentarioVencido =
        jdbc.sql("select comentario from feedback_encontro where encontro_id = :e")
            .param("e", vencido)
            .query(String.class)
            .optional()
            .orElse(null);
    String respostaVencida =
        jdbc.sql("select resposta from feedback_encontro where encontro_id = :e")
            .param("e", vencido)
            .query(String.class)
            .single();
    String comentarioVigente =
        jdbc.sql("select comentario from feedback_encontro where encontro_id = :e")
            .param("e", vigente)
            .query(String.class)
            .single();

    assertThat(comentarioVencido).isNull();
    assertThat(respostaVencida).isEqualTo("SIM");
    assertThat(comentarioVigente).isEqualTo("Texto recente");
  }

  @Test
  void zeraEmLotesDeMilAteAcabar() {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    Instant criadoEm = INICIO.minus(Duration.ofDays(91));
    for (int i = 0; i < 1005; i++) {
      UUID encontro = inserirEncontro();
      inserirFeedback(encontro, ana.id(), "TALVEZ", "Comentario " + i, criadoEm);
    }

    PoliticaDeRetencao p = politica();
    assertThat(p.tamanho()).isEqualTo(1005L);

    int zerados = p.expirar(INICIO.minus(p.prazo()));
    assertThat(zerados).isEqualTo(1005);
    assertThat(p.tamanho()).isZero();
    assertThat(jdbc.sql("select count(*) from feedback_encontro").query(Long.class).single())
        .isEqualTo(1005L);
  }

  private UUID inserirEncontro() {
    UUID id = UUID.randomUUID();
    OffsetDateTime agora = OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC);
    jdbc.sql(
            """
            insert into encontro (id, origem, cenario_id, versao, estado, aberto_em, encerrado_em, motivo)
            values (:id, 'PUBLICO', 'terraco', 0, '{}'::jsonb, :agora, :agora, 'ACORDO')
            """)
        .param("id", id)
        .param("agora", agora)
        .update();
    return id;
  }

  private void inserirFeedback(
      UUID encontroId, ContaId conta, String resposta, String comentario, Instant criadoEm) {
    jdbc.sql(
            """
            insert into feedback_encontro (encontro_id, conta_id, resposta, comentario, criado_em)
            values (:e, :c, :r, :com, :em)
            """)
        .param("e", encontroId)
        .param("c", conta.valor())
        .param("r", resposta)
        .param("com", comentario)
        .param("em", OffsetDateTime.ofInstant(criadoEm, ZoneOffset.UTC))
        .update();
  }
}
