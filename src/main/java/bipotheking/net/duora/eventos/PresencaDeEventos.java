package bipotheking.net.duora.eventos;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import java.util.Collection;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Presença compartilhada vigente; mapas de emissores de uma JVM não autorizam avisos. */
@Component
public class PresencaDeEventos {
  private final RepositorioDeStreams streams;

  public PresencaDeEventos(RepositorioDeStreams streams) {
    this.streams = streams;
  }

  public Set<ContaId> conectadas(Collection<ContaId> contas) {
    return streams.conectadas(contas);
  }
}
