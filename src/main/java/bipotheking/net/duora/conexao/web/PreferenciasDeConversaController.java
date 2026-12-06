package bipotheking.net.duora.conexao.web;

import bipotheking.net.duora.conexao.CodigoConexao;
import bipotheking.net.duora.conexao.PreferenciasDeConversa;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.web.CodigoWeb;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Ocultação e avisos afetam somente a pessoa autenticada. */
@RestController
@RequestMapping("/api/conexoes/{id}")
class PreferenciasDeConversaController {

  private final PreferenciasDeConversa preferencias;

  PreferenciasDeConversaController(PreferenciasDeConversa preferencias) {
    this.preferencias = preferencias;
  }

  record AvisosJson(@Nullable Object ativos) {
    @Override
    public String toString() {
      return "AvisosJson[***]";
    }
  }

  @PostMapping("/ocultar")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void ocultar(@PathVariable String id, @ContaAtual SessaoAtiva sessao) {
    preferencias.ocultar(uuid(id), sessao, true);
  }

  @DeleteMapping("/ocultar")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void mostrar(@PathVariable String id, @ContaAtual SessaoAtiva sessao) {
    preferencias.ocultar(uuid(id), sessao, false);
  }

  @PutMapping("/avisos")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void avisos(
      @PathVariable String id, @ContaAtual SessaoAtiva sessao, @RequestBody AvisosJson corpo) {
    if (!(corpo.ativos() instanceof Boolean ativos)) {
      throw CodigoWeb.corpoInvalido();
    }
    preferencias.avisos(uuid(id), sessao, ativos);
  }

  private static UUID uuid(String id) {
    try {
      return UUID.fromString(id);
    } catch (IllegalArgumentException _) {
      throw CodigoConexao.CONEXAO_INEXISTENTE.erro();
    }
  }
}
