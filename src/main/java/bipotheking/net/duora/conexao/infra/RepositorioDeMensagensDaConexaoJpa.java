package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.LocalizacaoDeMensagemParaDenuncia;
import bipotheking.net.duora.conexao.dominio.MensagemDaConexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeMensagensDaConexao;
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
  public List<MensagemDaConexao> antes(
      UUID conexaoId, ContaId participante, long seqExclusivo, int limite) {
    return pagina(
        conexaoId,
        participante,
        seqExclusivo,
        limite,
        " and m.seq < :cursor order by m.seq desc limit :limite");
  }

  @Override
  @Transactional(readOnly = true)
  public List<MensagemDaConexao> depois(
      UUID conexaoId, ContaId participante, long seqExclusivo, int limite) {
    return pagina(
        conexaoId,
        participante,
        seqExclusivo,
        limite,
        " and m.seq > :cursor order by m.seq asc limit :limite");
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

  private List<MensagemDaConexao> pagina(
      UUID conexaoId, ContaId participante, long cursor, int limite, String ordem) {
    if (cursor < 0 || limite < 1 || limite > 100) {
      throw new IllegalArgumentException("Cursor ou tamanho da página inválidos");
    }
    return consulta(SELECAO_AUTORIZADA + ordem)
        .setParameter("conexao", conexaoId)
        .setParameter("participante", participante.valor())
        .setParameter("cursor", cursor)
        .setParameter("limite", limite)
        .getResultList()
        .stream()
        .map(MensagemConexaoEntity::paraDominio)
        .toList();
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
