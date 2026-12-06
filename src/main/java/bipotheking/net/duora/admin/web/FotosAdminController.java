package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.admin.CodigoAdmin;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.FilaDeDenuncias;
import bipotheking.net.duora.moderacao.Moderacao;
import bipotheking.net.duora.moderacao.ResultadoDaAcao;
import bipotheking.net.duora.moderacao.SlasDaFila;
import bipotheking.net.duora.perfil.FilaDeFotos;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.perfil.FotoPendente;
import bipotheking.net.duora.perfil.PerfilPublico;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Fila administrativa, leitura restrita e decisão sobre fotos de perfil pendentes. */
@RestController
@RequestMapping("/api/admin/fotos")
class FotosAdminController {

  private static final int TAMANHO_PAGINA = 50;
  private static final String CONTA_EXCLUIDA = "Conta excluída";
  private static final MediaType WEBP = MediaType.parseMediaType("image/webp");

  private final FilaDeFotos filaDeFotos;
  private final Perfis perfis;
  private final SlasDaFila slas;
  private final Moderacao moderacao;

  FotosAdminController(
      FilaDeFotos filaDeFotos, Perfis perfis, SlasDaFila slas, Moderacao moderacao) {
    this.filaDeFotos = Objects.requireNonNull(filaDeFotos, "filaDeFotos");
    this.perfis = Objects.requireNonNull(perfis, "perfis");
    this.slas = Objects.requireNonNull(slas, "slas");
    this.moderacao = Objects.requireNonNull(moderacao, "moderacao");
  }

  record FotoAdminVisao(
      UUID id, UUID contaId, String apelido, Instant enviadaEm, Instant prazo, boolean vencida) {}

  @GetMapping
  List<FotoAdminVisao> pendentes(
      @RequestParam(name = "pagina", defaultValue = "0") int pagina, @ContaAtual ContaId admin) {
    if (pagina < 0 || pagina > FilaDeDenuncias.PAGINA_MAXIMA) {
      throw CodigoAdmin.PAGINA_INVALIDA.erro();
    }
    if (pagina > 0) {
      return List.of();
    }
    List<FotoPendente> fotos = filaDeFotos.pendentes(TAMANHO_PAGINA);
    Instant agora = slas.agora();
    Map<ContaId, String> apelidos = new HashMap<>();
    return fotos.stream()
        .map(foto -> {
          Instant prazo = slas.prazoDaFoto(foto.enviadaEm());
          String apelido =
              apelidos.computeIfAbsent(
                  foto.conta(),
                  conta ->
                      perfis.publico(conta).map(PerfilPublico::apelido).orElse(CONTA_EXCLUIDA));
          return new FotoAdminVisao(
              foto.id().valor(),
              foto.conta().valor(),
              apelido,
              foto.enviadaEm(),
              prazo,
              slas.vencida(prazo, agora));
        })
        .toList();
  }

  @GetMapping("/{id}/nitida")
  ResponseEntity<Resource> nitida(
      @PathVariable String id, @ContaAtual ContaId admin, HttpServletResponse resposta) {
    UUID fotoUuid = parseUuid(id).orElseThrow(CodigoAdmin.IMAGEM_INEXISTENTE::erro);
    Resource recurso =
        filaDeFotos
            .lerParaAdmin(new FotoId(fotoUuid), Variante.NITIDA)
            .orElseThrow(CodigoAdmin.IMAGEM_INEXISTENTE::erro);
    resposta.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
    resposta.setHeader("X-Content-Type-Options", "nosniff");
    resposta.setHeader(HttpHeaders.CONTENT_DISPOSITION, "inline");
    return ResponseEntity.ok().contentType(WEBP).body(recurso);
  }

  @PostMapping("/{id}/aprovar")
  ResultadoDaAcao aprovar(@PathVariable UUID id, @ContaAtual ContaId admin) {
    return moderacao.aprovarFoto(admin, new FotoId(id));
  }

  @PostMapping("/{id}/recusar")
  ResultadoDaAcao recusar(
      @PathVariable UUID id,
      @ContaAtual ContaId admin,
      @RequestBody(required = false) @Nullable NotaRequisicao corpo) {
    return moderacao.recusarFoto(admin, new FotoId(id), NotaRequisicao.de(corpo));
  }

  @PostMapping("/{id}/recusar-e-banir")
  ResultadoDaAcao recusarEBanir(
      @PathVariable UUID id,
      @ContaAtual ContaId admin,
      @RequestBody(required = false) @Nullable NotaRequisicao corpo) {
    return moderacao.recusarFotoEBanir(admin, new FotoId(id), NotaRequisicao.de(corpo));
  }

  private static Optional<UUID> parseUuid(String valor) {
    try {
      return Optional.of(UUID.fromString(valor));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }
}
