package bipotheking.net.duora.sala.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.sala.Liquidez;
import bipotheking.net.duora.sala.dominio.Movimento;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * O movimento da fila, igual para todas as contas e sem nada de nenhuma delas: a sessão só é
 * exigida para a rota não ficar aberta a quem não tem conta.
 */
@RestController
class MovimentoController {

  private final Liquidez liquidez;

  MovimentoController(Liquidez liquidez) {
    this.liquidez = liquidez;
  }

  /** {@code esperaTipicaMinutos} é {@code null} sem amostra bastante. */
  record MovimentoJson(@Nullable Integer esperaTipicaMinutos, List<Integer> horasDePico) {}

  @GetMapping("/api/fila/movimento")
  MovimentoJson movimento(@ContaAtual ContaId conta) {
    Movimento movimento = liquidez.agora();
    return new MovimentoJson(
        movimento.esperaTipicaMinutos().isPresent()
            ? movimento.esperaTipicaMinutos().getAsInt()
            : null,
        movimento.horasDePico());
  }
}
