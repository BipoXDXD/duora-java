package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Verificação básica de sessão administrativa ativa. */
@RestController
class AdminController {

  @GetMapping("/api/admin/eu")
  EuAdmin eu(@ContaAtual ContaId admin) {
    return new EuAdmin(true);
  }

  record EuAdmin(boolean admin) {}
}
