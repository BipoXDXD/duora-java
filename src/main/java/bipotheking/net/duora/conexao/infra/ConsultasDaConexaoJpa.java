package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.ConexaoResumo;
import bipotheking.net.duora.conexao.ConsultasDaConexao;
import bipotheking.net.duora.conexao.PerfilDaConexao;
import bipotheking.net.duora.conexao.TextosDaConexao;
import bipotheking.net.duora.conexao.dominio.Lembrete;
import bipotheking.net.duora.conexao.dominio.LembreteDeConversa;
import bipotheking.net.duora.conexao.dominio.UltimaMensagem;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.perfil.ConexaoParaFoto;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.perfil.Intencao;
import bipotheking.net.duora.perfil.Orientacao;
import bipotheking.net.duora.perfil.Pronomes;
import bipotheking.net.duora.perfil.UrlDaFoto;
import bipotheking.net.duora.web.Variante;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.Session;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** SQL de leitura do dono de conexão: uma linha por vínculo, sem grafos ORM do legado. */
@Repository
@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
class ConsultasDaConexaoJpa implements ConsultasDaConexao, ConexaoParaFoto {

  private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

  private static final String CONTAS_E_ACL =
      """
      join conta menor on menor.id = c.conta_menor and menor.estado = 'ATIVA'
      join conta maior on maior.id = c.conta_maior and maior.estado = 'ATIVA'
      """;

  private static final String PARTICIPACAO =
      """
      :conta in (c.conta_menor, c.conta_maior) and c.desfeita_em is null
      and not exists (
        select 1 from bloqueio b
        where (b.quem = c.conta_menor and b.alvo = c.conta_maior)
           or (b.quem = c.conta_maior and b.alvo = c.conta_menor))
      """;

  private static final String PARCEIRO =
      "case when c.conta_menor = :conta then c.conta_maior else c.conta_menor end";

  private static final String SQL_LISTAR_BASE =
      """
      select c.id as id, p.apelido as apelido, f.id as foto,
        coalesce(n.total, 0) as nao_lidas, u.criada_em as ultima_em,
        left(u.texto, 80) as ultima, u.tipo as ultimo_tipo,
        preferencia.oculta_em is not null as oculta, coalesce(preferencia.avisos, true) as avisos,
        c.criada_em as conexao_criada_em,u.autor as ultima_autor
      from conexao c
      """
          + CONTAS_E_ACL
          + "left join perfil p on p.conta_id = "
          + PARCEIRO
          + "\n"
          + "left join foto f on f.conta_id = "
          + PARCEIRO
          + " and f.estado = 'APROVADA'\n"
          + """
          left join preferencia_conversa preferencia
            on preferencia.conexao_id = c.id and preferencia.conta_id = :conta
          left join leitura_conexao l on l.conexao_id = c.id and l.conta_id = :conta
          left join lateral (
            select m.seq, m.criada_em, m.tipo, m.texto,m.autor from mensagem_conexao m
            where m.conexao_id = c.id order by m.seq desc limit 1
          ) u on true
          left join lateral (
            select count(*)::integer as total from mensagem_conexao m
            where m.conexao_id = c.id and m.autor <> :conta
              and m.seq > coalesce(l.ultima_lida_seq, 0)
          ) n on true
          where
          """
          + PARTICIPACAO;

  private static final String ORDEM_DA_LISTA =
      "order by u.seq desc nulls last, c.criada_em desc, c.id asc";

  static final String SQL_LISTAR =
      SQL_LISTAR_BASE + "and preferencia.oculta_em is null\n" + ORDEM_DA_LISTA;

  private static final String SQL_LISTAR_OCULTAS =
      SQL_LISTAR_BASE + "and preferencia.oculta_em is not null\n" + ORDEM_DA_LISTA;

  static final String SQL_PERFIL =
      """
      select p.apelido, extract(year from age(:hoje, outra.data_nascimento))::integer as idade,
        p.quer_amizade, p.quer_namoro, p.bio, f.id as foto,
        p.pronomes, p.descricao_pronomes, o.orientacao, o.descricao,
        exists (select 1 from verificacao_idade v where v.conta_id = outra.id) as verificado
      from conexao c
      """
          + CONTAS_E_ACL
          + "join conta outra on outra.id = "
          + PARCEIRO
          + "\n"
          + """
          join perfil p on p.conta_id = outra.id
          left join foto f on f.conta_id = outra.id and f.estado = 'APROVADA'
          left join orientacao o on o.conta_id = outra.id and o.mostrar
          where c.id = :conexao and
          """
          + PARTICIPACAO;

  private static final String SQL_FOTO =
      "select exists (select 1 from conexao c "
          + CONTAS_E_ACL
          + " where :titular in (c.conta_menor,c.conta_maior) and :titular <> :conta and "
          + PARTICIPACAO
          + ")";

  private final EntityManager entidades;
  private final Clock relogio;

  ConsultasDaConexaoJpa(EntityManager entidades, Clock relogio) {
    this.entidades = entidades;
    this.relogio = relogio;
  }

