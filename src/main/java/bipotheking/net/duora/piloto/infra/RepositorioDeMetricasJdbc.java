package bipotheking.net.duora.piloto.infra;

import bipotheking.net.duora.piloto.dominio.NomesDeMetricas;
import bipotheking.net.duora.piloto.dominio.RepositorioDeMetricas;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Persistência JDBC de {@code metrica_diaria} ({@code V142}). */
@Repository
class RepositorioDeMetricasJdbc implements RepositorioDeMetricas {

  private final JdbcClient jdbc;

  RepositorioDeMetricasJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public void gravar(LocalDate dia, Map<String, Long> valores, Instant calculadaEm) {
    Objects.requireNonNull(dia, "dia");
    Objects.requireNonNull(valores, "valores");
    Objects.requireNonNull(calculadaEm, "calculadaEm");
    OffsetDateTime quando = OffsetDateTime.ofInstant(calculadaEm, ZoneOffset.UTC);
    for (Map.Entry<String, Long> entrada : valores.entrySet()) {
      jdbc.sql(
              """
              insert into metrica_diaria (dia, nome, valor, calculada_em)
              values (:dia, :nome, :valor, :calculadaEm)
              on conflict (dia, nome) do update
                set valor = excluded.valor,
                    calculada_em = excluded.calculada_em
              """)
          .param("dia", dia)
          .param("nome", entrada.getKey())
          .param("valor", entrada.getValue())
          .param("calculadaEm", quando)
          .update();
    }
  }

  @Override
  public Map<LocalDate, Map<String, Long>> ler(LocalDate de, LocalDate ate) {
    Objects.requireNonNull(de, "de");
    Objects.requireNonNull(ate, "ate");
    Map<LocalDate, Map<String, Long>> porDia = new LinkedHashMap<>();
    jdbc.sql(
            """
            select dia, nome, valor
            from metrica_diaria
            where dia >= :de
              and dia <= :ate
            order by dia asc, nome asc
            """)
        .param("de", de)
        .param("ate", ate)
        .query((rs, _) -> {
          LocalDate dia = rs.getObject("dia", LocalDate.class);
          String nome = rs.getString("nome");
          long valor = rs.getLong("valor");
          porDia.computeIfAbsent(dia, _ -> new LinkedHashMap<>()).put(nome, valor);
          return null;
        })
        .list();
    return porDia;
  }

  @Override
  public Map<String, Long> somarDesde(LocalDate inicio) {
    Objects.requireNonNull(inicio, "inicio");
    Map<String, Long> totais = new LinkedHashMap<>();
    jdbc.sql(
            """
            select nome,
                   case
                     when nome = :metricaMax then max(valor)::bigint
                     else sum(valor)::bigint
                   end as total
            from metrica_diaria
            where dia >= :inicio
            group by nome
            """)
        .param("metricaMax", NomesDeMetricas.ESPERA_VAGA_MAX_SEGUNDOS)
        .param("inicio", inicio)
        .query((rs, _) -> {
          totais.put(rs.getString("nome"), rs.getLong("total"));
          return null;
        })
        .list();
    return Map.copyOf(totais);
  }

  @Override
  public Optional<LocalDate> primeiroDia() {
    return jdbc.sql("select dia from metrica_diaria order by dia asc limit 1")
        .query(LocalDate.class)
        .optional();
  }

  @Override
  public boolean tentarTrava(String chave) {
    Objects.requireNonNull(chave, "chave");
    return Boolean.TRUE.equals(
        jdbc.sql("select pg_try_advisory_xact_lock(hashtext(:chave))")
            .param("chave", chave)
            .query(Boolean.class)
            .single());
  }
}
