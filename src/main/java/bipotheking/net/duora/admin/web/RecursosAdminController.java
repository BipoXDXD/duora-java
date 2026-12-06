package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.admin.CodigoAdmin;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.Moderacao;
import bipotheking.net.duora.moderacao.RecursoNaFila;
import bipotheking.net.duora.moderacao.Recursos;
import bipotheking.net.duora.moderacao.ResultadoDaAcao;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Fila e decisão administrativa sobre pedidos de revisão contra banimento (carência de 24 h). */
@RestController
@RequestMapping("/api/admin/recursos")
class RecursosAdminController {

  private final Recursos recursos;
  private final Moderacao moderacao;

  RecursosAdminController(Recursos recursos, Moderacao moderacao) {
    this.recursos = Objects.requireNonNull(recursos, "recursos");
    this.moderacao = Objects.requireNonNull(moderacao, "moderacao");
  }

  @GetMapping
  List<RecursoNaFila> pendentes(
      @RequestParam(name = "pagina", defaultValue = "0") int pagina, @ContaAtual ContaId admin) {
    if (pagina < 0 || pagina > Recursos.PAGINA_MAXIMA) {
      throw CodigoAdmin.PAGINA_INVALIDA.erro();
    }
    return recursos.pendentes(pagina);
  }

  @PostMapping("/{id}/manter")
  ResultadoDaAcao manter(
      @PathVariable UUID id,
      @ContaAtual ContaId admin,
      @RequestBody(required = false) @Nullable NotaRequisicao corpo) {
    return moderacao.manterBanimento(admin, id, NotaRequisicao.de(corpo));
  }

  @PostMapping("/{id}/reverter")
  ResultadoDaAcao reverter(
      @PathVariable UUID id,
      @ContaAtual ContaId admin,
      @RequestBody(required = false) @Nullable NotaRequisicao corpo) {
    return moderacao.reverterBanimento(admin, id, NotaRequisicao.de(corpo));
  }
}
