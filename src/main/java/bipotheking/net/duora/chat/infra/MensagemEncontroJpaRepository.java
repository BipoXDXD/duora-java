package bipotheking.net.duora.chat.infra;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface MensagemEncontroJpaRepository extends JpaRepository<MensagemEncontroEntity, UUID> {

  List<MensagemEncontroEntity> findByEncontroIdAndSeqGreaterThanOrderBySeqAsc(
      UUID encontroId, long seq, Pageable pageable);

  List<MensagemEncontroEntity> findByEncontroIdAndAutorOrderBySeqDesc(
      UUID encontroId, UUID autor, Pageable pageable);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "delete from mensagem_encontro where autor = :autor", nativeQuery = true)
  int apagarPorAutor(@Param("autor") UUID autor);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          delete from mensagem_encontro where id in (
              select m.id from mensagem_encontro m
              join encontro e on e.id = m.encontro_id
              where e.encerrado_em < :limite
              limit 1000
          )
          """,
      nativeQuery = true)
  int apagarExpiradasEmLote(@Param("limite") OffsetDateTime limite);

  @Query(
      value =
          """
          select count(*) from mensagem_encontro m
          join encontro e on e.id = m.encontro_id
          where e.encerrado_em < :limite
          """,
      nativeQuery = true)
  long contarExpiradas(@Param("limite") OffsetDateTime limite);
}
