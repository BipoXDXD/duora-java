package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** Porta pública somente-leitura para outros módulos consultarem encontros e elegibilidade. */
@Component
public class ConsultaDeEncontros {

  public record EncontroResumo(
      String id,
      List<ContaId> participantes,
      boolean chegouEmAndamento,
      @Nullable Instant encerradoEm,
      @Nullable String motivo) {
    public EncontroResumo {
      Objects.requireNonNull(id);
      participantes = List.copyOf(participantes);
    }
  }

  private final Encontros encontros;

  ConsultaDeEncontros(Encontros encontros) {
    this.encontros = Objects.requireNonNull(encontros);
  }

  public SituacaoDoEncontro situacaoParaChat(ContaId conta) {
    return encontros.situacaoParaChat(Objects.requireNonNull(conta));
  }

  public SituacaoDoEncontro situacaoParaChatEmEscrita(ContaId conta) {
    return encontros.situacaoParaChatCompartilhada(Objects.requireNonNull(conta));
  }

  public Optional<EncontroResumo> porId(String encontroId) {
    return encontros.resumoPorId(Objects.requireNonNull(encontroId));
  }

  public Optional<String> cenarioNome(String encontroId) {
    return encontros.cenarioNome(Objects.requireNonNull(encontroId));
  }
}
