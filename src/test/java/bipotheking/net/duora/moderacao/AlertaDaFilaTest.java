package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.notificacao.infra.EmailNoLog;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class AlertaDaFilaTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 8, 20);

  @Autowired private ContasDeTeste contas;
  @Autowired private AlertaDaFila alerta;
  @Autowired private RepositorioDeResumoDaFila repositorio;
  @Autowired private ResumoDaFila resumoDaFila;
  @Autowired private Outbox outbox;
  @Autowired private TransactionTemplate transacao;
  @Autowired private DespachanteDaOutbox despachante;
  @Autowired private EmailNoLog emailNoLog;

  @Value("${duora.url-publica}")
  private String urlPublica;

  @Test
  void semPendenciaCriticaNaoGravaNemEnvia() {
    ContaDeTeste ana = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    ContaDeTeste bia = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    inserirDenuncia(UUID.randomUUID(), ana, bia, "OUTRO", "PENDENTE", INICIO.minusSeconds(60));

    alerta.verificar();

    assertThat(contarAlertas()).isZero();
    assertThat(contarOutboxAlertas()).isZero();
    assertThat(despachante.despacharAgora()).isZero();
  }

  @Test
  void semDestinatariosNaoGravaNemEnvia() {
    ContaDeTeste ana = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    ContaDeTeste bia = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    inserirDenuncia(
        UUID.randomUUID(), ana, bia, "PARECE_MENOR", "PENDENTE", INICIO.minusSeconds(10));

    AlertaDaFila semDestino =
        new AlertaDaFila(repositorio, resumoDaFila, List::of, outbox, transacao, relogio);
    semDestino.verificar();

    assertThat(contarAlertas()).isZero();
    assertThat(contarOutboxAlertas()).isZero();
  }

  @Test
  void urgenteNovaDisparaDeduplicaNaMesmaJanelaENaoVazaCanarioOuPii() {
    ContaDeTeste ana =
        contas.criarComEmail(EstadoConta.ATIVA, "canario-ana@real.duora.invalid", NASCIMENTO);
    ContaDeTeste bia =
        contas.criarComEmail(EstadoConta.ATIVA, "canario-bia@real.duora.invalid", NASCIMENTO);
    UUID denunciaId = UUID.randomUUID();
    inserirDenuncia(denunciaId, ana, bia, "PARECE_MENOR", "PENDENTE", INICIO.minusSeconds(10));

    // 12:03 -> janela 12:00:00Z.
    relogio.ajustar(INICIO.plus(Duration.ofMinutes(3)));
    alerta.verificar();

    assertThat(contarAlertas()).isEqualTo(1);
    assertThat(contarOutboxAlertas()).isEqualTo(1);

    // Nova P0 dentro da mesma janela de 15 min (12:10): dedupe por (janela, motivo).
    relogio.ajustar(INICIO.plus(Duration.ofMinutes(10)));
    inserirDenuncia(
        UUID.randomUUID(), bia, ana, "PARECE_MENOR", "PENDENTE", relogio.instant().minusSeconds(5));
    alerta.verificar();

    assertThat(contarAlertas()).isEqualTo(1);
    assertThat(contarOutboxAlertas()).isEqualTo(1);

    // Despacho pela outbox envia e-mail apenas com contagens, sem PII nem IDs.
    assertThat(despachante.despacharAgora()).isEqualTo(1);
    MensagemDeEmail email = emailNoLog.ultimaPara("chefe+filtro@real.example").orElseThrow();
    assertThat(email.assunto()).isEqualTo("Duora: denúncias aguardando análise");
    assertThat(email.texto())
        .isEqualTo(
            "Há 2 itens urgentes e 0 vencidos na fila. Abra "
                + urlPublica
                + "/admin para analisar.");
    assertThat(email.texto())
        .doesNotContain("canario-ana@real.duora.invalid")
        .doesNotContain("canario-bia@real.duora.invalid")
        .doesNotContain(denunciaId.toString())
        .doesNotContain("chefe+filtro@real.example");
    assertThat(email.html())
        .doesNotContain("canario-ana@real.duora.invalid")
        .doesNotContain("canario-bia@real.duora.invalid")
        .doesNotContain(denunciaId.toString())
        .doesNotContain("chefe+filtro@real.example");

    // Na próxima janela (12:15), a P0 de 12:09:55 é posterior ao último alerta (12:03) -> dispara!
    relogio.ajustar(INICIO.plus(Duration.ofMinutes(15)));
    alerta.verificar();
    assertThat(contarAlertas()).isEqualTo(2);
    assertThat(contarOutboxAlertas()).isEqualTo(2);

    // Sem novas P0 depois de 12:15 -> 12:30 não dispara novamente.
    relogio.ajustar(INICIO.plus(Duration.ofMinutes(30)));
    alerta.verificar();
    assertThat(contarAlertas()).isEqualTo(2);
    assertThat(contarOutboxAlertas()).isEqualTo(2);
  }

  @Test
  void vencidaRespeitaSilencioDe5h59mEReAlertaCom6hExatas() {
    ContaDeTeste ana = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    ContaDeTeste bia = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    // Denúncia P2 vencida (criada há 49h).
    inserirDenuncia(
        UUID.randomUUID(), ana, bia, "OUTRO", "PENDENTE", INICIO.minus(Duration.ofHours(49)));

    alerta.verificar();
    assertThat(contarOutboxAlertas()).isEqualTo(1);

    // 5h59min depois -> ainda dentro da janela de silêncio.
    relogio.ajustar(INICIO.plus(Duration.ofHours(5)).plus(Duration.ofMinutes(59)));
    alerta.verificar();
    assertThat(contarOutboxAlertas()).isEqualTo(1);

    // Exatamente 6h depois -> re-alerta.
    relogio.ajustar(INICIO.plus(Duration.ofHours(6)));
    alerta.verificar();
    assertThat(contarOutboxAlertas()).isEqualTo(2);
  }

  @Test
  void rollbackNaOutboxNaoDeixaAlertaNemMensagemPersistidos() {
    ContaDeTeste ana = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    ContaDeTeste bia = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    inserirDenuncia(
        UUID.randomUUID(), ana, bia, "PARECE_MENOR", "PENDENTE", INICIO.minusSeconds(10));

    Outbox outboxFalhando =
        new Outbox() {
          @Override
          public <T> void registrar(String tipo, String titular, T carga) {
            throw new IllegalStateException("falha simulada na outbox");
          }

          @Override
          public int esquecerTitular(String titular) {
            return 0;
          }

          @Override
          public int esquecerIntencoesDeAviso(Collection<UUID> intencoes) {
            return 0;
          }
        };

    AlertaDaFila comFalha =
        new AlertaDaFila(
            repositorio,
            resumoDaFila,
            () -> List.of("chefe+filtro@real.example"),
            outboxFalhando,
            transacao,
            relogio);

    assertThatThrownBy(comFalha::verificar).isInstanceOf(IllegalStateException.class);
    assertThat(contarAlertas()).isZero();
    assertThat(contarOutboxAlertas()).isZero();
  }

  private long contarAlertas() {
    return jdbc.sql("select count(*) from alerta_fila").query(Long.class).single();
  }

  private long contarOutboxAlertas() {
    return jdbc.sql("select count(*) from outbox where tipo = :tipo")
        .param("tipo", EmailDeAlertaDaFila.TIPO)
        .query(Long.class)
        .single();
  }

  private void inserirDenuncia(
      UUID id,
      ContaDeTeste denunciante,
      ContaDeTeste denunciado,
      String motivo,
      String situacao,
      Instant criadaEm) {
    jdbc.sql(
            """
            insert into denuncia
              (id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
               situacao, criada_em)
            values
              (:id, 'PESSOA', :denunciante, :denunciado, :motivo, 'ENCONTRO', :ref, :situacao, :em)
            """)
        .param("id", id)
        .param("denunciante", denunciante.id().valor())
        .param("denunciado", denunciado.id().valor())
        .param("motivo", motivo)
        .param("ref", UUID.randomUUID().toString())
        .param("situacao", situacao)
        .param("em", OffsetDateTime.ofInstant(criadaEm, ZoneOffset.UTC))
        .update();
  }
}
