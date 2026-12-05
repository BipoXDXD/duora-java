package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.ContextoResolvido;
import bipotheking.net.duora.moderacao.EfeitoDaDenunciaRegistrada;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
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

/** Prepara a coleta e corta a voz do contexto de conexão sem desfazer o vínculo nem o histórico. */
@Component
class VozAoDenunciarConexao implements EfeitoDaDenunciaRegistrada {

  private static final Set<TipoDeContextoDenuncia> TIPOS =
      Set.of(TipoDeContextoDenuncia.CONEXAO, TipoDeContextoDenuncia.MENSAGEM_CONEXAO);

  private final CorteDeVoz corte;

  VozAoDenunciarConexao(CorteDeVoz corte) {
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
    conexaoId.ifPresent(id ->
        corte.encerrarContextoJaAutorizado(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, id.toString())));
    corte.drenarNaTransacao();
  }
}
