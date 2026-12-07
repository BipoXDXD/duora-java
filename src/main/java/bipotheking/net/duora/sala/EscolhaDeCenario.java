package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.sala.dominio.SorteioDeCenario;
import java.util.List;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Escolhe o cenário de um encontro entre os sorteáveis do catálogo ({@code
 * duora.cenarios.sorteaveis}), preferindo o que ninguém do par jogou.
 */
@Service
public class EscolhaDeCenario {

  private static final Logger LOG = LoggerFactory.getLogger(EscolhaDeCenario.class);

  private final CatalogoDeCenarios catalogo;
  private final HistoricoDeCenarios historico;
  private final RandomGenerator aleatorio;
  private final @Nullable ApplicationEventPublisher eventos;

  EscolhaDeCenario(
      CatalogoDeCenarios catalogo, HistoricoDeCenarios historico, RandomGenerator aleatorio) {
    this(catalogo, historico, aleatorio, null);
  }

  @Autowired
  EscolhaDeCenario(
      CatalogoDeCenarios catalogo,
      HistoricoDeCenarios historico,
      RandomGenerator aleatorio,
      @Nullable ApplicationEventPublisher eventos) {
    this.catalogo = catalogo;
    this.historico = historico;
    this.aleatorio = aleatorio;
    this.eventos = eventos;
  }

  /** O cenário do encontro pareado: o sorteável jogado por menos pessoas do par. */
  public String sortearPara(ContaId a, ContaId b) {
    String sorteado =
        SorteioDeCenario.sortear(historico.jogados(a), historico.jogados(b), ids(), aleatorio);
    registrarSorteio(sorteado, "pareamento");
    return sorteado;
  }

  /** O cenário do convite privado sem escolha: o sorteio só conhece o histórico de quem cria. */
  public String sortearPara(ContaId criador) {
    String sorteado =
        SorteioDeCenario.sortear(historico.jogados(criador), Set.of(), ids(), aleatorio);
    registrarSorteio(sorteado, "privado");
    return sorteado;
  }

  private void registrarSorteio(String cenarioId, String origem) {
    LOG.info("Cenário sorteado (cenario={}, origem={})", cenarioId, origem);
    if (eventos != null) {
      eventos.publishEvent(new CenarioSorteado(cenarioId, origem));
    }
  }

  public boolean sorteavel(String cenarioId) {
    return ids().contains(cenarioId);
  }

  /** Os sorteáveis, na ordem do catálogo. */
  public List<Cenario> sorteaveis() {
    return catalogo.sorteaveis();
  }

  private List<String> ids() {
    return catalogo.sorteaveis().stream().map(Cenario::id).toList();
  }
}
