package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.RepositorioDeAuditoria;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Inserção e leitura keyset sobre a tabela somente-inclusão {@code acao_admin}. */
@Repository
class AuditoriaJdbc implements RepositorioDeAuditoria {

  private static final String SQL_INICIAL =
      """
      select seq, admin, tipo, alvo_conta, alvo_ref, nota, criada_em
      from acao_admin
      order by seq desc
      limit :limite
      """;

  private static final String SQL_ANTES_DE =
      """
      select seq, admin, tipo, alvo_conta, alvo_ref, nota, criada_em
      from acao_admin
      where seq < :antesDe
      order by seq desc
      limit :limite
      """;

  private final JdbcClient jdbc;

  AuditoriaJdbc(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void inserir(
      UUID id,
      ContaId admin,
      TipoDeAcao tipo,
      Optional<ContaId> alvo,
      Optional<String> referencia,
      Optional<Nota> nota,
      Instant criadaEm) {
    jdbc.sql(
            """
            insert into acao_admin (id, admin, tipo, alvo_conta, alvo_ref, nota, criada_em)
            values (:id, :admin, :tipo, :alvo, :ref, :nota, :criadaEm)
            """)
        .param("id", id)
        .param("admin", admin.valor())
        .param("tipo", tipo.name())
        .param("alvo", alvo.map(ContaId::valor).orElse(null), Types.OTHER)
        .param("ref", referencia.orElse(null), Types.VARCHAR)
        .param("nota", nota.map(Nota::valor).orElse(null), Types.VARCHAR)
        .param("criadaEm", OffsetDateTime.ofInstant(criadaEm, ZoneOffset.UTC))
        .update();
  }

  @Override
  @Transactional(readOnly = true)
  public List<LinhaDeAuditoria> listarAntesDe(Optional<Long> antesDeSeq, int limite) {
    if (antesDeSeq.isPresent()) {
      return jdbc.sql(SQL_ANTES_DE)
          .param("antesDe", antesDeSeq.get())
          .param("limite", limite)
          .query(AuditoriaJdbc::linha)
          .list();
    }
    return jdbc.sql(SQL_INICIAL).param("limite", limite).query(AuditoriaJdbc::linha).list();
  }

  private static LinhaDeAuditoria linha(ResultSet rs, int numero) throws SQLException {
    UUID alvo = rs.getObject("alvo_conta", UUID.class);
    return new LinhaDeAuditoria(
        rs.getLong("seq"),
        new ContaId(rs.getObject("admin", UUID.class)),
        TipoDeAcao.valueOf(rs.getString("tipo")),
        Optional.ofNullable(alvo).map(ContaId::new),
        Optional.ofNullable(rs.getString("alvo_ref")),
        Optional.ofNullable(rs.getString("nota")),
        rs.getObject("criada_em", OffsetDateTime.class).toInstant());
  }
}
