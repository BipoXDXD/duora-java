package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.moderacao.NovaDenuncia;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDenuncias;
import bipotheking.net.duora.moderacao.dominio.SituacaoDenuncia;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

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

  @Override
  @Transactional
  public boolean resolver(UUID id, SituacaoDenuncia situacao, long versaoEsperada, Instant em) {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(situacao, "situacao");
    Objects.requireNonNull(em, "em");
    if (situacao != SituacaoDenuncia.CONFIRMADA && situacao != SituacaoDenuncia.DESCARTADA) {
      throw new IllegalArgumentException("Resolução exige CONFIRMADA ou DESCARTADA");
    }
    return jpa.resolver(id, situacao.name(), versaoEsperada, em) == 1;
  }
}
