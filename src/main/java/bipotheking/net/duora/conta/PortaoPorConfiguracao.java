package bipotheking.net.duora.conta;

import org.springframework.beans.factory.annotation.Value;

/** Portão de cadastro guiado pela configuração {@code duora.cadastro.aberto}. */
public class PortaoPorConfiguracao implements PortaoDeCadastro {

  private final boolean cadastroAberto;

  public PortaoPorConfiguracao(@Value("${duora.cadastro.aberto:true}") boolean cadastroAberto) {
    this.cadastroAberto = cadastroAberto;
  }

  @Override
  public boolean cadastroAberto() {
    return cadastroAberto;
  }
}
