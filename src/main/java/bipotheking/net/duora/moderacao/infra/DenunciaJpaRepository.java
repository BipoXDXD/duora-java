package bipotheking.net.duora.moderacao.infra;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface DenunciaJpaRepository extends JpaRepository<DenunciaEntity, UUID> {

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          insert into denuncia (
              id, origem, denunciante, denunciado, motivo, detalhe,
              contexto_tipo, contexto_ref, situacao, criada_em
          )
          values (
              :id, 'PESSOA', :denunciante, :denunciado, :motivo, cast(:detalhe as text),
              :contextoTipo, :contextoRef, 'PENDENTE', :criadaEm
          )
          on conflict (denunciante, contexto_tipo, contexto_ref) do nothing
          """,
      nativeQuery = true)
  int inserirDePessoaSeInexistente(
      @Param("id") UUID id,
      @Param("denunciante") UUID denunciante,
      @Param("denunciado") UUID denunciado,
      @Param("motivo") String motivo,
      @Param("detalhe") @Nullable String detalhe,
      @Param("contextoTipo") String contextoTipo,
      @Param("contextoRef") String contextoRef,
      @Param("criadaEm") Instant criadaEm);

  @Query(
      """
      select d.id
      from DenunciaEntity d
      where d.denunciante = :denunciante
        and d.contextoTipo = :contextoTipo
        and d.contextoRef = :contextoRef
      """)
  Optional<UUID> idDePessoa(
      @Param("denunciante") UUID denunciante,
      @Param("contextoTipo") String contextoTipo,
      @Param("contextoRef") String contextoRef);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          update denuncia set situacao = :situacao, resolvida_em = :em, versao = versao + 1
          where id = :id and situacao = 'PENDENTE' and versao = :versao
          """,
      nativeQuery = true)
  int resolver(
      @Param("id") UUID id,
      @Param("situacao") String situacao,
      @Param("versao") long versao,
      @Param("em") Instant em);
}
