package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class EstatisticasDeModeracaoTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 6, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EstatisticasDeModeracao estatisticas;

  @Test
  void contaPorMotivoSlaNoPrazoExatoVs1sDepoisEExclusao() {
    ContaDeTeste admin = contas.criarAdmin("admin-stats@real.duora.invalid", "Admin");
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criarReal("Carol", NASCIMENTO);
    ContaDeTeste davi = contas.criarReal("Davi", NASCIMENTO);
    ContaDeTeste teste = contas.criar("Teste", NASCIMENTO);

    LocalDate dia = INICIO.atZone(IntervaloDeDia.FUSO).toLocalDate();
    IntervaloDeDia intervalo = IntervaloDeDia.de(dia);

    // 1. P2 (OUTRO, SLA 48h): resolvida no prazo exato (48h) -> conta noPrazo
    Instant criadaP2 = INICIO.minus(Duration.ofHours(48));
    inserirDenuncia(ana.id(), bia.id(), MotivoDenuncia.OUTRO, "CONFIRMADA", criadaP2, INICIO);

    // 2. P1 (ASSEDIO, SLA 24h): resolvida 1s depois do prazo (24h + 1s) -> fora do prazo
    Instant criadaP1 = INICIO.minus(Duration.ofHours(24)).minusSeconds(1);
    inserirDenuncia(carol.id(), davi.id(), MotivoDenuncia.ASSEDIO, "DESCARTADA", criadaP1, INICIO);

    // 3. Denúncia criada hoje (PENDENTE, P2) -> entra em denunciasPorMotivo, não em resolvidas
    inserirDenuncia(ana.id(), carol.id(), MotivoDenuncia.SPAM_OU_GOLPE, "PENDENTE", INICIO, null);

    // 4. Denúncias envolvendo conta excluída (como denunciante e como denunciado) -> ignoradas
    inserirDenuncia(teste.id(), ana.id(), MotivoDenuncia.OUTRO, "CONFIRMADA", INICIO, INICIO);
    inserirDenuncia(ana.id(), teste.id(), MotivoDenuncia.ASSEDIO, "CONFIRMADA", INICIO, INICIO);

    // 5. Banimentos: um real, um excluído
    inserirBanimento(bia.id(), admin.id(), INICIO);
    inserirBanimento(teste.id(), admin.id(), INICIO);

    ContagemDeModeracao contagem = estatisticas.contar(intervalo, Set.of(teste.id()));
    assertThat(contagem.denunciasPorMotivo().get(MotivoDenuncia.SPAM_OU_GOLPE)).isEqualTo(1);
    assertThat(contagem.denunciasPorMotivo().get(MotivoDenuncia.OUTRO)).isZero();
    assertThat(contagem.denunciasPorMotivo().get(MotivoDenuncia.ASSEDIO)).isZero();
    assertThat(contagem.banimentos()).isEqualTo(1);
    assertThat(contagem.resolvidas()).isEqualTo(2);
    assertThat(contagem.noPrazo()).isEqualTo(1);
    assertThat(contagem.urgenteVencida()).isFalse();
  }

  @Test
  void detectaUrgenteVencidaApos12h() {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    ContaDeTeste teste = contas.criar("Teste", NASCIMENTO);
    LocalDate dia = INICIO.atZone(IntervaloDeDia.FUSO).toLocalDate();
    IntervaloDeDia intervalo = IntervaloDeDia.de(dia);

    // Exatamente 12h desde a criação -> ainda no prazo (não vencida)
    inserirDenuncia(
        ana.id(),
        bia.id(),
        MotivoDenuncia.PARECE_MENOR,
        "PENDENTE",
        INICIO.minus(Duration.ofHours(12)),
        null);
    // P0 de conta excluída vencida não deve disparar alerta
    inserirDenuncia(
        teste.id(),
        bia.id(),
        MotivoDenuncia.PARECE_MENOR,
        "PENDENTE",
        INICIO.minus(Duration.ofHours(13)),
        null);

    assertThat(estatisticas.contar(intervalo, Set.of(teste.id())).urgenteVencida()).isFalse();

    // 1 segundo depois -> urgente vencida
    relogio.avancar(Duration.ofSeconds(1));
    assertThat(estatisticas.contar(intervalo, Set.of(teste.id())).urgenteVencida()).isTrue();
  }

  private void inserirDenuncia(
      ContaId denunciante,
      ContaId denunciado,
      MotivoDenuncia motivo,
      String situacao,
      Instant criadaEm,
      Instant resolvidaEm) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into denuncia
                (id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                 situacao, criada_em, resolvida_em)
            values (:id, 'PESSOA', :denunciante, :denunciado, :motivo, 'ENCONTRO', :ref,
                    :situacao, :criada, :resolvida)
            """)
        .param("id", id)
        .param("denunciante", denunciante.valor())
        .param("denunciado", denunciado.valor())
        .param("motivo", motivo.name())
        .param("ref", id.toString())
        .param("situacao", situacao)
        .param("criada", utc(criadaEm))
        .param("resolvida", resolvidaEm == null ? null : utc(resolvidaEm))
        .update();
  }

  private void inserirBanimento(ContaId conta, ContaId admin, Instant em) {
    jdbc.sql(
            """
            insert into banimento (conta_id, motivo, admin, banida_em)
            values (:conta, 'FOTO_SENSIVEL', :admin, :em)
            """)
        .param("conta", conta.valor())
        .param("admin", admin.valor())
        .param("em", utc(em))
        .update();
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }
}
