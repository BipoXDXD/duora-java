package bipotheking.net.duora.moderacao.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.moderacao.ClipesDeVoz;
import bipotheking.net.duora.web.CodigoWeb;
import java.io.IOException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Upload autenticado de clipe WAV consentido vinculado a uma denúncia do próprio autor. */
@RestController
class ClipeDeVozController {

  private final ClipesDeVoz clipes;

  ClipeDeVozController(ClipesDeVoz clipes) {
    this.clipes = clipes;
  }

  @PostMapping("/api/denuncias/{id}/clipe")
  @ResponseStatus(HttpStatus.CREATED)
  void enviar(
      @PathVariable UUID id,
      @ContaAtual SessaoAtiva sessao,
      @RequestPart("audio") MultipartFile audio,
      @RequestParam(name = "consentimento", required = false) @Nullable String consentimentoBruto)
      throws IOException {
    boolean consentimento = parseConsentimento(consentimentoBruto);
    clipes.receber(id, sessao.conta(), audio.getBytes(), consentimento);
  }

  private static boolean parseConsentimento(@Nullable String bruto) {
    if ("true".equals(bruto)) {
      return true;
    }
    if ("false".equals(bruto)) {
      return false;
    }
    throw CodigoWeb.corpoInvalido();
  }
}
