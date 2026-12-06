package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.admin.CodigoAdmin;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.FilaDeDenuncias;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Leitura restrita das imagens preservadas na evidência de denúncias. */
@RestController
class ImagensAdminController {

  private static final MediaType WEBP = MediaType.parseMediaType("image/webp");

  private final FilaDeDenuncias fila;

  ImagensAdminController(FilaDeDenuncias fila) {
    this.fila = fila;
  }

  @GetMapping("/api/admin/denuncias/{id}/imagens/{imagemId}/{variante}")
  ResponseEntity<Resource> abrir(
      @PathVariable String id,
      @PathVariable String imagemId,
      @PathVariable String variante,
      @ContaAtual ContaId admin,
      HttpServletResponse resposta) {
    UUID denunciaUuid = parseUuid(id).orElseThrow(CodigoAdmin.IMAGEM_INEXISTENTE::erro);
    UUID imagemUuid = parseUuid(imagemId).orElseThrow(CodigoAdmin.IMAGEM_INEXISTENTE::erro);
    Variante pedida = parseVariante(variante).orElseThrow(CodigoAdmin.IMAGEM_INEXISTENTE::erro);
    Resource recurso =
        fila.imagemDaEvidencia(denunciaUuid, imagemUuid, pedida)
            .orElseThrow(CodigoAdmin.IMAGEM_INEXISTENTE::erro);
    resposta.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
    resposta.setHeader("X-Content-Type-Options", "nosniff");
    resposta.setHeader(HttpHeaders.CONTENT_DISPOSITION, "inline");
    return ResponseEntity.ok().contentType(WEBP).body(recurso);
  }

  private static Optional<UUID> parseUuid(String valor) {
    try {
      return Optional.of(UUID.fromString(valor));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }

  private static Optional<Variante> parseVariante(String sufixo) {
    return Arrays.stream(Variante.values())
        .filter(candidata -> candidata.sufixo().equals(sufixo))
        .findFirst();
  }
}
