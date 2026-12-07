package bipotheking.net.duora.piloto;

import bipotheking.net.duora.piloto.dominio.NomesDeMetricas;
import bipotheking.net.duora.piloto.dominio.RepositorioDeMetricas;
import bipotheking.net.duora.piloto.dominio.Totais;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Agrega as contagens persistidas desde o início do piloto para alimentar o critério de sucesso.
 */
@Service
public class TotaisDoPiloto {

  private final RepositorioDeMetricas repositorio;

  TotaisDoPiloto(RepositorioDeMetricas repositorio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
  }

  @Transactional(readOnly = true)
  public Totais desde(LocalDate inicio) {
    Objects.requireNonNull(inicio, "inicio");
    return deMapa(repositorio.somarDesde(inicio));
  }

  public static Totais deMapa(Map<String, Long> mapa) {
    Objects.requireNonNull(mapa, "mapa");
    return new Totais(
        mapa.getOrDefault(NomesDeMetricas.ENCONTROS_CONCLUIDOS, 0L),
        mapa.getOrDefault(NomesDeMetricas.ESTREANTES, 0L),
        mapa.getOrDefault(NomesDeMetricas.RETORNARAM_14D, 0L),
        mapa.getOrDefault(NomesDeMetricas.FEEDBACK_SIM, 0L),
        mapa.getOrDefault(NomesDeMetricas.FEEDBACK_TALVEZ, 0L),
        mapa.getOrDefault(NomesDeMetricas.FEEDBACK_NAO, 0L),
        mapa.getOrDefault(NomesDeMetricas.DENUNCIAS, 0L),
        mapa.getOrDefault(NomesDeMetricas.DENUNCIAS_RESOLVIDAS, 0L),
        mapa.getOrDefault(NomesDeMetricas.DENUNCIAS_NO_PRAZO, 0L));
  }

  public static Map<String, Long> somarLinhas(List<LinhaDeMetricas> linhas) {
    Map<String, Long> totais = new LinkedHashMap<>();
    for (String nome : NomesDeMetricas.TODOS) {
      totais.put(nome, 0L);
    }
    for (LinhaDeMetricas linha : linhas) {
      for (String nome : NomesDeMetricas.TODOS) {
        long valor = linha.valores().getOrDefault(nome, 0L);
        if (NomesDeMetricas.ESPERA_VAGA_MAX_SEGUNDOS.equals(nome)) {
          totais.put(nome, Math.max(totais.get(nome), valor));
        } else {
          totais.put(nome, totais.get(nome) + valor);
        }
      }
    }
    return Collections.unmodifiableMap(totais);
  }
}
