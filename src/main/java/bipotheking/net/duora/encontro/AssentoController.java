package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Compatibilidade da reivindicação antiga, ainda com sessão revalidada na transação. O cookie
 * emitido aqui não autoriza os endpoints anônimos; o cliente novo usa a conta em /api/encontro.
 * Encontro inexistente, encerrado ou alheio responde o mesmo 404, sem revelar o id.
 */
@RestController
@RequestMapping("/api/encontros")
class AssentoController {

  private final Encontros salas;
  private final AcessoAoEncontro acesso;

  AssentoController(Encontros salas, AcessoAoEncontro acesso) {
    this.salas = salas;
    this.acesso = acesso;
  }

  @PostMapping("/{id}/assento")
  ResponseEntity<Visao> reivindicar(
      @ContaAtual SessaoAtiva sessao, @PathVariable("id") String encontroId) {
    return acesso.executar(
        sessao,
        () -> {
          Encontros.Entrada entrada = salas.reivindicar(encontroId, sessao.conta());
          return ResponseEntity.ok()
              .header(HttpHeaders.SET_COOKIE, CookieAssento.emitir(entrada.token()))
              .body(entrada.visao());
        });
  }
}
