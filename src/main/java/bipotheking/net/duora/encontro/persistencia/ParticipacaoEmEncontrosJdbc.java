package bipotheking.net.duora.encontro.persistencia;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.ParticipacaoEmEncontros;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Leitura JDBC de participação efetiva e encerramento do encontro ({@code V80}). */
@Repository
class ParticipacaoEmEncontrosJdbc implements ParticipacaoEmEncontros {

  private final JdbcClient jdbc;

  ParticipacaoEmEncontrosJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Instant> encerradoEmSeParticipou(String encontroId, ContaId conta) {
    Objects.requireNonNull(conta, "conta");
    UUID id = uuidOpcional(encontroId);
    if (id == null) {
      return Optional.empty();
    }
    return jdbc.sql(
            """
            select e.encerrado_em
            from encontro e
            join participante_encontro p on p.encontro_id = e.id
            where e.id = :encontroId
              and p.conta_id = :contaId
              and e.encerrado_em is not null
              and p.chegou_em is not null
            """)
        .param("encontroId", id)
        .param("contaId", conta.valor())
        .query((rs, _) -> {
          OffsetDateTime encerrado = rs.getObject("encerrado_em", OffsetDateTime.class);
          return encerrado == null ? null : encerrado.toInstant();
        })
        .optional()
        .flatMap(Optional::ofNullable);
  }

  private static @Nullable UUID uuidOpcional(@Nullable String valor) {
    if (valor == null) {
      return null;
    }
    try {
      return UUID.fromString(valor);
    } catch (IllegalArgumentException _) {
      return null;
    }
  }
}
