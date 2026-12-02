package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import java.util.HexFormat;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** O assento vem da conta autenticada; nenhum cookie de cenário é lido ou emitido. */
@RestController
@RequestMapping("/api/encontro")
class EncontroController {
  private static final int BYTES_ETAG = 16;
  private final Encontros encontros;
  private final AcessoAoEncontro acesso;
  private final JsonMapper json;

  EncontroController(Encontros encontros, AcessoAoEncontro acesso, JsonMapper json) {
    this.encontros = encontros;
    this.acesso = acesso;
    this.json = json;
  }

  @GetMapping
  ResponseEntity<Visao> consultar(@ContaAtual SessaoAtiva sessao) {
    return acesso.executar(
        sessao,
        () ->
            encontros
                .consultar(sessao.conta())
                .map(visao -> ResponseEntity.ok().eTag(etag(visao)).body(visao))
                .orElseGet(() -> ResponseEntity.noContent().build()));
  }

  @PostMapping("/pecas")
  Visao colocar(@ContaAtual SessaoAtiva sessao, @RequestBody Pedidos.Colocar pedido) {
    return acesso.executar(
        sessao,
        () ->
            encontros.colocar(
                sessao.conta(), pedido.peca(), pedido.lugar(), pedido.versaoEsperada()));
  }

  @PostMapping("/sinal")
  Visao sinalizar(@ContaAtual SessaoAtiva sessao, @RequestBody Pedidos.Sinalizar pedido) {
    return acesso.executar(
        sessao, () -> encontros.sinalizar(sessao.conta(), pedido.peca(), pedido.lugar()));
  }

  @PostMapping("/pronto")
  Visao confirmar(@ContaAtual SessaoAtiva sessao, @RequestBody Pedidos.Pronto pedido) {
    return acesso.executar(
        sessao, () -> encontros.confirmar(sessao.conta(), pedido.pronto(), pedido.versao()));
  }

  @PostMapping("/ajustar")
  Visao pedirAjuste(@ContaAtual SessaoAtiva sessao) {
    return acesso.executar(sessao, () -> encontros.pedirAjuste(sessao.conta()));
  }

  @PostMapping("/ajustar/recusar")
  Visao recusarAjuste(@ContaAtual SessaoAtiva sessao) {
    return acesso.executar(sessao, () -> encontros.recusarAjuste(sessao.conta()));
  }

  @PostMapping("/abertura")
  Visao tocarAbertura(@ContaAtual SessaoAtiva sessao) {
    return acesso.executar(sessao, () -> encontros.tocarAbertura(sessao.conta()));
  }

  @PostMapping("/encerrar")
  JsonNode pedirEncerramento(
      @ContaAtual SessaoAtiva sessao,
      @RequestHeader(name = "Idempotency-Key", required = false) @Nullable String chave) {
    return acesso.executarComIdempotencia(
        sessao,
        chave,
        "encontro:encerrar:" + sessao.conta().valor(),
        "encerrar",
        JsonNode.class,
        () -> json.readTree(json.writeValueAsString(encontros.pedirEncerramento(sessao.conta()))));
  }

  @PostMapping("/encerrar/resposta")
  ResponseEntity<Visao> responderEncerramento(
      @ContaAtual SessaoAtiva sessao, @RequestBody Pedidos.RespostaDeEncerramento pedido) {
    return acesso.executar(
        sessao,
        () ->
            encontros
                .responderEncerramento(sessao.conta(), pedido.aceito())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build()));
  }

  @PostMapping("/sair")
  ResponseEntity<Void> sair(@ContaAtual SessaoAtiva sessao) {
    return acesso.executar(
        sessao,
        () -> {
          encontros.sair(sessao.conta());
          return ResponseEntity.noContent().build();
        });
  }

  @PostMapping("/imagens/consentimento")
  Visao consentirImagens(
      @ContaAtual SessaoAtiva sessao, @RequestBody Pedidos.ConsentimentoDeImagens pedido) {
    return acesso.executar(
        sessao, () -> encontros.consentirImagens(sessao.conta(), pedido.aceito()));
  }

  private String etag(Visao visao) {
    byte[] resumo = Segredos.sha256(json.writeValueAsBytes(visao));
    return "\"" + HexFormat.of().formatHex(resumo, 0, BYTES_ETAG) + "\"";
  }
}
