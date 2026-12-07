package bipotheking.net.duora.conta;

/**
 * Portão que controla se novas contas podem iniciar cadastro no ambiente atual. Contas existentes e
 * contas de teste ({@code @teste.duora.invalid}) continuam entrando mesmo com o portão fechado.
 */
public interface PortaoDeCadastro {

  boolean cadastroAberto();

  default boolean aceitaNovaConta(boolean emailDeTeste) {
    return emailDeTeste || cadastroAberto();
  }
}
