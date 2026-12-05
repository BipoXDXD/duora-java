package bipotheking.net.duora.conexao;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Uma linha da lista, sem carregar entidades ou histórico da conversa. */
public record ConexaoResumo(
    UUID id,
    String apelido,
    @Nullable String fotoUrl,
    int naoLidas,
    @Nullable Instant ultimaMensagemEm,
    @Nullable String ultimaMensagem,
    boolean oculta,
    boolean avisos,
    @Nullable String lembrete) {

  @Override
  public String toString() {
    return "ConexaoResumo[id=" + id + "]";
  }
}
