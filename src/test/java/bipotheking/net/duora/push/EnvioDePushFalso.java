package bipotheking.net.duora.push;

import bipotheking.net.duora.nucleo.Idioma;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Primary;

/**
 * {@link EnvioDePush} de teste: anota cada envio e responde o resultado que o teste escolheu. Entra
 * por {@code @Import(EnvioDePushFalso.class)} e vence o envio da aplicação ({@code @Primary}). O
 * contexto é dividido entre os testes: quem usa chama {@link #esquecer} antes de cada um.
 */
@TestConfiguration(proxyBeanMethods = false)
@Primary
public class EnvioDePushFalso implements EnvioDePush {

  /** Um envio anotado. */
  public record Enviado(UUID inscricao, TipoDePush tipo) {}

  private final List<Enviado> enviados = new CopyOnWriteArrayList<>();
  private final List<Idioma> idiomas = new CopyOnWriteArrayList<>();
  private volatile ResultadoDoEnvio resultado = ResultadoDoEnvio.ENTREGUE;

  /** O que os próximos envios respondem. */
  public void responder(ResultadoDoEnvio resultado) {
    this.resultado = resultado;
  }

  /** Os envios, na ordem. */
  public List<Enviado> enviados() {
    return List.copyOf(enviados);
  }

  /** O idioma de cada envio, na mesma ordem. */
  public List<Idioma> idiomas() {
    return List.copyOf(idiomas);
  }

  /** Volta ao estado inicial: nada anotado, todo envio entregue. */
  public void esquecer() {
    enviados.clear();
    idiomas.clear();
    resultado = ResultadoDoEnvio.ENTREGUE;
  }

  @Override
  public ResultadoDoEnvio enviar(InscricaoDePush inscricao, TipoDePush tipo) {
    enviados.add(new Enviado(inscricao.id(), tipo));
    return resultado;
  }

  @Override
  public ResultadoDoEnvio enviar(InscricaoDePush inscricao, ConteudoDePush conteudo) {
    idiomas.add(conteudo.idioma());
    return enviar(inscricao, conteudo.tipo());
  }
}
