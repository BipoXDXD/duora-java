package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.ContagemDeModeracao;
import bipotheking.net.duora.moderacao.EstatisticasDeModeracao;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.dominio.OrigemDenuncia;
import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import bipotheking.net.duora.moderacao.dominio.Severidade;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Agregações diárias de {@code denuncia}, {@code banimento} e {@code caso_abuso_infantil}. */
@Repository
class EstatisticasDeModeracaoJdbc implements EstatisticasDeModeracao {

  private static final String SQL_DENUNCIAS_POR_MOTIVO =
      """
      select motivo, count(*) as total
      from denuncia
      where criada_em >= :inicio
        and criada_em < :fim
        and (denunciante is null or not (denunciante = any(:excluir)))
        and not (denunciado = any(:excluir))
      group by motivo
      """;

  private static final String SQL_BANIMENTOS =
      """
      select count(*)
      from banimento
      where banida_em >= :inicio
        and banida_em < :fim
        and not (conta_id = any(:excluir))
      """;

  private static final String SQL_RESOLVIDAS =
      """
      select motivo, origem, criada_em, resolvida_em
      from denuncia
      where situacao <> 'PENDENTE'
        and resolvida_em >= :inicio
        and resolvida_em < :fim
        and (denunciante is null or not (denunciante = any(:excluir)))
        and not (denunciado = any(:excluir))
      """;

  private static final String SQL_URGENTE_PENDENTE_VENCIDA =
      """
      select exists (
        select 1 from denuncia
        where situacao = 'PENDENTE'
          and motivo = 'PARECE_MENOR'
          and criada_em < :limiteP0
          and (denunciante is null or not (denunciante = any(:excluir)))
          and not (denunciado = any(:excluir))
      ) or exists (
        select 1 from caso_abuso_infantil
        where (reportado_em is null or material_apagado_em is null)
          and criado_em < :limiteP0
          and (conta_suspeita is null or not (conta_suspeita = any(:excluir)))
      )
      """;

  private final JdbcClient jdbc;
  private final PrazosDeModeracao prazos;
  private final Clock relogio;

  EstatisticasDeModeracaoJdbc(JdbcClient jdbc, PrazosDeModeracao prazos, Clock relogio) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.prazos = Objects.requireNonNull(prazos, "prazos");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  @Override
  @Transactional(readOnly = true)
  public ContagemDeModeracao contar(IntervaloDeDia dia, Set<ContaId> excluir) {
    Objects.requireNonNull(dia, "dia");
    Objects.requireNonNull(excluir, "excluir");
    UUID[] excluidos = excluir.stream().map(ContaId::valor).toArray(UUID[]::new);
    OffsetDateTime inicio = utc(dia.inicio());
    OffsetDateTime fim = utc(dia.fim());

    Map<MotivoDenuncia, Integer> porMotivo = new EnumMap<>(MotivoDenuncia.class);
    for (MotivoDenuncia motivo : MotivoDenuncia.values()) {
      porMotivo.put(motivo, 0);
    }
    jdbc.sql(SQL_DENUNCIAS_POR_MOTIVO)
        .param("inicio", inicio)
        .param("fim", fim)
        .param("excluir", excluidos)
        .query((rs, _) ->
            Map.entry(MotivoDenuncia.valueOf(rs.getString("motivo")), rs.getInt("total")))
        .list()
        .forEach(entry -> porMotivo.put(entry.getKey(), entry.getValue()));

    int banimentos =
        Math.toIntExact(
            jdbc.sql(SQL_BANIMENTOS)
                .param("inicio", inicio)
                .param("fim", fim)
                .param("excluir", excluidos)
                .query(Long.class)
                .single());

    List<DenunciaResolvida> resolvidasLista =
        jdbc.sql(SQL_RESOLVIDAS)
            .param("inicio", inicio)
            .param("fim", fim)
            .param("excluir", excluidos)
            .query((rs, _) ->
                new DenunciaResolvida(
                    MotivoDenuncia.valueOf(rs.getString("motivo")),
                    OrigemDenuncia.valueOf(rs.getString("origem")),
                    rs.getObject("criada_em", OffsetDateTime.class).toInstant(),
                    rs.getObject("resolvida_em", OffsetDateTime.class).toInstant()))
            .list();

    int resolvidas = resolvidasLista.size();
    int noPrazo = 0;
    boolean urgenteVencida = false;
    for (DenunciaResolvida d : resolvidasLista) {
      Severidade severidade = Severidade.de(d.motivo(), d.origem());
      Instant prazo = prazos.prazo(severidade, d.criadaEm());
      boolean vencida = prazos.vencida(prazo, d.resolvidaEm());
      if (!vencida) {
        noPrazo++;
      } else if (severidade == Severidade.P0) {
        urgenteVencida = true;
      }
    }

    if (!urgenteVencida) {
      Instant agora = relogio.instant();
      Instant referencia = agora.isBefore(dia.fim()) ? agora : dia.fim();
      OffsetDateTime limiteP0 = utc(referencia.minus(prazos.p0()));
      urgenteVencida =
          Boolean.TRUE.equals(
              jdbc.sql(SQL_URGENTE_PENDENTE_VENCIDA)
                  .param("limiteP0", limiteP0)
                  .param("excluir", excluidos)
                  .query(Boolean.class)
                  .single());
    }

    return new ContagemDeModeracao(porMotivo, banimentos, resolvidas, noPrazo, urgenteVencida);
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }

  private record DenunciaResolvida(
      MotivoDenuncia motivo, OrigemDenuncia origem, Instant criadaEm, Instant resolvidaEm) {}
}
