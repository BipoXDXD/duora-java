package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.moderacao.NovaDenuncia;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDenuncias;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class RepositorioDeDenunciasJpa implements RepositorioDeDenuncias {

  private final DenunciaJpaRepository jpa;

  RepositorioDeDenunciasJpa(DenunciaJpaRepository jpa) {
    this.jpa = jpa;
  }

  @Override
  public UUID registrarSeInexistente(UUID novoId, NovaDenuncia denuncia, Instant criadaEm) {
    int inseridas =
        jpa.inserirDePessoaSeInexistente(
            novoId,
            denuncia.denunciante().valor(),
            denuncia.denunciado().valor(),
            denuncia.motivo().name(),
            denuncia.detalhe().orElse(null),
            denuncia.contexto().tipo().name(),
            denuncia.contexto().referencia(),
            criadaEm);
    if (inseridas == 1) {
      return novoId;
    }
    return jpa.idDePessoa(
            denuncia.denunciante().valor(),
            denuncia.contexto().tipo().name(),
            denuncia.contexto().referencia())
        .orElseThrow(
            () -> new IllegalStateException("Denúncia conflitante não encontrada após conflito"));
  }
}
