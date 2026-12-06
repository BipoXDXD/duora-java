package bipotheking.net.duora.moderacao.web;

import bipotheking.net.duora.moderacao.Recursos;
import bipotheking.net.duora.web.CodigoWeb;
import bipotheking.net.duora.web.OrigemDaRequisicao;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Canal público de pedido único de revisão contra banimento com token enviado por e-mail. */
@RestController
class RecursoController {

  private static final String MENSAGEM_ACEITE =
      "Recebemos seu pedido. A revisão leva até 48 horas e a resposta chega por e-mail.";

  private final Recursos recursos;
  private final OrigemDaRequisicao origem;

  RecursoController(Recursos recursos, OrigemDaRequisicao origem) {
    this.recursos = Objects.requireNonNull(recursos, "recursos");
    this.origem = Objects.requireNonNull(origem, "origem");
  }

  record PedidoRecursoJson(@Nullable String token, @Nullable String texto) {
    @Override
    public String toString() {
      return "PedidoRecursoJson[token=***, texto=***]";
    }
  }

  record RespostaRecursoJson(String mensagem) {}

  @PostMapping("/api/recursos")
  @ResponseStatus(HttpStatus.ACCEPTED)
  RespostaRecursoJson enviar(@RequestBody PedidoRecursoJson corpo, HttpServletRequest request) {
    if (corpo.token() == null || corpo.texto() == null) {
      throw CodigoWeb.corpoInvalido();
    }
    recursos.enviarPedido(corpo.token(), corpo.texto(), origem.de(request).ip());
    return new RespostaRecursoJson(MENSAGEM_ACEITE);
  }
}
