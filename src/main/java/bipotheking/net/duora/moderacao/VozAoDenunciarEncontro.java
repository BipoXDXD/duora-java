package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.CorteDeVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Prepara a coleta e aplica o corte de voz após os efeitos da denúncia em encontros. */
@Component
class VozAoDenunciarEncontro implements EfeitoDaDenunciaRegistrada {

  private static final Set<TipoDeContextoDenuncia> TIPOS =
      Set.of(
          TipoDeContextoDenuncia.ENCONTRO,
          TipoDeContextoDenuncia.MENSAGEM_ENCONTRO,
          TipoDeContextoDenuncia.IMAGEM_ENCONTRO);

  private final CorteDeVoz corte;

  VozAoDenunciarEncontro(CorteDeVoz corte) {
    this.corte = Objects.requireNonNull(corte);
  }

  @Override
  public Set<TipoDeContextoDenuncia> tipos() {
    return TIPOS;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void preparar() {
    corte.reunirNaTransacao();
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void aplicar(
      UUID denunciaId, ContaId denunciante, ContextoResolvido contexto, Optional<UUID> conexaoId) {
    contexto
        .encontroId()
        .ifPresent(encontroId ->
            corte.encerrarContextoJaAutorizado(
                new ContextoDeVoz(TipoDeContexto.ENCONTRO, encontroId)));
    corte.drenarNaTransacao();
  }
}
