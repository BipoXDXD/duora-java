package bipotheking.net.duora.arquitetura.exemplos.moduloc.infra;

import jakarta.persistence.Entity;

/** Viola a ADR 0012: {@code @Entity} em módulo consolidado fora da lista autorizada. */
@Entity
class EntidadeJpaForaDosAutorizados {}
