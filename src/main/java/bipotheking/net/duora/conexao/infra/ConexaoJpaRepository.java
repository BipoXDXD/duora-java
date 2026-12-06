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

  @Query(
      """
      select c from ConexaoEntity c
      where c.id = :id and (c.contaMenor = :conta or c.contaMaior = :conta)
      """)
  Optional<ConexaoEntity> porIdParticipada(@Param("id") UUID id, @Param("conta") UUID conta);

  @Query(
      value =
          """
          select * from conexao where id = :id and desfeita_em is null
            and :conta in (conta_menor, conta_maior) for update
          """,
      nativeQuery = true)
  Optional<ConexaoEntity> ativaPorIdParaAtualizar(@Param("id") UUID id, @Param("conta") UUID conta);

  @Query(
      value =
          """
          select * from conexao where conta_menor = :menor and conta_maior = :maior
            and desfeita_em is null for update
          """,
      nativeQuery = true)
  Optional<ConexaoEntity> ativaEntreParaAtualizar(
      @Param("menor") UUID menor, @Param("maior") UUID maior);

  @Query(
      value =
          """
          select * from conexao where :conta in (conta_menor, conta_maior)
            and desfeita_em is null order by id for update
          """,
      nativeQuery = true)
  List<ConexaoEntity> ativasDaContaParaAtualizar(@Param("conta") UUID conta);

  @Query(
      value =
          """
          select id from conexao where :conta in (conta_menor, conta_maior)
          order by id for update
          """,
      nativeQuery = true)
  List<UUID> travarTodasDaConta(@Param("conta") UUID conta);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          update conexao set desfeita_em = :agora, versao = versao + 1
          where id = :id and desfeita_em is null and :quem in (conta_menor, conta_maior)
          """,
      nativeQuery = true)
  int desfazer(@Param("id") UUID id, @Param("quem") UUID quem, @Param("agora") Instant agora);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          update conexao set desfeita_em = :agora, versao = versao + 1
          where desfeita_em is null and (conta_menor = :conta or conta_maior = :conta)
          """,
      nativeQuery = true)
  int desfazerTodasDaConta(@Param("conta") UUID conta, @Param("agora") Instant agora);
}
