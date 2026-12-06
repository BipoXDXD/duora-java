package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.admin.CodigoAdmin;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.CodigoModeracao;
import bipotheking.net.duora.moderacao.DenunciaNaFila;
import bipotheking.net.duora.moderacao.DetalheDaDenuncia;
import bipotheking.net.duora.moderacao.FilaDeDenuncias;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Fila paginada de denúncias pendentes e detalhe unificado para o painel administrativo. */
@RestController
@RequestMapping("/api/admin/denuncias")
class DenunciasAdminController {

  private final FilaDeDenuncias fila;

  DenunciasAdminController(FilaDeDenuncias fila) {
    this.fila = fila;
  }

  @GetMapping
  List<DenunciaNaFila> pendentes(
      @RequestParam(name = "pagina", defaultValue = "0") int pagina, @ContaAtual ContaId admin) {
    if (pagina < 0 || pagina > FilaDeDenuncias.PAGINA_MAXIMA) {
      throw CodigoAdmin.PAGINA_INVALIDA.erro();
    }
    return fila.pendentes(pagina);
  }

  @GetMapping("/{id}")
  DetalheDaDenuncia detalhe(@PathVariable UUID id, @ContaAtual ContaId admin) {
    return fila.detalhe(id).orElseThrow(CodigoModeracao.DENUNCIA_INEXISTENTE::erro);
  }
}
