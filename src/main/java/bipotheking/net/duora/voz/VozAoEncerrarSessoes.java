package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.AoEncerrarSessoes;
import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Encerra chamadas/ocupações de voz após o DELETE de sessões e antes do encerramento de streams
 * ({@code @Order(200)}). Na suspensão standalone drena aqui; na exclusão já drenada é no-op.
 */
@Component
@Order(100)
class VozAoEncerrarSessoes implements AoEncerrarSessoes {

  private final CorteDeVoz corte;

  VozAoEncerrarSessoes(CorteDeVoz corte) {
    this.corte = Objects.requireNonNull(corte);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void encerradas(ContaId conta) {
    corte.encerrarDaContaJaAutorizada(conta);
    if (PreparaCortesAoSuspenderConta.emSuspensao(conta)
        || PreparaCortesAoBanirConta.emBanimento(conta)) {
      corte.drenarNaTransacao();
    }
  }
}
