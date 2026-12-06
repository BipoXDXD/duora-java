package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.dominio.RepositorioDePreferenciasDeConversa;
import bipotheking.net.duora.conta.ContaId;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Upserts atômicos por coluna; nenhum merge de um retrato antigo das preferências. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class PreferenciasDeConversaJpa implements RepositorioDePreferenciasDeConversa {

  private static final String OCULTAR =
      """
      insert into preferencia_conversa as preferencia (conexao_id,conta_id,oculta_em)
      values (:conexao,:conta,case when :oculta then cast(:agora as timestamptz) else null end)
      on conflict (conexao_id,conta_id) do update
        set oculta_em = excluded.oculta_em, versao = preferencia.versao + 1
        where (preferencia.oculta_em is null) <> (excluded.oculta_em is null)
      """;

  private static final String AVISOS =
      """
      insert into preferencia_conversa as preferencia (conexao_id,conta_id,avisos)
      values (:conexao,:conta,:ativos)
      on conflict (conexao_id,conta_id) do update
        set avisos = excluded.avisos, versao = preferencia.versao + 1
        where preferencia.avisos is distinct from excluded.avisos
      """;

  private final EntityManager entidades;

  PreferenciasDeConversaJpa(EntityManager entidades) {
    this.entidades = entidades;
  }

  @Override
  public void ocultar(UUID conexaoId, ContaId conta, boolean oculta, Instant agora) {
    entidades.flush();
    int alteradas =
        entidades
            .createNativeQuery(OCULTAR)
            .setParameter("conexao", conexaoId)
            .setParameter("conta", conta.valor())
            .setParameter("oculta", oculta)
            .setParameter("agora", agora)
            .executeUpdate();
    conferirUpsert(alteradas);
    entidades.clear();
  }

  @Override
  public void avisos(UUID conexaoId, ContaId conta, boolean ativos) {
    entidades.flush();
    int alteradas =
        entidades
            .createNativeQuery(AVISOS)
            .setParameter("conexao", conexaoId)
            .setParameter("conta", conta.valor())
            .setParameter("ativos", ativos)
            .executeUpdate();
    conferirUpsert(alteradas);
    entidades.clear();
  }

  @Override
  public int excluirDaConta(ContaId conta) {
    entidades.flush();
    int apagadas =
        entidades
            .createNativeQuery("delete from preferencia_conversa where conta_id = :conta")
            .setParameter("conta", conta.valor())
            .executeUpdate();
    entidades.clear();
    return apagadas;
  }

  private static void conferirUpsert(int alteradas) {
    if (alteradas < 0 || alteradas > 1) {
      throw new IllegalStateException("Upsert de preferência afetou uma quantidade inesperada");
    }
  }
}
