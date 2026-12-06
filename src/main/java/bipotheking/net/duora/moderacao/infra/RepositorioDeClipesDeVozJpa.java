package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.ClipesDeVoz;
import bipotheking.net.duora.moderacao.RepositorioDeClipesDeVoz;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.Session;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Dono JPA de {@code clipe_de_voz}; leitura de conteúdo somente via projeção específica. */
@Repository
class RepositorioDeClipesDeVozJpa implements RepositorioDeClipesDeVoz {

  private final EntityManager entidades;

  RepositorioDeClipesDeVozJpa(EntityManager entidades) {
    this.entidades = entidades;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<DenunciaParaClipe> localizarParaClipe(UUID denunciaId, ContaId denunciante) {
    entidades.flush();
    List<Object[]> linhas =
        entidades
            .unwrap(Session.class)
            .createNativeQuery(
                """
                select d.id, d.contexto_tipo, d.criada_em, clock_timestamp() as agora_pg
                from denuncia d
                where d.id = :id and d.origem = 'PESSOA' and d.denunciante = :denunciante
                for update of d
                """,
                Object[].class)
            .addScalar("id", UUID.class)
            .addScalar("contexto_tipo", String.class)
            .addScalar("criada_em", Instant.class)
            .addScalar("agora_pg", Instant.class)
            .setParameter("id", denunciaId)
            .setParameter("denunciante", denunciante.valor())
            .getResultList();
    if (linhas.isEmpty()) {
      return Optional.empty();
    }
    Object[] linha = linhas.getFirst();
    return Optional.of(
        new DenunciaParaClipe(
            (UUID) linha[0],
            TipoDeContextoDenuncia.valueOf((String) linha[1]),
            (Instant) linha[2],
            (Instant) linha[3]));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void guardar(UUID denunciaId, byte[] conteudo, int duracaoMs, Instant agora) {
    entidades.flush();
    int inseridas =
        entidades
            .createNativeQuery(
                """
                insert into clipe_de_voz
                  (denuncia_id, conteudo, duracao_ms, bytes, recebido_em, consentimento_em)
                values (:denuncia, :conteudo, :duracao, :bytes, :agora, :agora)
                on conflict (denuncia_id) do nothing
                """)
            .setParameter("denuncia", denunciaId)
            .setParameter("conteudo", conteudo)
            .setParameter("duracao", duracaoMs)
            .setParameter("bytes", conteudo.length)
            .setParameter("agora", agora)
            .executeUpdate();
    entidades.clear();
    if (inseridas == 0) {
      throw ClipesDeVoz.Codigo.CLIPE_DUPLICADO.erro();
    }
    if (inseridas != 1) {
      throw new IllegalStateException(
          "Esperava 1 linha inserida em clipe_de_voz, inseriu " + inseridas);
    }
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<byte[]> ler(UUID denunciaId) {
    return entidades
        .unwrap(Session.class)
        .createNativeQuery(
            "select conteudo from clipe_de_voz where denuncia_id = :id", byte[].class)
        .setParameter("id", denunciaId)
        .getResultList()
        .stream()
        .findFirst();
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public int expirarResolvidas(Instant limite, int limiteLote) {
    Objects.requireNonNull(limite, "limite");
    if (limiteLote < 1 || limiteLote > 1000) {
      throw new IllegalArgumentException("limiteLote deve ficar entre 1 e 1000");
    }
    entidades.flush();
    while (true) {
      List<UUID> denuncias =
          entidades
              .unwrap(Session.class)
              .createNativeQuery(
                  """
                  select d.id from denuncia d
                  where d.situacao in ('CONFIRMADA', 'DESCARTADA') and d.resolvida_em < :limite
                    and exists (select 1 from clipe_de_voz c where c.denuncia_id = d.id)
                  order by d.id limit :limiteLote for update of d
                  """,
                  UUID.class)
              .setParameter("limite", limite)
              .setParameter("limiteLote", limiteLote)
              .getResultList();
      if (denuncias.isEmpty()) {
        entidades.clear();
        return 0;
      }
      int apagados =
          entidades
              .createNativeQuery(
                  """
                  delete from clipe_de_voz c using denuncia d
                  where c.denuncia_id = d.id and d.id in (:ids)
                    and d.situacao in ('CONFIRMADA', 'DESCARTADA') and d.resolvida_em < :limite
                  """)
              .setParameter("ids", denuncias)
              .setParameter("limite", limite)
              .executeUpdate();
      if (apagados > 0) {
        entidades.clear();
        return apagados;
      }
    }
  }

  @Override
  @Transactional(readOnly = true)
  public long contarExpiradas(Instant limite) {
    return entidades
        .unwrap(Session.class)
        .createNativeQuery(
            """
            select count(*) from clipe_de_voz c join denuncia d on d.id = c.denuncia_id
            where d.situacao in ('CONFIRMADA', 'DESCARTADA') and d.resolvida_em < :limite
            """,
            Long.class)
        .setParameter("limite", limite)
        .getSingleResult();
  }
}
