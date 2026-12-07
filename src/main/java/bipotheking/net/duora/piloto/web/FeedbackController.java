package bipotheking.net.duora.piloto.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.piloto.CodigoPiloto;
import bipotheking.net.duora.piloto.Feedbacks;
import bipotheking.net.duora.piloto.dominio.Comentario;
import bipotheking.net.duora.piloto.dominio.RespostaDeFeedback;
import bipotheking.net.duora.web.CodigoWeb;
import bipotheking.net.duora.web.Idempotencia;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints privados de feedback opcional pós-encontro. */
@RestController
@RequestMapping("/api/encontros/{id}/feedback")
class FeedbackController {

  private final Feedbacks feedbacks;
  private final Sessoes sessoes;
  private final Idempotencia idempotencia;

  FeedbackController(Feedbacks feedbacks, Sessoes sessoes, Idempotencia idempotencia) {
    this.feedbacks = Objects.requireNonNull(feedbacks, "feedbacks");
    this.sessoes = Objects.requireNonNull(sessoes, "sessoes");
    this.idempotencia = Objects.requireNonNull(idempotencia, "idempotencia");
  }

  record VisaoFeedbackJson(boolean pode) {}

  record PedidoFeedbackJson(@Nullable RespostaDeFeedback resposta, @Nullable String comentario) {}

  record FeedbackRegistradoJson(boolean registrado) {}

  @GetMapping
  VisaoFeedbackJson pode(@ContaAtual SessaoAtiva sessao, @PathVariable String id) {
    sessoes.conferirSemTravar(sessao);
    return new VisaoFeedbackJson(feedbacks.podeEnviar(id, sessao.conta()));
  }

  @PostMapping
  ResponseEntity<FeedbackRegistradoJson> registrar(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable String id,
      @RequestHeader(name = "Idempotency-Key", required = false) @Nullable String chave,
      @RequestBody PedidoFeedbackJson corpo) {
    if (corpo.resposta() == null) {
      throw CodigoWeb.corpoInvalido();
    }
    UUID encontroUuid = parseUuid(id);
    Optional<Comentario> comentario = Comentario.de(corpo.comentario());
    sessoes.conferirSemTravar(sessao);

    String escopo = "feedback:" + encontroUuid + ":" + sessao.conta().valor();
    String impressao =
        Resumos.sha256Hex(
            corpo.resposta().name() + "\n" + comentario.map(Comentario::valor).orElse(""));
    FeedbackRegistradoJson resultado =
        idempotencia.executar(
            escopo,
            chave,
            impressao,
            FeedbackRegistradoJson.class,
            () -> {
              sessoes.conferir(sessao);
              feedbacks.registrar(id, sessao.conta(), corpo.resposta(), comentario);
              return new FeedbackRegistradoJson(true);
            });
    return ResponseEntity.status(HttpStatus.CREATED).body(resultado);
  }

  private static UUID parseUuid(String valor) {
    try {
      return UUID.fromString(valor);
    } catch (IllegalArgumentException _) {
      throw CodigoPiloto.ENCONTRO_INEXISTENTE.erro();
    }
  }
}
