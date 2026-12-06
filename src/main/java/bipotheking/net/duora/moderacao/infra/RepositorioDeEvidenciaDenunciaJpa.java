package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.moderacao.ConteudoParaRevisao;
import bipotheking.net.duora.moderacao.ItemRevisado;
import bipotheking.net.duora.moderacao.RepositorioDeEvidenciaDenuncia;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Persistência JPA/SQL de {@code evidencia_denuncia}. */
@Repository
class RepositorioDeEvidenciaDenunciaJpa implements RepositorioDeEvidenciaDenuncia {

  private final EntityManager entidades;
  private final EvidenciaDenunciaJpaRepository jpa;
  private final ItensDeEvidenciaJson codec;

  RepositorioDeEvidenciaDenunciaJpa(
      EntityManager entidades, EvidenciaDenunciaJpaRepository jpa, ItensDeEvidenciaJson codec) {
    this.entidades = entidades;
    this.jpa = jpa;
    this.codec = codec;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean guardarSePendenteEAusente(
      UUID denunciaId, ConteudoParaRevisao conteudo, Instant capturadaEm) {
    entidades.flush();
    boolean pendente =
        !entidades
            .createNativeQuery(
                "select d.id from denuncia d where d.id = :id and d.situacao = 'PENDENTE' for update of d")
            .setParameter("id", denunciaId)
            .getResultList()
            .isEmpty();
    if (!pendente) {
      return false;
    }
    String itensJson = codec.serializar(conteudo.itens());
    int inseridas =
        entidades
            .createNativeQuery(
                """
                insert into evidencia_denuncia
                  (denuncia_id, disponivel, contexto, cenario, itens, capturada_em)
                values
                  (:denunciaId, :disponivel, :contexto, cast(:cenario as text), cast(:itens as jsonb), :capturadaEm)
                on conflict (denuncia_id) do nothing
                """)
            .setParameter("denunciaId", denunciaId)
            .setParameter("disponivel", conteudo.disponivel())
            .setParameter("contexto", conteudo.contexto())
            .setParameter("cenario", conteudo.cenario().orElse(null))
            .setParameter("itens", itensJson)
            .setParameter("capturadaEm", capturadaEm)
            .executeUpdate();
    entidades.clear();
    return inseridas == 1;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void marcarImagemIndisponivel(UUID denunciaId, UUID imagemId) {
    Optional<EvidenciaDenunciaEntity> encontrada = jpa.porIdParaAtualizar(denunciaId);
    if (encontrada.isEmpty()) {
      return;
    }
    EvidenciaDenunciaEntity entidade = encontrada.get();
    List<ItemRevisado> atuais = codec.ler(entidade.itens());
    boolean mudou = false;
    List<ItemRevisado> atualizados = new java.util.ArrayList<>(atuais.size());
    for (ItemRevisado item : atuais) {
      if (item.imagemId().filter(imagemId::equals).isPresent()) {
        atualizados.add(
            new ItemRevisado(
                item.id(), item.tipo(), item.segmentos(), Optional.empty(), item.criadoEm()));
        mudou = true;
      } else {
        atualizados.add(item);
      }
    }
    if (!mudou) {
      return;
    }
    boolean algumDisponivel =
        atualizados.stream()
            .anyMatch(item -> !"IMAGEM".equals(item.tipo()) || item.imagemId().isPresent());
    entidade.atualizarDisponibilidade(
        entidade.disponivel() && algumDisponivel, codec.serializar(atualizados));
    jpa.saveAndFlush(entidade);
  }
}
