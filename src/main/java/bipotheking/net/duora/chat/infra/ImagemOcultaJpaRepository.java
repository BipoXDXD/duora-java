package bipotheking.net.duora.chat.infra;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ImagemOcultaJpaRepository extends JpaRepository<ImagemOcultaEntity, ImagemOcultaId> {

  boolean existsByIdImagemIdAndIdContaId(UUID imagemId, UUID contaId);

  List<ImagemOcultaEntity> findByIdContaIdAndIdImagemIdIn(UUID contaId, Collection<UUID> imagemIds);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          insert into imagem_oculta (imagem_id, conta_id)
          values (:imagemId, :contaId)
          on conflict (imagem_id, conta_id) do nothing
          """,
      nativeQuery = true)
  void ocultar(@Param("imagemId") UUID imagemId, @Param("contaId") UUID contaId);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "delete from imagem_oculta where conta_id = :contaId", nativeQuery = true)
  int apagarPorConta(@Param("contaId") UUID contaId);
}
