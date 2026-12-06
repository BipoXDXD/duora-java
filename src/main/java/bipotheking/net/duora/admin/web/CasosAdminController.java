package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.admin.CodigoAdmin;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.CasoDeAbusoDetalhe;
import bipotheking.net.duora.moderacao.CasoDeAbusoResumo;
import bipotheking.net.duora.moderacao.CasosDeAbusoInfantil;
import bipotheking.net.duora.moderacao.CodigoModeracao;
import bipotheking.net.duora.moderacao.Moderacao;
import bipotheking.net.duora.moderacao.PacoteDeReporte;
import bipotheking.net.duora.moderacao.ResultadoDaAcao;
import bipotheking.net.duora.web.CodigoWeb;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Painel restrito dos casos manuais de abuso infantil / CSAM ({@code V125}). */
@RestController
@RequestMapping("/api/admin/casos")
class CasosAdminController {

  private static final MediaType WEBP = MediaType.parseMediaType("image/webp");
  private static final Set<String> ORIGENS_VALIDAS = Set.of("CLOUDFLARE", "ADMIN", "DENUNCIA");

  private final CasosDeAbusoInfantil casos;
  private final Moderacao moderacao;

  CasosAdminController(CasosDeAbusoInfantil casos, Moderacao moderacao) {
    this.casos = Objects.requireNonNull(casos, "casos");
    this.moderacao = Objects.requireNonNull(moderacao, "moderacao");
  }

  record AbrirCasoRequisicao(
      @Nullable UUID imagemId,
      @Nullable String origem,
      @Nullable UUID contaSuspeita,
      @Nullable UUID denunciaId) {}

  record AbrirCasoResposta(UUID id, String situacao) {}

  record RegistrarReporteRequisicao(@Nullable String protocolo) {}

  @GetMapping
  List<CasoDeAbusoResumo> pendentes(
      @RequestParam(name = "pagina", defaultValue = "0") int pagina, @ContaAtual ContaId admin) {
    if (pagina < 0 || pagina > CasosDeAbusoInfantil.PAGINA_MAXIMA) {
      throw CodigoAdmin.PAGINA_INVALIDA.erro();
    }
    return casos.pendentes(pagina);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  AbrirCasoResposta abrir(@RequestBody AbrirCasoRequisicao corpo, @ContaAtual ContaId admin) {
    if (corpo.imagemId() == null
        || corpo.origem() == null
        || !ORIGENS_VALIDAS.contains(corpo.origem())) {
      throw CodigoWeb.corpoInvalido();
    }
    UUID id =
        moderacao.abrirCasoDeAbusoInfantil(
            admin,
            corpo.imagemId(),
            corpo.origem(),
            Optional.ofNullable(corpo.contaSuspeita()).map(ContaId::new),
            Optional.ofNullable(corpo.denunciaId()));
    return new AbrirCasoResposta(id, "ABERTO");
  }

  @GetMapping("/{id}")
  CasoDeAbusoDetalhe detalhe(@PathVariable UUID id, @ContaAtual ContaId admin) {
    return casos.detalhe(id).orElseThrow(CodigoModeracao.CASO_INEXISTENTE::erro);
  }

  @GetMapping("/{id}/imagem")
  ResponseEntity<Resource> imagem(
      @PathVariable String id, @ContaAtual ContaId admin, HttpServletResponse resposta) {
    UUID casoUuid = parseUuid(id).orElseThrow(CodigoModeracao.CASO_INEXISTENTE::erro);
    Resource recurso = casos.lerImagem(casoUuid, admin);
    resposta.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
    resposta.setHeader("X-Content-Type-Options", "nosniff");
    resposta.setHeader(HttpHeaders.CONTENT_DISPOSITION, "inline");
    return ResponseEntity.ok().contentType(WEBP).body(recurso);
  }

  @GetMapping("/{id}/pacote")
  PacoteDeReporte pacote(@PathVariable UUID id, @ContaAtual ContaId admin) {
    return casos.pacote(id).orElseThrow(CodigoModeracao.CASO_INEXISTENTE::erro);
  }

  @PostMapping("/{id}/reporte")
  ResultadoDaAcao registrarReporte(
      @PathVariable UUID id,
      @RequestBody(required = false) @Nullable RegistrarReporteRequisicao corpo,
      @ContaAtual ContaId admin) {
    if (corpo == null || corpo.protocolo() == null) {
      throw CodigoModeracao.PROTOCOLO_INVALIDO.erro();
    }
    return moderacao.registrarReporte(admin, id, corpo.protocolo());
  }

  @PostMapping("/{id}/apagar-material")
  ResultadoDaAcao apagarMaterial(@PathVariable UUID id, @ContaAtual ContaId admin) {
    return moderacao.apagarMaterial(admin, id);
  }

  private static Optional<UUID> parseUuid(String valor) {
    try {
      return Optional.of(UUID.fromString(valor));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }
}
