package bipotheking.net.duora.conexao.web;

import bipotheking.net.duora.conexao.CodigoConexao;
import bipotheking.net.duora.conexao.ConexaoResumo;
import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conexao.ConsultasDaConexao;
import bipotheking.net.duora.conexao.PerfilDaConexao;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.web.IdiomaDoPedido;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Revogação privada: participantes repetindo recebem a mesma resposta vazia. */
@RestController
@RequestMapping("/api/conexoes")
class ConexoesController {

  private final Conexoes conexoes;
  private final ConsultasDaConexao consultas;

  ConexoesController(Conexoes conexoes, ConsultasDaConexao consultas) {
    this.conexoes = conexoes;
    this.consultas = consultas;
  }

  @GetMapping
  List<ConexaoResumo> listar(
      @ContaAtual SessaoAtiva sessao,
      @RequestParam(defaultValue = "false") boolean ocultas,
      HttpServletRequest request) {
    return consultas.listar(sessao.conta(), ocultas, IdiomaDoPedido.de(request));
  }

  @GetMapping("/{id}/perfil")
  PerfilDaConexao perfil(
      @ContaAtual SessaoAtiva sessao, @PathVariable String id, HttpServletRequest request) {
    return consultas
        .perfil(uuid(id), sessao.conta(), IdiomaDoPedido.de(request))
        .orElseThrow(CodigoConexao.CONEXAO_INEXISTENTE::erro);
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void desfazer(@ContaAtual SessaoAtiva sessao, @PathVariable String id) {
    conexoes.desfazer(uuid(id), sessao.conta());
  }

  private static UUID uuid(String id) {
    UUID uuid;
    try {
      uuid = UUID.fromString(id);
    } catch (IllegalArgumentException _) {
      throw CodigoConexao.CONEXAO_INEXISTENTE.erro();
    }
    return uuid;
  }
}
