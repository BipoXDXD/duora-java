package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.Auditoria;
import bipotheking.net.duora.moderacao.PaginaDeAuditoria;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.web.CodigoWeb;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Leitura administrativa paginada (keyset) da trilha de auditoria imutável. */
@RestController
class AuditoriaController {

  private final Auditoria auditoria;

  AuditoriaController(Auditoria auditoria) {
    this.auditoria = auditoria;
  }

  @GetMapping("/api/admin/auditoria")
  PaginaDeAuditoria listar(
      @RequestParam(name = "antesDe", required = false) @Nullable Long antesDe,
      @ContaAtual ContaId admin) {
    if (antesDe != null && antesDe <= 0) {
      throw new ErroDeNegocio(CodigoWeb.REQUISICAO_INVALIDA, "O cursor antesDe deve ser positivo.");
    }
    return auditoria.pagina(Optional.ofNullable(antesDe), Auditoria.LIMITE_MAXIMO);
  }
}
