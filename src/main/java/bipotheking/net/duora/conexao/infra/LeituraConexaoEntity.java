package bipotheking.net.duora.conexao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "leitura_conexao")
class LeituraConexaoEntity {

  @EmbeddedId private LeituraConexaoId id;

  @Column(name = "ultima_lida_seq", nullable = false)
  private long ultimaLidaSeq;

  @Column(name = "atualizada_em", nullable = false)
  private Instant atualizadaEm;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected LeituraConexaoEntity() {}
}
