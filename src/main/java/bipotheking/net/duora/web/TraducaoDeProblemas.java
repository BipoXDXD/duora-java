package bipotheking.net.duora.web;

import bipotheking.net.duora.nucleo.Idioma;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Troca os textos do problema para o idioma do pedido, na saída da resposta. O resto do código só
 * conhece a frase em português. O {@code codigo} e os campos extras não mudam, exceto o {@code
 * motivo} quando é uma frase fixa: o texto livre da moderação passa intacto.
 *
 * <p>Frase sem tradução sai em português e deixa um aviso no log. Com {@code duora.idioma.estrito}
 * (só nos testes) ela lança, em qualquer idioma: assim cada recusa exercitada cobra a tradução.
 */
@RestControllerAdvice
class TraducaoDeProblemas implements ResponseBodyAdvice<Object> {

  private static final Logger LOG = LoggerFactory.getLogger(TraducaoDeProblemas.class);
  private static final String CODIGO = "codigo";
  private static final String MENSAGEM = "mensagem";
  private static final String MOTIVO = "motivo";

  private final MensagensEmIngles ingles;
  private final boolean estrito;

  TraducaoDeProblemas(
      MensagensEmIngles ingles, @Value("${duora.idioma.estrito:false}") boolean estrito) {
    this.ingles = Objects.requireNonNull(ingles, "ingles");
    this.estrito = estrito;
  }

  @Override
  public boolean supports(
      MethodParameter retorno, Class<? extends HttpMessageConverter<?>> conversor) {
    return true;
  }

  @Override
  public @Nullable Object beforeBodyWrite(
      @Nullable Object corpo,
      MethodParameter retorno,
      MediaType tipo,
      Class<? extends HttpMessageConverter<?>> conversor,
      ServerHttpRequest pedido,
      ServerHttpResponse resposta) {
    if (corpo instanceof ProblemDetail problema
        && pedido instanceof ServletServerHttpRequest servlet) {
      boolean emIngles = IdiomaDoPedido.de(servlet.getServletRequest()) == Idioma.EN;
      if (emIngles || estrito) {
        traduzir(problema, emIngles);
      }
    }
    return corpo;
  }

  private void traduzir(ProblemDetail problema, boolean emIngles) {
    Map<String, Object> campos =
        Objects.requireNonNullElse(problema.getProperties(), Map.<String, Object>of());
    Object codigo = campos.get(CODIGO);
    @Nullable String titulo = emIngles(problema.getTitle(), codigo);
    @Nullable String detalhe = emIngles(problema.getDetail(), codigo);
    @Nullable String mensagem =
        campos.get(MENSAGEM) instanceof String texto ? emIngles(texto, codigo) : null;
    if (!emIngles) {
      return;
    }
    problema.setTitle(titulo);
    problema.setDetail(detalhe);
    if (mensagem != null) {
      problema.setProperty(MENSAGEM, mensagem);
    }
    if (campos.get(MOTIVO) instanceof String motivo) {
      problema.setProperty(MOTIVO, ingles.de(motivo).orElse(motivo));
    }
  }

  private @Nullable String emIngles(@Nullable String portugues, @Nullable Object codigo) {
    if (portugues == null) {
      return null;
    }
    return ingles
        .de(portugues)
        .orElseGet(() -> {
          if (estrito) {
            throw new IllegalStateException(
                "Falta em " + MensagensEmIngles.ARQUIVO + ": \"" + portugues + "\"");
          }
          LOG.warn("Erro {} sem texto em inglês", codigo);
          return portugues;
        });
  }
}
