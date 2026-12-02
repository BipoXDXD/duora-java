package bipotheking.net.duora.conexao.web;

import bipotheking.net.duora.conexao.Decisoes;
import bipotheking.net.duora.conexao.dominio.Resposta;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.web.CodigoWeb;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints privados de decisão pós-encontro; jamais expõem a resposta do outro participante. */
@RestController
@RequestMapping("/api/encontros/{id}/decisao")
class DecisaoController {

  private final Decisoes decisoes;

  DecisaoController(Decisoes decisoes) {
    this.decisoes = decisoes;
  }

  record PedidoDecisaoJson(@Nullable Resposta resposta) {}

  record VisaoDecisaoJson(@Nullable String minhaResposta, Instant prazo) {}

  @PostMapping
  Decisoes.RespostaRegistrada responder(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable String id,
      @RequestHeader(name = "Idempotency-Key", required = false) @Nullable String chave,
      @RequestBody PedidoDecisaoJson corpo) {
    if (corpo.resposta() == null) {
      throw CodigoWeb.corpoInvalido();
    }
    return decisoes.responder(sessao, id, corpo.resposta(), chave);
  }

  @GetMapping
  VisaoDecisaoJson consultar(@ContaAtual SessaoAtiva sessao, @PathVariable String id) {
    Decisoes.EstadoDecisao estado = decisoes.consultar(sessao, id);
    return new VisaoDecisaoJson(
        estado.minhaResposta() != null ? estado.minhaResposta().name() : null, estado.prazo());
  }
}
