package bipotheking.net.duora.arquitetura.exemplos.chat;

import jakarta.persistence.EntityManager;

/** Viola a ADR 0012: raiz do módulo autorizado usa JPA fora de {@code infra}. */
class UsaJpaNaRaiz {

  private final EntityManager em;

  UsaJpaNaRaiz(EntityManager em) {
    this.em = em;
  }

  boolean aberto() {
    return em.isOpen();
  }
}
