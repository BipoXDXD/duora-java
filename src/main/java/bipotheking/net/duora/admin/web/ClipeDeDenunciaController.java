package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.admin.Administradores;
import bipotheking.net.duora.admin.CodigoAdmin;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.moderacao.ClipesDeVoz;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Download administrativo restrito da evidência de áudio associada a uma denúncia. */
@RestController
class ClipeDeDenunciaController {

  private static final MediaType AUDIO_WAV = MediaType.parseMediaType("audio/wav");

  private final Administradores administradores;
  private final ClipesDeVoz clipes;

  ClipeDeDenunciaController(Administradores administradores, ClipesDeVoz clipes) {
    this.administradores = administradores;
    this.clipes = clipes;
  }

  @GetMapping("/api/admin/denuncias/{id}/clipe")
  ResponseEntity<byte[]> baixar(@PathVariable UUID id, @ContaAtual SessaoAtiva sessao) {
    administradores.exigir(sessao);
    byte[] wav = clipes.ler(id).orElseThrow(CodigoAdmin.CLIPE_INEXISTENTE::erro);
    return ResponseEntity.ok()
        .contentType(AUDIO_WAV)
        .cacheControl(CacheControl.noStore())
        .header("X-Content-Type-Options", "nosniff")
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename("clipe-" + id + ".wav").build().toString())
        .body(wav);
  }
}
