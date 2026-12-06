package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.CodigoConexao;
import bipotheking.net.duora.conexao.LocalizacaoDeMensagemParaDenuncia;
import bipotheking.net.duora.conexao.dominio.MensagemDaConexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeMensagensDaConexao;
import bipotheking.net.duora.conexao.dominio.TipoDeMensagemDaConexao;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.web.CodigoWeb;
import jakarta.persistence.EntityManager;
import java.io.Serial;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.query.NativeQuery;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** SQL parametrizado pelo dono JPA da tabela, sem carregar ou mesclar grafos do legado. */
@Repository
class RepositorioDeMensagensDaConexaoJpa implements RepositorioDeMensagensDaConexao {

  private static final String SELECAO_AUTORIZADA =
      """
      select m.* from mensagem_conexao m
      join conexao c on c.id = m.conexao_id
      join conta menor on menor.id = c.conta_menor and menor.estado = 'ATIVA'
      join conta maior on maior.id = c.conta_maior and maior.estado = 'ATIVA'
      where c.id = :conexao and :participante in (c.conta_menor,c.conta_maior)
        and c.desfeita_em is null
        and not exists (
          select 1 from bloqueio b
          where (b.quem = c.conta_menor and b.alvo = c.conta_maior)
             or (b.quem = c.conta_maior and b.alvo = c.conta_menor)
        )
      """;

  private static final String LOCALIZAR_DENUNCIA =
      """
      select m.conexao_id,m.autor from mensagem_conexao m
      join conexao c on c.id = m.conexao_id
      where m.id = :mensagem and m.autor <> :participante
        and :participante in (c.conta_menor,c.conta_maior)
        and (c.desfeita_em is null or c.desfeita_em >= :limite)
      """;

  static final String SQL_ULTIMAS = sqlDaPagina("", "desc");
  static final String SQL_ANTES = sqlDaPagina(" and fonte.seq < :cursor", "desc");
  static final String SQL_DEPOIS = sqlDaPagina(" and fonte.seq > :cursor", "asc");
  static final String SQL_POR_ENCONTRO =
      SELECAO_AUTORIZADA
          + " and m.tipo='CONVITE' and m.encontro_id=:encontro order by m.seq desc limit 1";

  private final EntityManager entityManager;

