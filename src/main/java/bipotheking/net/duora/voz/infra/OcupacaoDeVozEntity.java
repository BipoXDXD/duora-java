package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.voz.ClienteDeVoz;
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
@Table(name = "ocupacao_voz")
class OcupacaoDeVozEntity {

  @Id
  @Column(name = "conta_id", nullable = false, updatable = false)
  private UUID contaId;

  @Column(name = "chamada_id", nullable = false, updatable = false)
  private UUID chamadaId;

  @Column(name = "sessao_id")
  private @Nullable UUID sessaoId;

  @Column(name = "cliente_id")
  private @Nullable UUID clienteId;

  @Column(name = "vence_em", nullable = false)
  private Instant venceEm;

  @Column(name = "microfone", nullable = false)
  private boolean microfone;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected OcupacaoDeVozEntity() {}

  OcupacaoDeVozEntity(
      ContaId conta,
      UUID chamadaId,
      @Nullable ClienteDeVoz dono,
      Instant venceEm,
      boolean microfone) {
    this.contaId = conta.valor();
    this.chamadaId = Objects.requireNonNull(chamadaId, "chamadaId");
    this.sessaoId = dono == null ? null : dono.sessaoId();
    this.clienteId = dono == null ? null : dono.clienteId();
    this.venceEm = Objects.requireNonNull(venceEm, "venceEm");
    this.microfone = microfone;
  }

  UUID contaId() {
    return contaId;
  }

  UUID chamadaId() {
    return chamadaId;
  }

  long versaoAtual() {
    return Objects.requireNonNullElse(versao, 0L);
  }

  Chamada.Ocupacao paraDominio() {
    Optional<ClienteDeVoz> dono =
        sessaoId != null && clienteId != null
            ? Optional.of(new ClienteDeVoz(sessaoId, clienteId))
            : Optional.empty();
    return new Chamada.Ocupacao(new ContaId(contaId), dono, venceEm, microfone, versaoAtual());
  }
}
