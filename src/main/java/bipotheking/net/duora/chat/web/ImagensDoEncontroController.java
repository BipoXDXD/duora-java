package bipotheking.net.duora.chat.web;

import bipotheking.net.duora.chat.CodigoChat;
import bipotheking.net.duora.chat.ImagensDoEncontro;
import bipotheking.net.duora.chat.MensagemVisao;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Envio e leitura privada de imagens do encontro em andamento. */
@RestController
@RequestMapping("/api/encontro/imagens")
class ImagensDoEncontroController {

  private static final MediaType WEBP = MediaType.parseMediaType("image/webp");

  private final ImagensDoEncontro imagens;

  ImagensDoEncontroController(ImagensDoEncontro imagens) {
    this.imagens = imagens;
  }

  /**
   * Sem {@code consumes} para a sessão ser conferida antes da análise do tipo de mídia. Recebe o
   * campo multipart {@code imagem} e responde 201 com a mensagem criada.
   */
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  MensagemVisao enviar(@ContaAtual SessaoAtiva sessao, @RequestPart("imagem") MultipartFile imagem)
      throws IOException {
    return imagens.enviar(sessao, imagem.getBytes());
  }

  @GetMapping("/{id}/{variante}")
  ResponseEntity<Resource> abrir(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable String id,
      @PathVariable String variante,
      HttpServletResponse resposta) {
    Variante pedida = variante(variante).orElseThrow(CodigoChat.IMAGEM_INEXISTENTE::erro);
    UUID imagemId = uuid(id).orElseThrow(CodigoChat.IMAGEM_INEXISTENTE::erro);
    Resource recurso =
        imagens.abrir(sessao, imagemId, pedida).orElseThrow(CodigoChat.IMAGEM_INEXISTENTE::erro);
    resposta.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
    resposta.setHeader(HttpHeaders.CONTENT_DISPOSITION, "inline");
    return ResponseEntity.ok().contentType(WEBP).body(recurso);
  }

  private static Optional<UUID> uuid(String texto) {
    try {
      return Optional.of(UUID.fromString(texto));
    } catch (IllegalArgumentException malformado) {
      return Optional.empty();
    }
  }

  private static Optional<Variante> variante(String sufixo) {
    return Arrays.stream(Variante.values())
        .filter(candidata -> candidata.sufixo().equals(sufixo))
        .findFirst();
  }
}
