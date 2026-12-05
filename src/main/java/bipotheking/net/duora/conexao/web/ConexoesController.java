package bipotheking.net.duora.conexao.web;

import bipotheking.net.duora.conexao.CodigoConexao;
import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Revogação privada: participantes repetindo recebem a mesma resposta vazia. */
@RestController
@RequestMapping("/api/conexoes")
class ConexoesController {

  private final Conexoes conexoes;

  ConexoesController(Conexoes conexoes) {
    this.conexoes = conexoes;
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void desfazer(@ContaAtual SessaoAtiva sessao, @PathVariable String id) {
    UUID uuid;
    try {
      uuid = UUID.fromString(id);
    } catch (IllegalArgumentException _) {
      throw CodigoConexao.CONEXAO_INEXISTENTE.erro();
    }
    conexoes.desfazer(uuid, sessao.conta());
  }
}
