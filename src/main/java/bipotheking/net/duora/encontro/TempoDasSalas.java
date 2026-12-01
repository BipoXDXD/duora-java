package bipotheking.net.duora.encontro;

import java.time.Instant;

/** Instante compartilhado das salas; produção consulta o banco depois da guarda. */
@FunctionalInterface
public interface TempoDasSalas {
  Instant agora();
}
