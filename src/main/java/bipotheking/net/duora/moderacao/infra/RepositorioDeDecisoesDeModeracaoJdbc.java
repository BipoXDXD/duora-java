package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.ItemRevisado;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDecisoesDeModeracao;
import bipotheking.net.duora.moderacao.dominio.SituacaoDenuncia;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Consultas e mutações JDBC auxiliares para {@code Moderacao.executar}. */
@Repository
class RepositorioDeDecisoesDeModeracaoJdbc implements RepositorioDeDecisoesDeModeracao {

  private final JdbcClient jdbc;
  private final ItensDeEvidenciaJson codec;

  RepositorioDeDecisoesDeModeracaoJdbc(JdbcClient jdbc, ItensDeEvidenciaJson codec) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.codec = Objects.requireNonNull(codec, "codec");
  }

  @Override
  public Optional<DenunciaParaDecisao> buscarDenuncia(UUID denunciaId) {
    return jdbc.sql(
            """
            select id, denunciado, motivo, situacao, contexto_tipo, contexto_ref
            from denuncia
            where id = :id
            """)
        .param("id", denunciaId)
        .query((rs, _) ->
            new DenunciaParaDecisao(
                rs.getObject("id", UUID.class),
                new ContaId(rs.getObject("denunciado", UUID.class)),
                MotivoDenuncia.valueOf(rs.getString("motivo")),
                SituacaoDenuncia.valueOf(rs.getString("situacao")),
                TipoDeContextoDenuncia.valueOf(rs.getString("contexto_tipo")),
                rs.getString("contexto_ref")))
        .optional();
  }

  @Override
  public boolean resolverDenunciaPendente(
      UUID denunciaId, SituacaoDenuncia situacao, ContaId admin, Instant agora) {
    return jdbc.sql(
                """
                update denuncia
                set situacao = :situacao,
                    resolvida_em = :agora,
                    resolvida_por = :admin,
                    versao = versao + 1
                where id = :id
                  and situacao = 'PENDENTE'
                """)
            .param("situacao", situacao.name())
            .param("agora", OffsetDateTime.ofInstant(agora, ZoneOffset.UTC))
            .param("admin", admin.valor())
            .param("id", denunciaId)
            .update()
        == 1;
  }

  @Override
  public boolean existeOutraPareceMenorPendente(ContaId denunciado) {
    return Boolean.TRUE.equals(
        jdbc.sql(
                """
                select exists (
                  select 1
                  from denuncia
                  where denunciado = :denunciado
                    and motivo = 'PARECE_MENOR'
                    and situacao = 'PENDENTE'
                )
                """)
            .param("denunciado", denunciado.valor())
            .query(Boolean.class)
            .single());
  }

  @Override
  public List<UUID> imagensDaEvidencia(UUID denunciaId) {
    Optional<String> itensJson =
        jdbc.sql("select itens::text from evidencia_denuncia where denuncia_id = :id")
            .param("id", denunciaId)
            .query(String.class)
            .optional();
    if (itensJson.isEmpty()) {
      return List.of();
    }
    return codec.ler(itensJson.get()).stream()
        .map(ItemRevisado::imagemId)
        .flatMap(Optional::stream)
        .distinct()
        .toList();
  }

  @Override
  public void marcarBanimentoRevertido(ContaId contaId, Instant agora) {
    jdbc.sql(
            """
            update banimento
            set revertido_em = :agora
            where conta_id = :contaId
              and revertido_em is null
            """)
        .param("agora", OffsetDateTime.ofInstant(agora, ZoneOffset.UTC))
        .param("contaId", contaId.valor())
        .update();
  }
}