  RepositorioDeMensagensDaConexaoJpa(EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public MensagemDaConexao inserirTexto(
      UUID id, UUID conexaoId, ContaId autor, String texto, Instant criadaEm) {
    entityManager.flush();
    return admitir(
        consulta(
                """
                insert into mensagem_conexao(id,conexao_id,autor,tipo,texto,encontro_id,criada_em)
                select :id,:conexao,:autor,'TEXTO',:texto,null,:criadaEm
                where (select count(*) from mensagem_conexao recente
                       where recente.autor = :autor
                         and recente.admitida_em > statement_timestamp() - interval '10 seconds') < 10
                returning id,conexao_id,seq,autor,tipo,texto,encontro_id,criada_em
                """)
            .setParameter("id", id)
            .setParameter("conexao", conexaoId)
            .setParameter("autor", autor.valor())
            .setParameter("texto", texto)
            .setParameter("criadaEm", criadaEm));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public MensagemDaConexao inserirConvite(
      UUID id, UUID conexaoId, ContaId autor, String encontroId, Instant criadaEm) {
    UUID encontro = UUID.fromString(encontroId);
    entityManager.flush();
    return admitir(
        consulta(
                """
                insert into mensagem_conexao(id,conexao_id,autor,tipo,texto,encontro_id,criada_em)
                select :id,:conexao,:autor,'CONVITE',null,:encontro,:criadaEm
                where (select count(*) from mensagem_conexao recente
                       where recente.autor = :autor
                         and recente.admitida_em > statement_timestamp() - interval '10 seconds') < 10
                returning id,conexao_id,seq,autor,tipo,texto,encontro_id,criada_em
                """)
            .setParameter("id", id)
            .setParameter("conexao", conexaoId)
            .setParameter("autor", autor.valor())
            .setParameter("encontro", encontro)
            .setParameter("criadaEm", criadaEm));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<MensagemDaConexao> porIdAutorizada(
      UUID id, UUID conexaoId, ContaId participante) {
    return consulta(SELECAO_AUTORIZADA + " and m.id = :mensagem")
        .setParameter("conexao", conexaoId)
        .setParameter("participante", participante.valor())
        .setParameter("mensagem", id)
        .getResultList()
        .stream()
        .findFirst()
        .map(MensagemConexaoEntity::paraDominio);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<MensagemDaConexao> porEncontroAutorizada(
      UUID conexaoId, String encontroId, ContaId participante) {
    UUID encontro;
    try {
      encontro = UUID.fromString(encontroId);
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
    return consulta(SQL_POR_ENCONTRO)
        .setParameter("conexao", conexaoId)
        .setParameter("participante", participante.valor())
        .setParameter("encontro", encontro)
        .getResultList()
        .stream()
        .findFirst()
        .map(MensagemConexaoEntity::paraDominio);
  }

  @Override
  @Transactional(readOnly = true)
  public List<MensagemDaConexao> ultimas(UUID conexaoId, ContaId participante, int limite) {
    return pagina(conexaoId, participante, null, limite, SQL_ULTIMAS);
  }

  @Override
  @Transactional(readOnly = true)
  public List<MensagemDaConexao> antes(
      UUID conexaoId, ContaId participante, long seqExclusivo, int limite) {
    return pagina(conexaoId, participante, seqExclusivo, limite, SQL_ANTES);
  }

  @Override
  @Transactional(readOnly = true)
  public List<MensagemDaConexao> depois(
      UUID conexaoId, ContaId participante, long seqExclusivo, int limite) {
    return pagina(conexaoId, participante, seqExclusivo, limite, SQL_DEPOIS);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<LocalizacaoDeMensagemParaDenuncia> localizarParaDenuncia(
      UUID mensagemId, ContaId participante, Instant limite) {
    return entityManager
        .unwrap(Session.class)
        .createNativeQuery(LOCALIZAR_DENUNCIA, Object[].class)
        .setParameter("mensagem", mensagemId)
        .setParameter("participante", participante.valor())
        .setParameter("limite", limite)
        .getResultList()
        .stream()
        .findFirst()
        .map(linha ->
            new LocalizacaoDeMensagemParaDenuncia((UUID) linha[0], new ContaId((UUID) linha[1])));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<MensagemDaConexao> porIdParaDenunciaParaAtualizar(
      UUID mensagemId, ContaId participante, Instant limite) {
    Optional<LocalizacaoDeMensagemParaDenuncia> preliminar =
        localizarParaDenuncia(mensagemId, participante, limite);
    if (preliminar.isEmpty()) {
      return Optional.empty();
    }
    UUID conexaoId = preliminar.get().conexaoId();
    List<UUID> travadas =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                """
                select c.id from conexao c where c.id = :conexao
                  and :participante in (c.conta_menor,c.conta_maior) for update
                """,
                UUID.class)
            .setParameter("conexao", conexaoId)
            .setParameter("participante", participante.valor())
            .getResultList();
    if (travadas.isEmpty()) {
      return Optional.empty();
    }
    // Outro comando, depois da espera por C: a retenção pode ter removido a fonte enquanto
    // esperávamos.
    return consulta(
            """
            select m.* from mensagem_conexao m
            join conexao c on c.id = m.conexao_id
            join conta participante on participante.id = :participante and participante.estado = 'ATIVA'
            where m.id = :mensagem and c.id = :conexao and m.autor <> :participante
              and :participante in (c.conta_menor,c.conta_maior)
              and (c.desfeita_em is null or c.desfeita_em >= :limite)
            """)
        .setParameter("mensagem", mensagemId)
        .setParameter("conexao", conexaoId)
        .setParameter("participante", participante.valor())
        .setParameter("limite", limite)
        .getResultList()
        .stream()
        .findFirst()
        .map(MensagemConexaoEntity::paraDominio);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<MensagemDaConexao> porIdParaModeracao(UUID mensagemId, ContaId autor) {
    return consulta(
            "select m.* from mensagem_conexao m where m.id = :mensagem and m.autor = :autor")
        .setParameter("mensagem", mensagemId)
        .setParameter("autor", autor.valor())
        .getResultList()
        .stream()
        .findFirst()
        .map(MensagemConexaoEntity::paraDominio);
  }

  @Override
  @Transactional(readOnly = true)
  public List<MensagemDaConexao> ultimasDoAutorParaModeracao(
      UUID conexaoId, ContaId autor, int limite) {
    if (limite < 1) {
      throw new IllegalArgumentException("limite deve ser positivo");
    }
    return consulta(
            """
            select m.* from mensagem_conexao m
            where m.conexao_id = :conexao and m.autor = :autor
            order by m.seq desc
            limit :limite
            """)
        .setParameter("conexao", conexaoId)
        .setParameter("autor", autor.valor())
        .setParameter("limite", limite)
        .getResultList()
        .stream()
        .map(MensagemConexaoEntity::paraDominio)
        .toList();
  }

  private List<MensagemDaConexao> pagina(
      UUID conexaoId, ContaId participante, @Nullable Long cursor, int limite, String sql) {
    if ((cursor != null && cursor < 0) || limite < 1 || limite > 100) {
      throw new IllegalArgumentException("Cursor ou tamanho da página inválidos");
    }
    NativeQuery<Object[]> consulta =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(sql, Object[].class)
            .addScalar("mensagem_id", UUID.class)
            .addScalar("conexao_id", UUID.class)
            .addScalar("seq", Long.class)
            .addScalar("autor", UUID.class)
            .addScalar("tipo", String.class)
            .addScalar("texto", String.class)
            .addScalar("encontro_id", UUID.class)
            .addScalar("criada_em", Instant.class)
            .addSynchronizedEntityClass(MensagemConexaoEntity.class)
            .setParameter("conexao", conexaoId)
            .setParameter("participante", participante.valor())
            .setParameter("limite", limite);
    if (cursor != null) {
      consulta.setParameter("cursor", cursor);
    }
    List<Object[]> linhas = consulta.getResultList();
    if (linhas.isEmpty()) {
      throw CodigoConexao.CONEXAO_INEXISTENTE.erro();
    }
    // O LEFT JOIN preserva uma linha da conexão autorizada mesmo sem mensagens na página.
    return linhas.stream()
        .filter(linha -> linha[0] != null)
        .map(linha ->
            new MensagemDaConexao(
                (UUID) linha[0],
                (UUID) linha[1],
                (Long) linha[2],
                new ContaId((UUID) linha[3]),
                TipoDeMensagemDaConexao.valueOf((String) linha[4]),
                Optional.ofNullable((String) linha[5]),
                Optional.ofNullable((UUID) linha[6]).map(UUID::toString),
                (Instant) linha[7]))
        .toList();
  }

  private static String sqlDaPagina(String cursor, String ordem) {
    return """
    select m.id as mensagem_id, m.conexao_id as conexao_id, m.seq as seq, m.autor as autor,
      m.tipo as tipo, m.texto as texto, m.encontro_id as encontro_id, m.criada_em as criada_em
    from conexao c
    join conta menor on menor.id = c.conta_menor and menor.estado = 'ATIVA'
    join conta maior on maior.id = c.conta_maior and maior.estado = 'ATIVA'
    left join lateral (
      select fonte.id,fonte.conexao_id,fonte.seq,fonte.autor,fonte.tipo,fonte.texto,
        fonte.encontro_id,fonte.criada_em
      from mensagem_conexao fonte where fonte.conexao_id = c.id
    """
        + cursor
        + " order by fonte.seq "
        + ordem
        + " limit :limite\n) m on true\n"
        + """
        where c.id = :conexao and :participante in (c.conta_menor,c.conta_maior)
          and c.desfeita_em is null
          and not exists (
            select 1 from bloqueio b
            where (b.quem = c.conta_menor and b.alvo = c.conta_maior)
               or (b.quem = c.conta_maior and b.alvo = c.conta_menor))
        order by m.seq
        """
        + ordem;
  }

  private NativeQuery<MensagemConexaoEntity> consulta(String sql) {
    return entityManager
        .unwrap(Session.class)
        .createNativeQuery(sql, MensagemConexaoEntity.class)
        .addSynchronizedEntityClass(MensagemConexaoEntity.class);
  }

  /** A guarda A do autor serializa a contagem e o INSERT, inclusive entre instâncias. */
  private static MensagemDaConexao admitir(NativeQuery<MensagemConexaoEntity> insercao) {
    return insercao.getResultList().stream()
        .findFirst()
        .map(MensagemConexaoEntity::paraDominio)
        .orElseThrow(LimiteGlobalDeMensagens::new);
  }

  private static final class LimiteGlobalDeMensagens extends ErroDeNegocio {
    @Serial private static final long serialVersionUID = 1L;

    LimiteGlobalDeMensagens() {
      super(
          CodigoWeb.LIMITE_DE_TAXA,
          "Muitas mensagens. Tente de novo em alguns segundos.",
          Map.of(),
          Duration.ofSeconds(10));
    }
  }
}
