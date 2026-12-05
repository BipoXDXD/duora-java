package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.EvidenciasDeMensagemConexao;
import bipotheking.net.duora.moderacao.SnapshotDeMensagem;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Dono JPA da cópia restrita; nenhuma consulta pública de evidência. */
@Repository
class EvidenciasDeMensagemConexaoJpa implements EvidenciasDeMensagemConexao {

  private final EntityManager entidades;
  private final Fonte fonte;

  EvidenciasDeMensagemConexaoJpa(EntityManager entidades, Fonte fonte) {
    this.entidades = entidades;
    this.fonte = fonte;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public SnapshotDeMensagem preparar(ContaId denunciante, UUID mensagemId, Instant agora) {
    return fonte.preparar(denunciante, mensagemId, agora);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void vincular(UUID denunciaId, SnapshotDeMensagem snapshot) {
    entidades.flush();
    // Serializa com resolver: a denúncia não pode passar a resolvida entre checagem e insert.
    boolean pendente =
        !entidades
            .createNativeQuery(
                """
                select d.id from denuncia d where d.id = :id and d.situacao = 'PENDENTE'
                  and d.contexto_tipo = 'MENSAGEM_CONEXAO'
                for update of d
                """)
            .setParameter("id", denunciaId)
            .getResultList()
            .isEmpty();
    if (pendente) {
      entidades
          .createNativeQuery(
              """
              insert into evidencia_mensagem_conexao
                (denuncia_id,conexao_id,mensagem_id,seq,tipo,texto,encontro_id,criada_em)
              values (:denuncia,:conexao,:mensagem,:seq,:tipo,cast(:texto as text),
                cast(:encontro as uuid),:criada)
              on conflict (denuncia_id) do nothing
              """)
          .setParameter("denuncia", denunciaId)
          .setParameter("conexao", snapshot.conexaoId())
          .setParameter("mensagem", snapshot.mensagemId())
          .setParameter("seq", snapshot.seq())
          .setParameter("tipo", snapshot.tipo())
          .setParameter("texto", snapshot.texto().orElse(null))
          .setParameter("encontro", snapshot.encontroId().map(UUID::fromString).orElse(null))
          .setParameter("criada", snapshot.criadaEm())
          .executeUpdate();
    }
    entidades.clear();
  }
}
