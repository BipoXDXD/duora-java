package bipotheking.net.duora.piloto.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.piloto.ConfiguracaoDoPiloto;
import bipotheking.net.duora.piloto.EstadoDoPiloto;
import bipotheking.net.duora.web.CodigoWeb;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Painel administrativo do piloto: leitura do estado ao vivo, abertura do cadastro e capacidade.
 */
@RestController
@RequestMapping("/api/admin/piloto")
class PilotoAdminController {

  private final ConfiguracaoDoPiloto configuracao;

  PilotoAdminController(ConfiguracaoDoPiloto configuracao) {
    this.configuracao = Objects.requireNonNull(configuracao, "configuracao");
  }

  record AbrirCadastroRequisicao(@Nullable Boolean aberto) {}

  record CapacidadeRequisicao(@Nullable Integer maximo) {}

  @GetMapping
  EstadoDoPiloto estado(@ContaAtual ContaId admin) {
    return configuracao.estado();
  }

  @PutMapping("/cadastro")
  ResponseEntity<Void> abrirCadastro(
      @ContaAtual ContaId admin, @RequestBody AbrirCadastroRequisicao corpo) {
    if (corpo.aberto() == null) {
      throw CodigoWeb.corpoInvalido();
    }
    configuracao.abrirCadastro(admin, corpo.aberto());
    return ResponseEntity.noContent().build();
  }

  @PutMapping("/capacidade")
  ResponseEntity<Void> definirCapacidade(
      @ContaAtual ContaId admin, @RequestBody CapacidadeRequisicao corpo) {
    if (corpo.maximo() == null) {
      throw CodigoWeb.corpoInvalido();
    }
    configuracao.definirCapacidade(admin, corpo.maximo());
    return ResponseEntity.noContent().build();
  }
}
