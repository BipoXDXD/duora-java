package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.moderacao.ItemRevisado;
import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.web.ArmazemDeImagens;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.hibernate.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Só a evidência de denúncia resolvida ({@code CONFIRMADA}, {@code DESCARTADA} ou {@code
 * ENCERRADA}) com data conhecida vence após 30 dias; {@code PENDENTE} nunca expira e a denúncia
 * permanece. Apaga arquivos da categoria {@code moderacao} após o commit de cada lote.
 */
@Component
class RetencaoDeEvidenciasDeDenuncia implements PoliticaDeRetencao {

  private static final Duration PRAZO = Duration.ofDays(30);
  private static final String CATEGORIA_MODERACAO = "moderacao";

  private final EntityManager entidades;
  private final TransactionTemplate transacao;
  private final Clock relogio;
  private final ArmazemDeImagens armazem;
  private final ItensDeEvidenciaJson codec;

  RetencaoDeEvidenciasDeDenuncia(
      EntityManager entidades,
      TransactionTemplate transacao,
      Clock relogio,
      ArmazemDeImagens armazem,
      ItensDeEvidenciaJson codec) {
    this.entidades = entidades;
    this.transacao = transacao;
    this.relogio = relogio;
    this.armazem = armazem;
    this.codec = codec;
  }

  @Override
  public String nome() {
    return "evidencias-de-denuncia";
  }

  @Override
  public Duration prazo() {
    return PRAZO;
  }

  @Override
  public int expirar(Instant limite) {
    return Lotes.apagarAteAcabar(() -> {
      LoteRemovido removido = Objects.requireNonNull(transacao.execute(_ -> apagarLote(limite)));
      for (UUID imagemId : removido.imagens()) {
        armazem.apagar(CATEGORIA_MODERACAO, imagemId);
      }
      return removido.denuncias();
    });
  }

  private LoteRemovido apagarLote(Instant limite) {
    entidades.flush();
    while (true) {
      List<UUID> denuncias =
          entidades
              .unwrap(Session.class)
              .createNativeQuery(
                  """
                  select d.id from denuncia d
                  where d.situacao in ('CONFIRMADA', 'DESCARTADA', 'ENCERRADA')
                    and d.resolvida_em < :limite
                    and (
                      exists (select 1 from evidencia_mensagem_conexao e where e.denuncia_id = d.id)
                      or exists (select 1 from evidencia_denuncia ed where ed.denuncia_id = d.id)
                    )
                  order by d.id limit 1000 for update of d
                  """,
                  UUID.class)
              .setParameter("limite", limite)
              .getResultList();
      if (denuncias.isEmpty()) {
        entidades.clear();
        return new LoteRemovido(0, Set.of());
      }
      List<UUID> idsConexao =
          entidades
              .unwrap(Session.class)
              .createNativeQuery(
                  "select e.denuncia_id from evidencia_mensagem_conexao e where e.denuncia_id in (:ids)",
                  UUID.class)
              .setParameter("ids", denuncias)
              .getResultList();
      List<Object[]> linhasUnificadas =
          entidades
              .unwrap(Session.class)
              .createNativeQuery(
                  "select ed.denuncia_id, ed.itens::text from evidencia_denuncia ed where ed.denuncia_id in (:ids)",
                  Object[].class)
              .addScalar("denuncia_id", UUID.class)
              .addScalar("itens", String.class)
              .setParameter("ids", denuncias)
              .getResultList();

      int apagadasConexao =
          entidades
              .createNativeQuery(
                  """
                  delete from evidencia_mensagem_conexao e using denuncia d
                  where e.denuncia_id = d.id and d.id in (:ids)
                    and d.situacao in ('CONFIRMADA', 'DESCARTADA', 'ENCERRADA')
                    and d.resolvida_em < :limite
                  """)
              .setParameter("ids", denuncias)
              .setParameter("limite", limite)
              .executeUpdate();
      int apagadasUnificadas =
          entidades
              .createNativeQuery(
                  """
                  delete from evidencia_denuncia ed using denuncia d
                  where ed.denuncia_id = d.id and d.id in (:ids)
                    and d.situacao in ('CONFIRMADA', 'DESCARTADA', 'ENCERRADA')
                    and d.resolvida_em < :limite
                  """)
              .setParameter("ids", denuncias)
              .setParameter("limite", limite)
              .executeUpdate();

      if (apagadasConexao > 0 || apagadasUnificadas > 0) {
        Set<UUID> denunciasApagadas = new HashSet<>(idsConexao);
        Set<UUID> imagens = new LinkedHashSet<>();
        for (Object[] linha : linhasUnificadas) {
          denunciasApagadas.add((UUID) linha[0]);
          String itensJson = (String) linha[1];
          if (itensJson != null) {
            for (ItemRevisado item : codec.ler(itensJson)) {
              item.imagemId().ifPresent(imagens::add);
            }
          }
        }
        entidades.clear();
        return new LoteRemovido(denunciasApagadas.size(), Set.copyOf(imagens));
      }
      // Novo snapshot SQL se outro coletor apagou o lote enquanto esperávamos a denúncia.
    }
  }

  @Override
  public long tamanho() {
    return ((Number)
            entidades
                .createNativeQuery(
                    """
                    select count(*) from denuncia d
                    where d.situacao in ('CONFIRMADA', 'DESCARTADA', 'ENCERRADA')
                      and d.resolvida_em < :limite
                      and (
                        exists (select 1 from evidencia_mensagem_conexao e where e.denuncia_id = d.id)
                        or exists (select 1 from evidencia_denuncia ed where ed.denuncia_id = d.id)
                      )
                    """)
                .setParameter("limite", relogio.instant().minus(PRAZO))
                .getSingleResult())
        .longValue();
  }

  private record LoteRemovido(int denuncias, Set<UUID> imagens) {}
}
