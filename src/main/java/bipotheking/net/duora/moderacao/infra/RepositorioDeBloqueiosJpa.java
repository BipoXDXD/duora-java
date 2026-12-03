package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeBloqueios;
import java.time.Instant;
import org.springframework.stereotype.Repository;

@Repository
class RepositorioDeBloqueiosJpa implements RepositorioDeBloqueios {

  private final BloqueioJpaRepository jpa;

  RepositorioDeBloqueiosJpa(BloqueioJpaRepository jpa) {
    this.jpa = jpa;
  }

  @Override
  public boolean registrarSeInexistente(ContaId quem, ContaId alvo, Instant criadoEm) {
    return jpa.inserirSeInexistente(quem.valor(), alvo.valor(), criadoEm) == 1;
  }

  @Override
  public boolean bloqueadoEntre(ContaId a, ContaId b) {
    return jpa.existeEntre(a.valor(), b.valor());
  }
}
