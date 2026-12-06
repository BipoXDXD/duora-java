package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.admin.AvisoLegalAdmin;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Disparo administrativo sob demanda do aviso de atualização dos Termos e Privacidade v2. */
@RestController
@RequestMapping("/api/admin/legal")
class AvisoLegalAdminController {

  private final AvisoLegalAdmin avisoLegal;

  AvisoLegalAdminController(AvisoLegalAdmin avisoLegal) {
    this.avisoLegal = Objects.requireNonNull(avisoLegal, "avisoLegal");
  }

  record AvisoLegalResposta(int enviados) {}

  @PostMapping("/avisar-mudanca")
  AvisoLegalResposta avisarMudanca(@ContaAtual ContaId admin) {
    return new AvisoLegalResposta(avisoLegal.enviar(admin));
  }
}
