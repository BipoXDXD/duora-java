package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.admin.CodigoAdmin;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.DenunciaPublicaPendente;
import bipotheking.net.duora.conta.DenunciasPublicas;
import bipotheking.net.duora.moderacao.FilaDeDenuncias;
import bipotheking.net.duora.moderacao.Moderacao;
import bipotheking.net.duora.moderacao.ResultadoDaAcao;
import bipotheking.net.duora.moderacao.SlasDaFila;
import java.time.Instant;
import java.util.Comparator;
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

/** Fila paginada e resolução administrativa de denúncias enviadas pelo canal público. */
@RestController
@RequestMapping("/api/admin/denuncias-publicas")
class DenunciasPublicasAdminController {

  private static final int TAMANHO_PAGINA = 50;

  private final DenunciasPublicas denunciasPublicas;
  private final SlasDaFila slas;
  private final Moderacao moderacao;

  DenunciasPublicasAdminController(
      DenunciasPublicas denunciasPublicas, SlasDaFila slas, Moderacao moderacao) {
    this.denunciasPublicas = Objects.requireNonNull(denunciasPublicas, "denunciasPublicas");
    this.slas = Objects.requireNonNull(slas, "slas");
    this.moderacao = Objects.requireNonNull(moderacao, "moderacao");
  }

  record DenunciaPublicaAdmin(
      UUID id,
      String motivo,
      String severidade,
      String descricao,
      @Nullable String referencia,
      @Nullable String emailContato,
      Instant criadaEm,
      Instant prazo,
      boolean vencida) {}

  @GetMapping
  List<DenunciaPublicaAdmin> pendentes(
      @RequestParam(name = "pagina", defaultValue = "0") int pagina, @ContaAtual ContaId admin) {
    if (pagina < 0 || pagina > FilaDeDenuncias.PAGINA_MAXIMA) {
      throw CodigoAdmin.PAGINA_INVALIDA.erro();
    }
    List<DenunciaPublicaPendente> lista =
        denunciasPublicas.pendentes(pagina * TAMANHO_PAGINA, TAMANHO_PAGINA);
    Instant agora = slas.agora();
    return lista.stream()
        .map(item -> {
          Instant prazo = slas.prazoDenunciaPublica(item.motivo(), item.criadaEm());
          return new DenunciaPublicaAdmin(
              item.id(),
              item.motivo(),
              slas.severidadeDenunciaPublica(item.motivo()),
              item.descricao(),
              item.referencia(),
              item.emailContato(),
              item.criadaEm(),
              prazo,
              slas.vencida(prazo, agora));
        })
        .sorted(
            Comparator.comparing(DenunciaPublicaAdmin::prazo)
                .thenComparing(DenunciaPublicaAdmin::id))
        .toList();
  }

  @PostMapping("/{id}/resolver")
  ResultadoDaAcao resolver(
      @PathVariable UUID id,
      @ContaAtual ContaId admin,
      @RequestBody(required = false) @Nullable NotaRequisicao corpo) {
    return moderacao.resolverDenunciaPublica(admin, id, NotaRequisicao.de(corpo));
  }
}
