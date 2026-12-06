package bipotheking.net.duora.moderacao.infra;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface EvidenciaDenunciaJpaRepository extends JpaRepository<EvidenciaDenunciaEntity, UUID> {

  @Query(
      value = "select * from evidencia_denuncia where denuncia_id = :id for update",
      nativeQuery = true)
  Optional<EvidenciaDenunciaEntity> porIdParaAtualizar(@Param("id") UUID id);
}
