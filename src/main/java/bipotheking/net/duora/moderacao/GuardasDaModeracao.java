package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.pareamento.ParDeContas;

/** Donos de recursos travam o par depois de A/R, antes dos efeitos da moderação. */
public interface GuardasDaModeracao {

  void travarPar(ParDeContas par);
}
