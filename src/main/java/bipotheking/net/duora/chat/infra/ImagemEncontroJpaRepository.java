package bipotheking.net.duora.chat.infra;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ImagemEncontroJpaRepository extends JpaRepository<ImagemEncontroEntity, UUID> {

  List<ImagemEncontroEntity> findByIdIn(Collection<UUID> ids);

  @Query(
      value =
          """
          select i.id from imagem_encontro i
          join encontro e on e.id = i.encontro_id
          where e.encerrado_em is not null and e.encerrado_em < :limite
          order by i.id
          limit 1000
          """,
      nativeQuery = true)
  List<UUID> idsExpiradasEmLote(@Param("limite") OffsetDateTime limite);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "delete from imagem_encontro where id = :id", nativeQuery = true)
  int apagarPorId(@Param("id") UUID id);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "delete from imagem_encontro where id in (:ids)", nativeQuery = true)
  int apagarPorIds(@Param("ids") Collection<UUID> ids);

  @Query(
      value =
          """
          select count(*) from imagem_encontro i
          join encontro e on e.id = i.encontro_id
          where e.encerrado_em is not null and e.encerrado_em < :limite
          """,
      nativeQuery = true)
  long contarExpiradas(@Param("limite") OffsetDateTime limite);

  @Query(value = "select id from imagem_encontro where autor = :autor", nativeQuery = true)
  List<UUID> idsPorAutor(@Param("autor") UUID autor);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "delete from imagem_encontro where autor = :autor", nativeQuery = true)
  int apagarPorAutor(@Param("autor") UUID autor);
}
