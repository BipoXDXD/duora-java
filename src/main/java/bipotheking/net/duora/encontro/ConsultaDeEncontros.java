package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Porta pública somente-leitura para outros módulos consultarem a elegibilidade do chat. */
@Component
public class ConsultaDeEncontros {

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
}
