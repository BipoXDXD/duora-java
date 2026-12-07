package bipotheking.net.duora.piloto.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/** Persistência das métricas diárias consolidadas em {@code metrica_diaria}. */
public interface RepositorioDeMetricas {

  void gravar(LocalDate dia, Map<String, Long> valores, Instant calculadaEm);

  Map<LocalDate, Map<String, Long>> ler(LocalDate de, LocalDate ate);

  Map<String, Long> somarDesde(LocalDate inicio);

  Optional<LocalDate> primeiroDia();

  boolean tentarTrava(String chave);
}
