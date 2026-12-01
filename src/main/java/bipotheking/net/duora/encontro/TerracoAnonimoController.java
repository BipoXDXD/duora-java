package bipotheking.net.duora.encontro;

import static java.util.Objects.requireNonNullElse;

import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.game.Terraco;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** API da sala. Converte a entrada, chama a sala e devolve a visão de quem pediu. */
@RestController
@RequestMapping("/api")
class TerracoAnonimoController {

  private static final int BYTES_ETAG = 16;

  private final Encontros salas;
  private final CatalogoDeCenarios catalogo;
  private final JsonMapper json;

  TerracoAnonimoController(Encontros salas, CatalogoDeCenarios catalogo, JsonMapper json) {
    this.salas = salas;
    this.catalogo = catalogo;
    this.json = json;
  }

  /** Erros na ordem: apelido, cenário (sem cenário, o terraço), limite de salas. */
  @PostMapping("/salas")
  ResponseEntity<Visao> criar(@RequestBody Pedidos.CriarSala pedido) {
    Apelido apelido = Apelido.de(pedido.apelido());
    Cenario cenario =
        catalogo
            .porId(requireNonNullElse(pedido.cenario(), Terraco.ID))
            .orElseThrow(() -> new ErroApi(Codigo.CENARIO_INVALIDO, "Cenário desconhecido."));
    Encontros.Entrada entrada = salas.criar(apelido, cenario);
    return ResponseEntity.status(HttpStatus.CREATED)
        .header(HttpHeaders.SET_COOKIE, CookieAssento.emitir(entrada.token()))
        .body(entrada.visao());
  }

  @PostMapping("/salas/entrar")
  ResponseEntity<Visao> entrar(@RequestBody Pedidos.Entrar pedido) {
    Apelido apelido = Apelido.de(pedido.apelido());
    Encontros.Entrada entrada = salas.entrar(pedido.convite(), apelido);
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, CookieAssento.emitir(entrada.token()))
        .body(entrada.visao());
  }

  /**
   * Sem cookie (ausente ou vazio) não há assento a consultar: 204, sem corpo nem {@code ETag}, para
   * a primeira carga não registrar erro. O {@code ETag} acompanha o corpo; com {@code
   * If-None-Match} igual, o Spring responde 304.
   */
  @GetMapping("/sala")
  ResponseEntity<Visao> consultar(@CookieValue(name = CookieAssento.NOME) Optional<String> token) {
    if (token.filter(valor -> !valor.isEmpty()).isEmpty()) {
      return ResponseEntity.noContent().build();
    }
    Visao visao = salas.consultar(token);
    return ResponseEntity.ok().eTag(etag(visao)).body(visao);
  }

  @PostMapping("/sala/pecas")
  Visao colocar(
      @CookieValue(name = CookieAssento.NOME) Optional<String> token,
      @RequestBody Pedidos.Colocar pedido) {
    return salas.colocar(token, pedido.peca(), pedido.lugar(), pedido.versaoEsperada());
  }

  @PostMapping("/sala/sinal")
  Visao sinalizar(
      @CookieValue(name = CookieAssento.NOME) Optional<String> token,
      @RequestBody Pedidos.Sinalizar pedido) {
    return salas.sinalizar(token, pedido.peca(), pedido.lugar());
  }

  @PostMapping("/sala/pronto")
  Visao confirmar(
      @CookieValue(name = CookieAssento.NOME) Optional<String> token,
      @RequestBody Pedidos.Pronto pedido) {
    return salas.confirmar(token, pedido.pronto(), pedido.versao());
  }

  @PostMapping("/sala/ajustar")
  Visao pedirAjuste(@CookieValue(name = CookieAssento.NOME) Optional<String> token) {
    return salas.pedirAjuste(token);
  }

  @PostMapping("/sala/ajustar/recusar")
  Visao recusarAjuste(@CookieValue(name = CookieAssento.NOME) Optional<String> token) {
    return salas.recusarAjuste(token);
  }

  /** Toque na abertura do encontro; sem corpo. */
  @PostMapping("/sala/abertura")
  Visao tocarAbertura(@CookieValue(name = CookieAssento.NOME) Optional<String> token) {
    return salas.tocarAbertura(token);
  }

  @PostMapping("/sala/sair")
  ResponseEntity<Void> sair(@CookieValue(name = CookieAssento.NOME) Optional<String> token) {
    salas.sair(token);
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, CookieAssento.expirar())
        .build();
  }

  private String etag(Visao visao) {
    byte[] resumo = Segredos.sha256(json.writeValueAsBytes(visao));
    return "\"" + HexFormat.of().formatHex(resumo, 0, BYTES_ETAG) + "\"";
  }
}
