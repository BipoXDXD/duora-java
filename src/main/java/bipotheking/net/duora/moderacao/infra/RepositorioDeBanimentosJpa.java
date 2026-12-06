package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeBanimentos;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RepositorioDeBanimentosJpa implements RepositorioDeBanimentos {

  private final BanimentoJpaRepository jpa;
  private final JdbcClient jdbc;

  RepositorioDeBanimentosJpa(BanimentoJpaRepository jpa, JdbcClient jdbc) {
    this.jpa = Objects.requireNonNull(jpa);
    this.jdbc = Objects.requireNonNull(jdbc);
  }

  @Override
  public void registrar(
      ContaId conta, MotivoBanimento motivo, Optional<UUID> denunciaId, ContaId admin, Instant em) {
    BanimentoEntity entidade = jpa.findById(conta.valor()).orElse(null);
    if (entidade == null) {
      entidade =
          new BanimentoEntity(
              conta.valor(), motivo.name(), denunciaId.orElse(null), admin.valor(), em, null);
    } else {
      entidade.atualizar(motivo.name(), denunciaId.orElse(null), admin.valor(), em);
    }
    jpa.saveAndFlush(entidade);
  }

  @Override
  public int encerrarDenunciasPendentes(
      ContaId alvo, Optional<UUID> excetoDenuncia, ContaId admin, Instant agora) {
    OffsetDateTime resolvidoEm = OffsetDateTime.ofInstant(agora, ZoneOffset.UTC);
    if (excetoDenuncia.isPresent()) {
      return jdbc.sql(
              """
              update denuncia
              set situacao = 'ENCERRADA',
                  resolvida_em = :agora,
                  resolvida_por = :admin,
                  versao = versao + 1
              where denunciado = :alvo
                and situacao = 'PENDENTE'
                and id <> :exceto
              """)
          .param("agora", resolvidoEm)
          .param("admin", admin.valor())
          .param("alvo", alvo.valor())
          .param("exceto", excetoDenuncia.get())
          .update();
    }
    return jdbc.sql(
            """
            update denuncia
            set situacao = 'ENCERRADA',
                resolvida_em = :agora,
                resolvida_por = :admin,
                versao = versao + 1
            where denunciado = :alvo
              and situacao = 'PENDENTE'
            """)
        .param("agora", resolvidoEm)
        .param("admin", admin.valor())
        .param("alvo", alvo.valor())
        .update();
  }

  @Override
  public Optional<MotivoDenuncia> motivoDaDenuncia(UUID denunciaId) {
    return jdbc.sql("select motivo from denuncia where id = :id")
        .param("id", denunciaId)
        .query(String.class)
        .optional()
        .map(MotivoDenuncia::valueOf);
  }

  @Override
  public Optional<BanimentoAtivo> banimentoAtivoDe(ContaId conta) {
    return jdbc.sql(
            """
            select b.motivo as motivo_banimento, d.motivo as motivo_denuncia
            from banimento b
            left join denuncia d on d.id = b.denuncia_id
            where b.conta_id = :conta
              and b.revertido_em is null
            """)
        .param("conta", conta.valor())
        .query((rs, _) ->
            new BanimentoAtivo(
                MotivoBanimento.valueOf(rs.getString("motivo_banimento")),
                Optional.ofNullable(rs.getString("motivo_denuncia")).map(MotivoDenuncia::valueOf)))
        .optional();
  }

  @Override
  public boolean possuiDenunciaPareceMenorAtiva(ContaId conta) {
    return jdbc.sql(
            """
            select exists (
              select 1
              from denuncia
              where denunciado = :conta
                and motivo = 'PARECE_MENOR'
                and situacao in ('PENDENTE', 'CONFIRMADA')
            )
            """)
        .param("conta", conta.valor())
        .query(Boolean.class)
        .single();
  }

  @Override
  public void apagarDetalhesDasDenunciasFeitasPor(ContaId denunciante) {
    jdbc.sql(
            "update denuncia set detalhe = null where denunciante = :conta and detalhe is not null")
        .param("conta", denunciante.valor())
        .update();
  }
}
