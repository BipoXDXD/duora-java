package bipotheking.net.duora.conta;

import bipotheking.net.duora.nucleo.Idioma;

/** O idioma dos e-mails e avisos de uma conta, para o que sai sem um pedido dela. */
public interface IdiomaDaConta {

  /** Conta que não existe mais dá português, o padrão do site. */
  Idioma de(ContaId conta);
}
