package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.RepositorioDeResumoDaFila;
import bipotheking.net.duora.moderacao.dominio.OrigemDenuncia;
import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import bipotheking.net.duora.moderacao.dominio.Severidade;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consultas SQL agregadas para {@link bipotheking.net.duora.moderacao.ResumoDaFila} e controle de
 * deduplicação de {@code alerta_fila} ({@code V123}).
 */
@Repository
class ResumoDaFilaJdbc implements RepositorioDeResumoDaFila {

  private static final String SQL_DENUNCIAS =
      """
      select motivo, origem,
             count(*) as total,
             count(*) filter (where criada_em < :limiteP0) as vencidas_p0,
             count(*) filter (where criada_em < :limiteP1) as vencidas_p1,
             count(*) filter (where criada_em < :limiteP2) as vencidas_p2,
             min(criada_em) as mais_antiga
      from denuncia
      where situacao = 'PENDENTE'
      group by motivo, origem
      """;

  private static final String SQL_RECURSOS =
      """
      select count(*) as total,
             count(*) filter (where enviado_em < :limiteP2) as vencidas,
             min(enviado_em) as mais_antiga
      from recurso
      where enviado_em is not null and decisao is null
      """;

  private static final String SQL_CASOS_ABUSO =
      """
      select count(*) as total,
             count(*) filter (where criado_em < :limiteP0) as vencidas,
             min(criado_em) as mais_antiga
      from caso_abuso_infantil
      where reportado_em is null or material_apagado_em is null
      """;

  private static final String SQL_FOTOS_VENCIDAS =
      """
      select count(*)
      from foto
      where estado = 'PENDENTE' and enviada_em < :limiteP1
      """;

  private static final String SQL_DENUNCIAS_PUBLICAS =
      """
      select motivo,
             count(*) filter (where criada_em < :limiteP0) as vencidas_p0,
             count(*) filter (where criada_em < :limiteP1) as vencidas_p1,
             count(*) filter (where criada_em < :limiteP2) as vencidas_p2,
             min(criada_em) as mais_antiga
      from denuncia_publica
      where situacao = 'PENDENTE'
      group by motivo
      """;

  private final JdbcClient jdbc;

  ResumoDaFilaJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  @Transactional(readOnly = true)
  public AgregadoDaFila resumir(PrazosDeModeracao prazos, Instant agora) {
    Objects.requireNonNull(prazos, "prazos");
    Objects.requireNonNull(agora, "agora");
    OffsetDateTime limiteP0 = utc(agora.minus(prazos.p0()));
    OffsetDateTime limiteP1 = utc(agora.minus(prazos.p1()));
    OffsetDateTime limiteP2 = utc(agora.minus(prazos.p2()));

    int p0 = 0;
    int p1 = 0;
    int p2 = 0;
    int vencidasInternas = 0;
    Instant maisAntiga = null;
    Instant proximoPrazo = null;

    List<GrupoDenuncia> gruposDenuncia =
        jdbc.sql(SQL_DENUNCIAS)
            .param("limiteP0", limiteP0)
            .param("limiteP1", limiteP1)
            .param("limiteP2", limiteP2)
            .query((rs, _) ->
                new GrupoDenuncia(
                    MotivoDenuncia.valueOf(rs.getString("motivo")),
                    OrigemDenuncia.valueOf(rs.getString("origem")),
                    rs.getInt("total"),
                    rs.getInt("vencidas_p0"),
                    rs.getInt("vencidas_p1"),
                    rs.getInt("vencidas_p2"),
                    rs.getObject("mais_antiga", OffsetDateTime.class).toInstant()))
            .list();

    for (GrupoDenuncia grupo : gruposDenuncia) {
      Severidade severidade = Severidade.de(grupo.motivo(), grupo.origem());
      switch (severidade) {
        case P0 -> {
          p0 += grupo.total();
          vencidasInternas += grupo.vencidasP0();
        }
        case P1 -> {
          p1 += grupo.total();
          vencidasInternas += grupo.vencidasP1();
        }
        case P2 -> {
          p2 += grupo.total();
          vencidasInternas += grupo.vencidasP2();
        }
      }
      maisAntiga = menor(maisAntiga, grupo.maisAntiga());
      proximoPrazo = menor(proximoPrazo, prazos.prazo(severidade, grupo.maisAntiga()));
    }

    GrupoSimples recursos =
        jdbc.sql(SQL_RECURSOS)
            .param("limiteP2", limiteP2)
            .query((rs, _) -> {
              OffsetDateTime ts = rs.getObject("mais_antiga", OffsetDateTime.class);
              return new GrupoSimples(
                  rs.getInt("total"), rs.getInt("vencidas"), ts == null ? null : ts.toInstant());
            })
            .single();
    vencidasInternas += recursos.vencidas();
    if (recursos.maisAntiga() != null) {
      maisAntiga = menor(maisAntiga, recursos.maisAntiga());
      proximoPrazo = menor(proximoPrazo, prazos.prazoDoRecurso(recursos.maisAntiga()));
    }

    GrupoSimples casos =
        jdbc.sql(SQL_CASOS_ABUSO)
            .param("limiteP0", limiteP0)
            .query((rs, _) -> {
              OffsetDateTime ts = rs.getObject("mais_antiga", OffsetDateTime.class);
              return new GrupoSimples(
                  rs.getInt("total"), rs.getInt("vencidas"), ts == null ? null : ts.toInstant());
            })
            .single();
    vencidasInternas += casos.vencidas();
    if (casos.maisAntiga() != null) {
      maisAntiga = menor(maisAntiga, casos.maisAntiga());
      proximoPrazo = menor(proximoPrazo, prazos.prazo(Severidade.P0, casos.maisAntiga()));
    }

    int fotosVencidas =
        Math.toIntExact(
            jdbc.sql(SQL_FOTOS_VENCIDAS).param("limiteP1", limiteP1).query(Long.class).single());

    int denunciasPublicasVencidas = 0;
    Instant proximoPrazoDenunciaPublica = null;
    List<GrupoDenunciaPublica> gruposPublicas =
        jdbc.sql(SQL_DENUNCIAS_PUBLICAS)
            .param("limiteP0", limiteP0)
            .param("limiteP1", limiteP1)
            .param("limiteP2", limiteP2)
            .query((rs, _) ->
                new GrupoDenunciaPublica(
                    rs.getString("motivo"),
                    rs.getInt("vencidas_p0"),
                    rs.getInt("vencidas_p1"),
                    rs.getInt("vencidas_p2"),
                    rs.getObject("mais_antiga", OffsetDateTime.class).toInstant()))
            .list();
    for (GrupoDenunciaPublica grupo : gruposPublicas) {
      Severidade severidade = Severidade.daDenunciaPublica(grupo.motivo());
      denunciasPublicasVencidas +=
          switch (severidade) {
            case P0 -> grupo.vencidasP0();
            case P1 -> grupo.vencidasP1();
            case P2 -> grupo.vencidasP2();
          };
      proximoPrazoDenunciaPublica =
          menor(proximoPrazoDenunciaPublica, prazos.prazo(severidade, grupo.maisAntiga()));
    }

    return new AgregadoDaFila(
        p0,
        p1,
        p2,
        recursos.total(),
        casos.total(),
        fotosVencidas,
        denunciasPublicasVencidas,
        vencidasInternas,
        Optional.ofNullable(maisAntiga),
        Optional.ofNullable(proximoPrazo),
        Optional.ofNullable(proximoPrazoDenunciaPublica));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Instant> ultimoAlerta(String motivo) {
    Objects.requireNonNull(motivo, "motivo");
    return jdbc.sql("select max(enviado_em) from alerta_fila where motivo = :motivo")
        .param("motivo", motivo)
        .query((rs, _) -> {
          OffsetDateTime ts = rs.getObject(1, OffsetDateTime.class);
          return ts == null ? null : ts.toInstant();
        })
        .optional()
        .flatMap(Optional::ofNullable);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean existeUrgenteCriadaApos(Optional<Instant> depoisDe) {
    Objects.requireNonNull(depoisDe, "depoisDe");
    if (depoisDe.isEmpty()) {
      return Boolean.TRUE.equals(
          jdbc.sql(
                  """
                  select exists (
                    select 1 from denuncia
                    where situacao = 'PENDENTE' and motivo = 'PARECE_MENOR'
                  ) or exists (
                    select 1 from caso_abuso_infantil
                    where reportado_em is null
                  )
                  """)
              .query(Boolean.class)
              .single());
    }
    return Boolean.TRUE.equals(
        jdbc.sql(
                """
                select exists (
                  select 1 from denuncia
                  where situacao = 'PENDENTE' and motivo = 'PARECE_MENOR' and criada_em > :depoisDe
                ) or exists (
                  select 1 from caso_abuso_infantil
                  where reportado_em is null and criado_em > :depoisDe
                )
                """)
            .param("depoisDe", utc(depoisDe.get()))
            .query(Boolean.class)
            .single());
  }

  @Override
  public boolean registrarAlerta(Instant janela, String motivo, Instant enviadoEm) {
    Objects.requireNonNull(janela, "janela");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(enviadoEm, "enviadoEm");
    return jdbc.sql(
                """
                insert into alerta_fila (janela, motivo, enviado_em)
                values (:janela, :motivo, :enviadoEm)
                on conflict (janela, motivo) do nothing
                """)
            .param("janela", utc(janela))
            .param("motivo", motivo)
            .param("enviadoEm", utc(enviadoEm))
            .update()
        > 0;
  }

  private static @Nullable Instant menor(@Nullable Instant atual, @Nullable Instant candidato) {
    if (candidato == null) {
      return atual;
    }
    if (atual == null || candidato.isBefore(atual)) {
      return candidato;
    }
    return atual;
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }

  private record GrupoDenuncia(
      MotivoDenuncia motivo,
      OrigemDenuncia origem,
      int total,
      int vencidasP0,
      int vencidasP1,
      int vencidasP2,
      Instant maisAntiga) {}

  private record GrupoSimples(int total, int vencidas, @Nullable Instant maisAntiga) {}

  private record GrupoDenunciaPublica(
      String motivo, int vencidasP0, int vencidasP1, int vencidasP2, Instant maisAntiga) {}
}
