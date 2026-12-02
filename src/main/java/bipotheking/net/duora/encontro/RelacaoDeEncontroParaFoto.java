package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.perfil.RelacaoParaFoto;
import java.time.Duration;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Implementação da regra P3 sobre os registros persistidos de encontros. */
@Component
class RelacaoDeEncontroParaFoto implements RelacaoParaFoto {

  private final RepositorioDeEncontros encontros;
  private final TempoDasSalas tempo;

  RelacaoDeEncontroParaFoto(RepositorioDeEncontros encontros, TempoDasSalas tempo) {
    this.encontros = encontros;
    this.tempo = tempo;
  }

  @Override
  public boolean compartilhamEncontroAtivoOuRecente(
      ContaId quemVe, ContaId titular, Duration janela) {
    Objects.requireNonNull(quemVe, "quemVe");
    Objects.requireNonNull(titular, "titular");
    Objects.requireNonNull(janela, "janela");
    if (quemVe.equals(titular)) {
      return false;
    }
    return encontros.existeEncontroAtivoOuRecente(quemVe, titular, tempo.agora().minus(janela));
  }
}
