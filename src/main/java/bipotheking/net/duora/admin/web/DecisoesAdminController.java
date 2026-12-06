package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.Moderacao;
import bipotheking.net.duora.moderacao.ResultadoDaAcao;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Decisões administrativas sobre denúncias pendentes (confirmar ou descartar). */
@RestController
@RequestMapping("/api/admin/denuncias")
class DecisoesAdminController {

  private final Moderacao moderacao;

  DecisoesAdminController(Moderacao moderacao) {
    this.moderacao = Objects.requireNonNull(moderacao, "moderacao");
  }

  @PostMapping("/{id}/confirmar")
  ResultadoDaAcao confirmar(
      @PathVariable UUID id,
      @ContaAtual ContaId admin,
      @RequestBody(required = false) @Nullable NotaRequisicao corpo) {
    return moderacao.confirmarDenuncia(admin, id, NotaRequisicao.de(corpo));
  }

  @PostMapping("/{id}/descartar")
  ResultadoDaAcao descartar(
      @PathVariable UUID id,
      @ContaAtual ContaId admin,
      @RequestBody(required = false) @Nullable NotaRequisicao corpo) {
    return moderacao.descartarDenuncia(admin, id, NotaRequisicao.de(corpo));
  }
}
