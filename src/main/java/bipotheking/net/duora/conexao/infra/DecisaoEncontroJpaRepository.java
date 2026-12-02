package bipotheking.net.duora.conexao.infra;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface DecisaoEncontroJpaRepository
    extends JpaRepository<DecisaoEncontroEntity, DecisaoEncontroId> {

  @Query(value = "select id from encontro where id = :id for update", nativeQuery = true)
  Optional<UUID> travarEncontro(@Param("id") UUID id);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          insert into decisao_encontro (encontro_id, conta_id, resposta, automatica, respondida_em)
          values (:encontroId, :contaId, :resposta, :automatica, :respondidaEm)
          on conflict (encontro_id, conta_id) do nothing
          """,
      nativeQuery = true)
  int inserirSeInexistente(
      @Param("encontroId") UUID encontroId,
      @Param("contaId") UUID contaId,
      @Param("resposta") String resposta,
      @Param("automatica") boolean automatica,
      @Param("respondidaEm") Instant respondidaEm);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          insert into decisao_encontro (encontro_id, conta_id, resposta, automatica, respondida_em)
          values (:encontroId, :contaId, 'NAO', true, :respondidaEm)
          on conflict (encontro_id, conta_id) do update
          set resposta = 'NAO', automatica = true, respondida_em = :respondidaEm
          """,
      nativeQuery = true)
  int forcarNaoAutomatico(
      @Param("encontroId") UUID encontroId,
      @Param("contaId") UUID contaId,
      @Param("respondidaEm") Instant respondidaEm);

  List<DecisaoEncontroEntity> findByIdEncontroId(UUID encontroId);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "delete from decisao_encontro where conta_id = :contaId", nativeQuery = true)
  int apagarPorConta(@Param("contaId") UUID contaId);
}
