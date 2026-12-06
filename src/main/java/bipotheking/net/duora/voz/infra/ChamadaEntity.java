package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.EstadoDaChamada;
import bipotheking.net.duora.voz.ParticipantesDaVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import bipotheking.net.duora.voz.dominio.Chamada;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "chamada_voz")
class ChamadaEntity {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "contexto_tipo", nullable = false, updatable = false)
  private String contextoTipo;

  @Column(name = "contexto_id", nullable = false, updatable = false)
  private String contextoId;

  @Column(name = "conta_a", nullable = false, updatable = false)
  private UUID contaA;

  @Column(name = "conta_b", nullable = false, updatable = false)
  private UUID contaB;

  @Column(name = "iniciador", nullable = false, updatable = false)
  private UUID iniciador;

  @Column(name = "estado", nullable = false)
  private String estado;

  @Column(name = "criada_em", nullable = false, updatable = false)
  private Instant criadaEm;

  @Column(name = "toque_ate")
  private @Nullable Instant toqueAte;

  @Column(name = "encerrada_em")
  private @Nullable Instant encerradaEm;

  @Column(name = "negociacao", nullable = false)
  private long negociacao;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected ChamadaEntity() {}

  ChamadaEntity(
      UUID id,
      ContextoDeVoz contexto,
      ParticipantesDaVoz participantes,
      ContaId iniciador,
      EstadoDaChamada estado,
      Instant criadaEm,
      @Nullable Instant toqueAte,
      long negociacao) {
    this.id = Objects.requireNonNull(id, "id");
    this.contextoTipo = contexto.tipo().name();
    this.contextoId = contexto.id();
    this.contaA = participantes.par().menor().valor();
    this.contaB = participantes.par().maior().valor();
    this.iniciador = iniciador.valor();
    this.estado = estado.name();
    this.criadaEm = Objects.requireNonNull(criadaEm, "criadaEm");
    this.toqueAte = toqueAte;
    this.encerradaEm = null;
    this.negociacao = negociacao;
  }

  UUID id() {
    return id;
  }

  UUID contaA() {
    return contaA;
  }

  UUID contaB() {
    return contaB;
  }

  long versaoAtual() {
    return Objects.requireNonNullElse(versao, 0L);
  }

  Chamada paraDominio(
      @Nullable OcupacaoDeVozEntity ocupacaoA, @Nullable OcupacaoDeVozEntity ocupacaoB) {
    return new Chamada(
        id,
        new ContextoDeVoz(TipoDeContexto.valueOf(contextoTipo), contextoId),
        new ParticipantesDaVoz(new ParDeContas(new ContaId(contaA), new ContaId(contaB))),
        new ContaId(iniciador),
        EstadoDaChamada.valueOf(estado),
        criadaEm,
        Optional.ofNullable(toqueAte),
        Optional.ofNullable(encerradaEm),
        negociacao,
        versaoAtual(),
        Optional.ofNullable(ocupacaoA).map(OcupacaoDeVozEntity::paraDominio),
        Optional.ofNullable(ocupacaoB).map(OcupacaoDeVozEntity::paraDominio));
  }
}
