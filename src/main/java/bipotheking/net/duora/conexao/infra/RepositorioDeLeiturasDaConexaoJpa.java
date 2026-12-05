package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.CodigoConexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeLeiturasDaConexao;
import bipotheking.net.duora.conta.ContaId;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.Session;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Um único SQL valida a sequência da conversa e mantém o avanço monotônico. */
@Repository
class RepositorioDeLeiturasDaConexaoJpa implements RepositorioDeLeiturasDaConexao {

  private static final String AVANCAR =
      """
      with valida as materialized (
        select c.id as conexao_id from conexao c
        join conta menor on menor.id = c.conta_menor and menor.estado = 'ATIVA'
        join conta maior on maior.id = c.conta_maior and maior.estado = 'ATIVA'
        where c.id = :conexao and :conta in (c.conta_menor,c.conta_maior)
          and c.desfeita_em is null and :ate > 0
          and exists (
            select 1 from mensagem_conexao m where m.conexao_id = c.id and m.seq = :ate
          )
          and not exists (
            select 1 from bloqueio b
            where (b.quem = c.conta_menor and b.alvo = c.conta_maior)
               or (b.quem = c.conta_maior and b.alvo = c.conta_menor)
          )
      ), avancada as (
        insert into leitura_conexao as leitura
          (conexao_id,conta_id,ultima_lida_seq,atualizada_em)
        select conexao_id,:conta,:ate,:agora from valida where true
        on conflict (conexao_id,conta_id) do update
          set ultima_lida_seq = greatest(leitura.ultima_lida_seq,excluded.ultima_lida_seq),
              atualizada_em = excluded.atualizada_em,
              versao = leitura.versao + 1
          where excluded.ultima_lida_seq > leitura.ultima_lida_seq
        returning 1
      )
      select case when not exists (select 1 from valida) then -1
                  when exists (select 1 from avancada) then 1 else 0 end
      """;

  private final EntityManager entidades;

  RepositorioDeLeiturasDaConexaoJpa(EntityManager entidades) {
    this.entidades = entidades;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean avancar(UUID conexaoId, ContaId conta, long ate, Instant agora) {
    entidades.flush();
    int resultado =
        entidades
            .unwrap(Session.class)
            .createNativeQuery(AVANCAR, Integer.class)
            .addSynchronizedEntityClass(LeituraConexaoEntity.class)
            .setParameter("conexao", conexaoId)
            .setParameter("conta", conta.valor())
            .setParameter("ate", ate)
            .setParameter("agora", agora)
            .getSingleResult();
    if (resultado < 0) {
      throw CodigoConexao.MENSAGEM_INVALIDA.erro();
    }
    if (resultado == 1) {
      entidades.clear();
      return true;
    }
    return false;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public int excluirDaConta(ContaId conta) {
    entidades.flush();
    int apagadas =
        entidades
            .createNativeQuery("delete from leitura_conexao where conta_id = :conta")
            .setParameter("conta", conta.valor())
            .executeUpdate();
    entidades.clear();
    return apagadas;
  }
}
