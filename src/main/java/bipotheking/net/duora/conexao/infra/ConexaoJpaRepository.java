package bipotheking.net.duora.conexao.infra;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ConexaoJpaRepository extends JpaRepository<ConexaoEntity, UUID> {

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          insert into conexao (id, conta_menor, conta_maior, encontro_id, criada_em)
          values (:id, :menor, :maior, cast(:encontroId as uuid), :criadaEm)
          on conflict (conta_menor, conta_maior) where desfeita_em is null do nothing
          """,
      nativeQuery = true)
  int inserirSeNaoAtiva(
      @Param("id") UUID id,
      @Param("menor") UUID menor,
      @Param("maior") UUID maior,
      @Param("encontroId") @Nullable UUID encontroId,
      @Param("criadaEm") Instant criadaEm);

  @Query(
      """
      select c from ConexaoEntity c
      where c.contaMenor = :menor and c.contaMaior = :maior and c.desfeitaEm is null
      """)
  Optional<ConexaoEntity> ativaEntre(@Param("menor") UUID menor, @Param("maior") UUID maior);

  @Query(
      """
      select c from ConexaoEntity c
      where c.desfeitaEm is null and (c.contaMenor = :conta or c.contaMaior = :conta)
      order by c.criadaEm desc
      """)
  List<ConexaoEntity> ativasDe(@Param("conta") UUID conta);

  @Query(
      """
      select c from ConexaoEntity c
      where c.id = :id and c.desfeitaEm is null
        and (c.contaMenor = :conta or c.contaMaior = :conta)
      """)
  Optional<ConexaoEntity> ativaPorId(@Param("id") UUID id, @Param("conta") UUID conta);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          update conexao set desfeita_em = :agora
          where id = :id and desfeita_em is null and :quem in (conta_menor, conta_maior)
          """,
      nativeQuery = true)
  int desfazer(@Param("id") UUID id, @Param("quem") UUID quem, @Param("agora") Instant agora);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          update conexao set desfeita_em = :agora
          where desfeita_em is null and (conta_menor = :conta or conta_maior = :conta)
          """,
      nativeQuery = true)
  int desfazerTodasDaConta(@Param("conta") UUID conta, @Param("agora") Instant agora);
}
