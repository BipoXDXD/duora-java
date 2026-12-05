package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.dominio.LimpezaDeConversa;
import bipotheking.net.duora.conta.ContaId;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** DML do dono das mensagens, com flush/clear explícitos e C antes de D. */
@Repository
class LimpezaDeConversaJpa implements LimpezaDeConversa {

  private final EntityManager entidades;

  LimpezaDeConversaJpa(EntityManager entidades) {
    this.entidades = entidades;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public int apagarDaConta(ContaId conta) {
    entidades.flush();
    int apagadas =
        entidades
            .createNativeQuery("delete from mensagem_conexao where autor = :autor")
            .setParameter("autor", conta.valor())
            .executeUpdate();
    entidades.clear();
    return apagadas;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public int apagarExpiradas(Instant limite, int tamanhoDoLote) {
    if (tamanhoDoLote < 1 || tamanhoDoLote > 1000) {
      throw new IllegalArgumentException("Lote deve ter entre 1 e 1000 mensagens");
    }
    entidades.flush();
    while (true) {
      List<UUID> conexoes = travarConexoesExpiradas(limite, tamanhoDoLote);
      if (conexoes.isEmpty()) {
        entidades.clear();
        return 0;
      }
      // Novo statement depois de C: vê o commit de uma limpeza que segurava a trava.
      int apagadas =
          entidades
              .createNativeQuery(
                  """
                  delete from mensagem_conexao where id in (
                    select m.id from mensagem_conexao m join conexao c on c.id = m.conexao_id
                    where c.id in (:conexoes) and c.desfeita_em < :limite
                    order by c.id, m.seq limit :tamanho
                  )
                  """)
              .setParameter("conexoes", conexoes)
              .setParameter("limite", limite)
              .setParameter("tamanho", tamanhoDoLote)
              .executeUpdate();
      if (apagadas > 0) {
        entidades.clear();
        return apagadas;
      }
      // Outro coletor terminou estas fontes enquanto esperávamos C; procurar as restantes.
    }
  }

  @SuppressWarnings("unchecked")
  private List<UUID> travarConexoesExpiradas(Instant limite, int tamanhoDoLote) {
    return entidades
        .createNativeQuery(
            """
            select c.id from conexao c
            where c.desfeita_em < :limite
              and exists (select 1 from mensagem_conexao m where m.conexao_id = c.id)
            order by c.id limit :tamanho for update of c
            """,
            UUID.class)
        .setParameter("limite", limite)
        .setParameter("tamanho", tamanhoDoLote)
        .getResultList();
  }

  @Override
  @Transactional(readOnly = true)
  public long contarExpiradas(Instant limite) {
    return ((Number)
            entidades
                .createNativeQuery(
                    """
                    select count(*) from mensagem_conexao m join conexao c on c.id = m.conexao_id
                    where c.desfeita_em < :limite
                    """)
                .setParameter("limite", limite)
                .getSingleResult())
        .longValue();
  }
}
