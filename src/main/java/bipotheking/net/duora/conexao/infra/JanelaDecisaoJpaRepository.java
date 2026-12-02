package bipotheking.net.duora.conexao.infra;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface JanelaDecisaoJpaRepository extends JpaRepository<JanelaDecisaoEntity, UUID> {

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          insert into janela_decisao (encontro_id, aberta_em, prazo, concluida)
          values (:encontroId, :abertaEm, :prazo, false)
          on conflict (encontro_id) do nothing
          """,
      nativeQuery = true)
  int inserirSeInexistente(
      @Param("encontroId") UUID encontroId,
      @Param("abertaEm") Instant abertaEm,
      @Param("prazo") Instant prazo);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value = "update janela_decisao set concluida = true where encontro_id = :encontroId",
      nativeQuery = true)
  int concluir(@Param("encontroId") UUID encontroId);

  @Query(
      """
      select j.encontroId
      from JanelaDecisaoEntity j
      where j.concluida = false and j.prazo <= :agora
      order by j.prazo asc
      """)
  List<UUID> vencidas(@Param("agora") Instant agora, Pageable limite);
}