  @Override
  public List<ConexaoResumo> listar(ContaId conta, boolean ocultas, Idioma idioma) {
    return entidades
        .unwrap(Session.class)
        .createNativeQuery(ocultas ? SQL_LISTAR_OCULTAS : SQL_LISTAR, Object[].class)
        .addScalar("id", UUID.class)
        .addScalar("apelido", String.class)
        .addScalar("foto", UUID.class)
        .addScalar("nao_lidas", Integer.class)
        .addScalar("ultima_em", Instant.class)
        .addScalar("ultima", String.class)
        .addScalar("oculta", Boolean.class)
        .addScalar("avisos", Boolean.class)
        .addScalar("conexao_criada_em", Instant.class)
        .addScalar("ultima_autor", UUID.class)
        .addScalar("ultimo_tipo", String.class)
        .setParameter("conta", conta.valor())
        .getResultList()
        .stream()
        .map(linha ->
            new ConexaoResumo(
                (UUID) linha[0],
                linha[1] == null ? TextosDaConexao.SEM_APELIDO.em(idioma) : (String) linha[1],
                foto(linha[2]),
                (Integer) linha[3],
                (Instant) linha[4],
                "CONVITE".equals(linha[10])
                    ? TextosDaConexao.CONVITE.em(idioma)
                    : (String) linha[5],
                (Boolean) linha[6],
                (Boolean) linha[7],
                new LembreteDeConversa()
                    .pendencia(
                        (Instant) linha[8],
                        linha[9] == null
                            ? Optional.empty()
                            : Optional.of(
                                new UltimaMensagem(
                                    new ContaId((UUID) linha[9]), (Instant) linha[4])),
                        conta,
                        relogio.instant())
                    .map(Enum::name)
                    .orElse(null)))
        .toList();
  }

  @Override
  public Optional<Lembrete> lembrete(UUID conexaoId, ContaId participante) {
    return entidades
        .unwrap(Session.class)
        .createNativeQuery(
            """
            select c.criada_em as conexao_criada,ultima.autor as autor,ultima.criada_em as ultima_em
            from conexao c
            """
                + CONTAS_E_ACL
                + """
                left join lateral(select m.autor,m.criada_em from mensagem_conexao m
                  where m.conexao_id = c.id order by m.seq desc limit 1) ultima on true
                where c.id = :conexao and
                """
                + PARTICIPACAO,
            Object[].class)
        .addScalar("conexao_criada", Instant.class)
        .addScalar("autor", UUID.class)
        .addScalar("ultima_em", Instant.class)
        .setParameter("conexao", conexaoId)
        .setParameter("conta", participante.valor())
        .getResultList()
        .stream()
        .findFirst()
        .flatMap(l ->
            new LembreteDeConversa()
                .pendencia(
                    (Instant) l[0],
                    l[1] == null
                        ? Optional.empty()
                        : Optional.of(new UltimaMensagem(new ContaId((UUID) l[1]), (Instant) l[2])),
                    participante,
                    relogio.instant()));
  }

  @Override
  public Optional<PerfilDaConexao> perfil(UUID conexaoId, ContaId participante, Idioma idioma) {
    return entidades
        .unwrap(Session.class)
        .createNativeQuery(SQL_PERFIL, Object[].class)
        .setParameter("conexao", conexaoId)
        .setParameter("conta", participante.valor())
        .setParameter("hoje", LocalDate.ofInstant(relogio.instant(), FUSO))
        .getResultList()
        .stream()
        .findFirst()
        .map(linha -> perfil(linha, idioma));
  }

  @Override
  public boolean ativaEntre(ContaId quemVe, ContaId titular) {
    return entidades
        .unwrap(Session.class)
        .createNativeQuery(SQL_FOTO, Boolean.class)
        .setParameter("conta", quemVe.valor())
        .setParameter("titular", titular.valor())
        .getSingleResult();
  }

  private static PerfilDaConexao perfil(Object[] linha, Idioma idioma) {
    EnumSet<Intencao> intencao = EnumSet.noneOf(Intencao.class);
    if ((Boolean) linha[2]) {
      intencao.add(Intencao.AMIZADE);
    }
    if ((Boolean) linha[3]) {
      intencao.add(Intencao.NAMORO);
    }
    @Nullable String pronomes = (String) linha[6];
    @Nullable String orientacao = (String) linha[8];
    return new PerfilDaConexao(
        (String) linha[0],
        ((Number) linha[1]).intValue(),
        intencao,
        (String) linha[4],
        foto(linha[5]),
        pronomes == null
            ? null
            : pronomes.equals("OUTROS")
                ? (String) linha[7]
                : Pronomes.valueOf(pronomes).rotulo().em(idioma),
        orientacao == null
            ? null
            : orientacao.equals("OUTRA")
                ? (String) linha[9]
                : Orientacao.valueOf(orientacao).rotulo().em(idioma),
        (Boolean) linha[10]);
  }

  private static @Nullable String foto(@Nullable Object id) {
    return id == null ? null : UrlDaFoto.de(new FotoId((UUID) id), Variante.NITIDA);
  }
}
