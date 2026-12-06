package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.notificacao.Outbox;
import java.time.Clock;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Captura na mesma transação da denúncia o conteúdo do denunciado em {@code evidencia_denuncia} e
 * agenda na outbox a cópia durável das imagens envolvidas.
 */
@Component
class CapturaDeEvidencia {

  private final Map<TipoDeContextoDenuncia, ConteudoDenunciado> provedores;
  private final RepositorioDeEvidenciaDenuncia repositorio;
  private final Outbox outbox;
  private final Clock relogio;

  CapturaDeEvidencia(
      List<ConteudoDenunciado> provedores,
      RepositorioDeEvidenciaDenuncia repositorio,
      Outbox outbox,
      Clock relogio) {
    this.provedores = mapear(Objects.requireNonNull(provedores, "provedores"));
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.outbox = Objects.requireNonNull(outbox, "outbox");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  private static Map<TipoDeContextoDenuncia, ConteudoDenunciado> mapear(
      List<ConteudoDenunciado> lista) {
    Map<TipoDeContextoDenuncia, ConteudoDenunciado> mapa =
        new EnumMap<>(TipoDeContextoDenuncia.class);
    for (ConteudoDenunciado provedor : lista) {
      for (TipoDeContextoDenuncia tipo : provedor.tipos()) {
        if (mapa.putIfAbsent(tipo, provedor) != null) {
          throw new IllegalStateException(
              "ConteudoDenunciado duplicado para contexto de denúncia: " + tipo);
        }
      }
    }
    for (TipoDeContextoDenuncia tipo : TipoDeContextoDenuncia.values()) {
      if (!mapa.containsKey(tipo)) {
        throw new IllegalStateException(
            "ConteudoDenunciado ausente para contexto de denúncia: " + tipo);
      }
    }
    return Map.copyOf(mapa);
  }

  @EventListener
  void aoRegistrarDenuncia(DenunciaRegistrada evento) {
    ConteudoDenunciado provedor = Objects.requireNonNull(provedores.get(evento.contexto().tipo()));
    ConteudoParaRevisao conteudo = provedor.capturar(evento.contexto(), evento.denunciado());
    boolean inserida =
        repositorio.guardarSePendenteEAusente(evento.id(), conteudo, relogio.instant());
    if (!inserida) {
      return;
    }
    String titular = "denuncia:" + evento.id();
    for (ItemRevisado item : conteudo.itens()) {
      item.imagemId()
          .ifPresent(imagemId ->
              outbox.registrar(
                  CopiaDeImagensDaEvidencia.TIPO,
                  titular,
                  new CopiaDeImagensDaEvidencia.Carga(evento.id(), imagemId)));
    }
  }
}
