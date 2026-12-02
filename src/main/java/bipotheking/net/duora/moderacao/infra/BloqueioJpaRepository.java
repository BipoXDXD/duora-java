package bipotheking.net.duora.moderacao.infra;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface BloqueioJpaRepository extends JpaRepository<BloqueioEntity, BloqueioId> {

  @Query(
      """
      select (count(b) > 0)
      from BloqueioEntity b
      where (b.id.quem = :a and b.id.alvo = :b)
         or (b.id.quem = :b and b.id.alvo = :a)
      """)
  boolean existeEntre(@Param("a") UUID a, @Param("b") UUID b);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          insert into bloqueio (quem, alvo, criado_em)
          values (:quem, :alvo, :criadoEm)
          on conflict (quem, alvo) do nothing
          """,
      nativeQuery = true)
  int inserirSeInexistente(
      @Param("quem") UUID quem, @Param("alvo") UUID alvo, @Param("criadoEm") Instant criadoEm);
}
