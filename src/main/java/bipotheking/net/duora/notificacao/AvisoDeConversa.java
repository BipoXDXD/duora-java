package bipotheking.net.duora.notificacao;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** A intenção confirma ou reverte junto da mensagem, sem efeito externo nesta transação. */
@Service
public class AvisoDeConversa {
  public static final String TIPO = "aviso-de-conversa";

  public record Carga(UUID intencaoId) {}

  private final CoordenacaoDeAvisos coordenacao;

  public AvisoDeConversa(CoordenacaoDeAvisos coordenacao) {
    this.coordenacao = coordenacao;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void mensagemNova(UUID destino, UUID conexaoId, UUID mensagemId, Instant criadaEm) {
    coordenacao.registrarIntencaoDeMensagem(destino, conexaoId, mensagemId, criadaEm);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void chamada(UUID destino, UUID chamadaId, Optional<UUID> conexaoId, Instant expiraEm) {
    UUID conexao =
        Objects.requireNonNull(conexaoId, "conexaoId")
            .orElseThrow(() -> new IllegalArgumentException("Aviso de chamada exige conexaoId"));
    coordenacao.registrarIntencaoDeChamada(destino, conexao, chamadaId, expiraEm);
  }
}
