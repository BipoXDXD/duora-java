package bipotheking.net.duora.conta.web;

import bipotheking.net.duora.conta.EntradaDeTeste;
import bipotheking.net.duora.conta.EntradaDeTeste.ResultadoDaEntradaDeTeste;
import bipotheking.net.duora.web.IdiomaDoPedido;
import bipotheking.net.duora.web.OrigemDaRequisicao;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Rota de entrada isolada para testes automatizados ({@code POST /api/teste/sessao}), ativa somente
 * quando {@code duora.teste.habilitado=true}.
 */
@RestController
@RequestMapping("/api/teste")
@ConditionalOnProperty(name = "duora.teste.habilitado", havingValue = "true")
class EntradaDeTesteController {

  private final EntradaDeTeste entradaDeTeste;
  private final CookieSessao cookie;
  private final OrigemDaRequisicao origem;

  EntradaDeTesteController(
      EntradaDeTeste entradaDeTeste, CookieSessao cookie, OrigemDaRequisicao origem) {
    this.entradaDeTeste = entradaDeTeste;
    this.cookie = cookie;
    this.origem = origem;
  }

  /** O Spring MVC pode logar o corpo em DEBUG: e-mail e nascimento ficam ocultos. */
  record PedidoDeSessaoDeTesteJson(@Nullable String email, @Nullable LocalDate nascimento) {

    @Override
    public String toString() {
      return "PedidoDeSessaoDeTesteJson[email=***, nascimento=***]";
    }
  }

  record RespostaDeSessaoDeTeste(String contaId, boolean cadastroConcluido, boolean verificada) {}

  @PostMapping("/sessao")
  ResponseEntity<RespostaDeSessaoDeTeste> abrirSessao(
      @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false)
          @Nullable String autorizacao,
      @RequestBody PedidoDeSessaoDeTesteJson corpo,
      HttpServletRequest request) {
    ResultadoDaEntradaDeTeste resultado =
        entradaDeTeste.entrar(
            autorizacao,
            corpo.email(),
            corpo.nascimento(),
            origem.de(request),
            IdiomaDoPedido.de(request));
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, cookie.emitir(resultado.tokenDaSessao()))
        .body(
            new RespostaDeSessaoDeTeste(
                resultado.contaId().toString(),
                resultado.cadastroConcluido(),
                resultado.verificada()));
  }
}
