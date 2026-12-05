package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.sala.dominio.RepositorioDaFila;
import java.util.Collection;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Guarda compartilhada dos escritores, antes do registry e das linhas de conexão. */
@Component
public class GuardasDeContas {

  private final RepositorioDaFila fila;

  GuardasDeContas(RepositorioDaFila fila) {
    this.fila = fila;
  }

  /** Reutiliza as chaves efetivas e a ordem das travas já usadas pela fila e pela exclusão. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void travar(Collection<ContaId> contas) {
    fila.travarContasParaEncontro(contas);
  }
}
