package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.EstadoDaFila;
import bipotheking.net.duora.moderacao.ResumoDaFila;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Visão agregada do estado das filas de moderação para o painel administrativo. */
@RestController
class ResumoAdminController {

  private final ResumoDaFila resumo;

  ResumoAdminController(ResumoDaFila resumo) {
    this.resumo = Objects.requireNonNull(resumo, "resumo");
  }

  @GetMapping("/api/admin/resumo")
  EstadoDaFila resumo(@ContaAtual ContaId admin) {
    return resumo.agora();
  }
}
