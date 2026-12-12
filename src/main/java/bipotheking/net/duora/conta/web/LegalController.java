package bipotheking.net.duora.conta.web;

import bipotheking.net.duora.conta.CodigoLegal;
import bipotheking.net.duora.conta.DocumentoLegal;
import bipotheking.net.duora.conta.DocumentosLegais;
import bipotheking.net.duora.conta.EncarregadoDeDados;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.web.IdiomaDoPedido;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API pública dos documentos legais, sem sessão, no idioma do pedido. O {@code Cache-Control:
 * no-store} vem do filtro de {@code /api}: o texto muda de versão sem aviso e o cadastro precisa
 * aceitar a atual.
 */
@RestController
@RequestMapping("/api/legal")
class LegalController {

  private final DocumentosLegais documentos;

  LegalController(DocumentosLegais documentos) {
    this.documentos = documentos;
  }

  @GetMapping("/versoes")
  Versoes versoes(HttpServletRequest request) {
    Idioma idioma = IdiomaDoPedido.de(request);
    return new Versoes(
        new Versao(documentos.atual(DocumentoLegal.TERMOS, idioma).versao()),
        new Versao(documentos.atual(DocumentoLegal.PRIVACIDADE, idioma).versao()),
        documentos.contato(),
        Encarregado.de(documentos.encarregado(), idioma));
  }

  @GetMapping("/{documento}")
  Documento documento(@PathVariable String documento, HttpServletRequest request) {
    DocumentoLegal legal =
        DocumentoLegal.doCaminho(documento)
            .orElseThrow(() ->
                new ErroDeNegocio(CodigoLegal.DOCUMENTO_INEXISTENTE, "Esse documento não existe."));
    Idioma idioma = IdiomaDoPedido.de(request);
    return new Documento(documentos.atual(legal, idioma).versao(), documentos.html(legal, idioma));
  }

  record Versao(String versao) {}

  record Versoes(Versao termos, Versao privacidade, String contato, Encarregado encarregado) {}

  /** Forma pública do encarregado, separada do record de configuração. */
  record Encarregado(String nome, String email) {

    static Encarregado de(EncarregadoDeDados configurado, Idioma idioma) {
      return new Encarregado(configurado.nome(idioma), configurado.email());
    }
  }

  record Documento(String versao, String html) {}
}
