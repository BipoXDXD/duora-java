package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.ConteudoParaRevisao;
import bipotheking.net.duora.moderacao.ItemRevisado;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.RepositorioDeFilaDeDenuncias;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import bipotheking.net.duora.moderacao.dominio.OrigemDenuncia;
import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import bipotheking.net.duora.texto.Links;
import bipotheking.net.duora.texto.SegmentoVisao;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leituras da fila pendente (usando o índice parcial {@code denuncia_pendente_idx}) e do detalhe
 * unificado de evidências ({@code V120} + {@code V102} + {@code V107}).
 */
@Repository
class FilaDeDenunciasJdbc implements RepositorioDeFilaDeDenuncias {

  private static final String SQL_PENDENTES =
      """
      select d.id, d.motivo, d.origem, d.denunciado, d.contexto_tipo, d.criada_em
      from denuncia d
      where d.situacao = 'PENDENTE'
      order by (d.criada_em + case
        when d.motivo = 'PARECE_MENOR' then (:p0Ms * interval '1 millisecond')
        when d.origem = 'TRIAGEM' or d.motivo in ('IMAGEM_SENSIVEL', 'ASSEDIO')
          then (:p1Ms * interval '1 millisecond')
        else (:p2Ms * interval '1 millisecond')
      end) asc, d.id asc
      limit :limite offset :offset
      """;

  private static final String SQL_DETALHE =
      """
      select d.id, d.motivo, d.origem, d.detalhe, d.denunciante, d.denunciado,
             d.contexto_tipo, d.criada_em,
             (select count(*) from denuncia o
              where o.denunciado = d.denunciado
                and o.situacao = 'PENDENTE'
                and o.id <> d.id) as outras_pendentes,
             cv.duracao_ms as clipe_duracao_ms,
             ed.disponivel as ed_disponivel,
             ed.contexto as ed_contexto,
             ed.cenario as ed_cenario,
             ed.itens::text as ed_itens,
             emc.mensagem_id as emc_mensagem_id,
             emc.tipo as emc_tipo,
             emc.texto as emc_texto,
             emc.criada_em as emc_criada_em
      from denuncia d
      left join clipe_de_voz cv on cv.denuncia_id = d.id
      left join evidencia_denuncia ed on ed.denuncia_id = d.id
      left join evidencia_mensagem_conexao emc on emc.denuncia_id = d.id
      where d.id = :id
      """;

  private final JdbcClient jdbc;
  private final ItensDeEvidenciaJson codec;

  FilaDeDenunciasJdbc(JdbcClient jdbc, ItensDeEvidenciaJson codec) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.codec = Objects.requireNonNull(codec, "codec");
  }

  @Override
  @Transactional(readOnly = true)
  public List<LinhaPendente> pendentes(PrazosDeModeracao prazos, int offset, int limite) {
    return jdbc.sql(SQL_PENDENTES)
        .param("p0Ms", prazos.p0().toMillis())
        .param("p1Ms", prazos.p1().toMillis())
        .param("p2Ms", prazos.p2().toMillis())
        .param("limite", limite)
        .param("offset", offset)
        .query(FilaDeDenunciasJdbc::linhaPendente)
        .list();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<LinhaDetalhe> detalhe(UUID id) {
    return jdbc.sql(SQL_DETALHE).param("id", id).query(this::linhaDetalhe).optional();
  }

  @Override
  @Transactional(readOnly = true)
  public boolean imagemPertenceADenuncia(UUID denunciaId, UUID imagemId) {
    Optional<String> itensJson =
        jdbc.sql("select itens::text from evidencia_denuncia where denuncia_id = :id")
            .param("id", denunciaId)
            .query(String.class)
            .optional();
    if (itensJson.isEmpty()) {
      return false;
    }
    return codec.ler(itensJson.get()).stream()
        .anyMatch(item -> item.imagemId().filter(imagemId::equals).isPresent());
  }

  private static LinhaPendente linhaPendente(ResultSet rs, int numero) throws SQLException {
    return new LinhaPendente(
        rs.getObject("id", UUID.class),
        MotivoDenuncia.valueOf(rs.getString("motivo")),
        OrigemDenuncia.valueOf(rs.getString("origem")),
        new ContaId(rs.getObject("denunciado", UUID.class)),
        TipoDeContextoDenuncia.valueOf(rs.getString("contexto_tipo")),
        rs.getObject("criada_em", OffsetDateTime.class).toInstant());
  }

  private LinhaDetalhe linhaDetalhe(ResultSet rs, int numero) throws SQLException {
    UUID denunciante = rs.getObject("denunciante", UUID.class);
    Integer clipeDuracaoMs = rs.getObject("clipe_duracao_ms", Integer.class);
    TipoDeContextoDenuncia contextoTipo =
        TipoDeContextoDenuncia.valueOf(rs.getString("contexto_tipo"));
    Optional<ConteudoParaRevisao> evidencia = lerEvidencia(rs, contextoTipo);
    return new LinhaDetalhe(
        rs.getObject("id", UUID.class),
        MotivoDenuncia.valueOf(rs.getString("motivo")),
        OrigemDenuncia.valueOf(rs.getString("origem")),
        Optional.ofNullable(rs.getString("detalhe")),
        Optional.ofNullable(denunciante).map(ContaId::new),
        new ContaId(rs.getObject("denunciado", UUID.class)),
        contextoTipo,
        rs.getObject("criada_em", OffsetDateTime.class).toInstant(),
        rs.getInt("outras_pendentes"),
        Optional.ofNullable(clipeDuracaoMs),
        evidencia);
  }

  private Optional<ConteudoParaRevisao> lerEvidencia(
      ResultSet rs, TipoDeContextoDenuncia contextoTipo) throws SQLException {
    String edContexto = rs.getString("ed_contexto");
    if (edContexto != null) {
      boolean disponivel = rs.getBoolean("ed_disponivel");
      Optional<String> cenario = Optional.ofNullable(rs.getString("ed_cenario"));
      String itensJson = rs.getString("ed_itens");
      List<ItemRevisado> itens = itensJson == null ? List.of() : codec.ler(itensJson);
      return Optional.of(new ConteudoParaRevisao(disponivel, edContexto, cenario, itens));
    }
    UUID emcMensagemId = rs.getObject("emc_mensagem_id", UUID.class);
    if (emcMensagemId != null && contextoTipo == TipoDeContextoDenuncia.MENSAGEM_CONEXAO) {
      String tipo = rs.getString("emc_tipo");
      String texto = rs.getString("emc_texto");
      Instant criadaEm = rs.getObject("emc_criada_em", OffsetDateTime.class).toInstant();
      List<SegmentoVisao> segmentos =
          texto == null
              ? List.of()
              : Links.segmentar(texto).stream().map(SegmentoVisao::de).toList();
      ItemRevisado item =
          new ItemRevisado(emcMensagemId, tipo, segmentos, Optional.empty(), criadaEm);
      return Optional.of(
          new ConteudoParaRevisao(true, "Mensagem na conversa", Optional.empty(), List.of(item)));
    }
    return Optional.empty();
  }
}
