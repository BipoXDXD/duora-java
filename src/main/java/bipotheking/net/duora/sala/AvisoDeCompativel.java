package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.pareamento.Candidato;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.Pareamento;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.PerfilDeFila;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.push.AvisosDePush;
import bipotheking.net.duora.push.InscricoesDePush;
import bipotheking.net.duora.push.InscritaSemAviso;
import bipotheking.net.duora.push.TipoDePush;
import bipotheking.net.duora.sala.dominio.TravaDoAviso;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Avisa pelo push quem está fora da fila que alguém compatível espera por um encontro. Só das 8h às
 * 22h de São Paulo, no máximo um aviso por conta a cada 24 horas e até {@code
 * duora.push.aviso.maximo} avisos por rodada, e uma rodada por vez em qualquer instância (trava
 * consultiva do PostgreSQL). Conta pausada, com o perfil incompleto, na fila ou num encontro não
 * recebe; par vetado não conta como compatível. Os avisos entram na outbox na transação da rodada:
 * um rollback não deixa nenhum.
 */
@Service
public class AvisoDeCompativel {

  private static final Logger LOG = LoggerFactory.getLogger(AvisoDeCompativel.class);

  private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
  private static final LocalTime INICIO_DOS_AVISOS = LocalTime.of(8, 0);
  private static final LocalTime FIM_DOS_AVISOS = LocalTime.of(22, 0);

  /** Intervalo mínimo entre dois avisos para a mesma conta. */
  static final Duration INTERVALO_ENTRE_AVISOS = Duration.ofHours(24);

  /**
   * A menor diferença que o {@code timestamptz} do PostgreSQL guarda. O aviso dado há exatamente
   * {@link #INTERVALO_ENTRE_AVISOS} já não segura o próximo, e {@code inscritasSemAvisoDesde} só
   * devolve aviso anterior ao limite.
   */
  private static final Duration RESOLUCAO_DO_BANCO = Duration.ofNanos(1_000);

  /**
   * Quantas páginas de inscritas (de {@code maximo} cada) uma rodada lê, no máximo: inscritas que
   * nunca podem ser avisadas (pausadas, sem par possível) não seguram as de trás, e o custo da
   * rodada continua limitado.
   */
  static final int PAGINAS_POR_RODADA = 10;

  private final Fila fila;
  private final InscricoesDePush inscricoes;
  private final AvisosDePush avisos;
  private final Perfis perfis;
  private final Pareamento pareamento;
  private final VetosDePar vetos;
  private final AberturaDeEncontro abertura;
  private final TravaDoAviso trava;
  private final TransactionTemplate transacao;
  private final ConfigDoPareamento config;
  private final Clock relogio;
  private final int maximo;

  AvisoDeCompativel(
      Fila fila,
      InscricoesDePush inscricoes,
      AvisosDePush avisos,
      Perfis perfis,
      Pareamento pareamento,
      VetosDePar vetos,
      AberturaDeEncontro abertura,
      TravaDoAviso trava,
      TransactionTemplate transacao,
      ConfigDoPareamento config,
      Clock relogio,
      @Value("${duora.push.aviso.maximo}") int maximo) {
    if (maximo < 1) {
      throw new IllegalArgumentException("duora.push.aviso.maximo precisa ser pelo menos 1");
    }
    this.fila = fila;
    this.inscricoes = inscricoes;
    this.avisos = avisos;
    this.perfis = perfis;
    this.pareamento = pareamento;
    this.vetos = vetos;
    this.abertura = abertura;
    this.trava = trava;
    this.transacao = transacao;
    this.config = config;
    this.relogio = relogio;
    this.maximo = maximo;
  }

  /**
   * Uma rodada de avisos, numa transação. Fora do horário, volta sem consultar nada; com outra
   * rodada em andamento (com a trava), volta sem avisar ninguém.
   *
   * @return quantas contas foram avisadas
   */
  public int executar() {
    Instant agora = relogio.instant();
    if (foraDoHorario(agora)) {
      return 0;
    }
    int avisadas = Objects.requireNonNull(transacao.execute(_ -> avisar(agora)));
    if (avisadas > 0) {
      LOG.info("Aviso de compatível para {} contas", avisadas);
    }
    return avisadas;
  }

  private int avisar(Instant agora) {
    if (!trava.travar()) {
      return 0;
    }
    List<Candidato> naFila = fila.esperandoDesde(agora);
    Instant limite = agora.minus(config.ciclo());
    List<Candidato> esperando = naFila.stream().filter(c -> !c.entrouEm().isAfter(limite)).toList();
    if (esperando.isEmpty()) {
      return 0;
    }
    Set<ContaId> contasNaFila = naFila.stream().map(Candidato::conta).collect(Collectors.toSet());
    Instant desde = agora.minus(INTERVALO_ENTRE_AVISOS).plus(RESOLUCAO_DO_BANCO);
    int avisadas = 0;
    @Nullable InscritaSemAviso cursor = null;
    for (int pagina = 0; pagina < PAGINAS_POR_RODADA && avisadas < maximo; pagina++) {
      List<InscritaSemAviso> inscritas = inscricoes.inscritasSemAvisoDesde(desde, cursor, maximo);
      List<ContaId> foraDaFila =
          inscritas.stream()
              .map(InscritaSemAviso::conta)
              .filter(conta -> !contasNaFila.contains(conta))
              .filter(conta -> abertura.encontroAtivoDe(conta).isEmpty())
              .toList();
      avisadas += avisarCompativeis(foraDaFila, esperando, agora, maximo - avisadas);
      if (inscritas.size() < maximo) {
        break;
      }
      cursor = inscritas.getLast();
    }
    return avisadas;
  }

  /**
   * Avisa, na ordem, as contas prontas para a fila e compatíveis, sem veto, com alguém que espera.
   *
   * @return quantas foram avisadas, no máximo {@code restantes}
   */
  private int avisarCompativeis(
      List<ContaId> contas, List<Candidato> esperando, Instant agora, int restantes) {
    if (contas.isEmpty()) {
      return 0;
    }
    Map<ContaId, PerfilDeFila> prontas = perfis.paraFila(contas);
    List<ContaId> envolvidas = new ArrayList<>(prontas.keySet());
    esperando.forEach(candidato -> envolvidas.add(candidato.conta()));
    Set<ParDeContas> vetados = vetos.vetadosEntre(envolvidas);
    int avisadas = 0;
    for (ContaId conta : contas) {
      if (avisadas == restantes) {
        break;
      }
      PerfilDeFila perfil = prontas.get(conta);
      if (perfil != null && haCompativel(Candidato.de(conta, agora, perfil), esperando, vetados)) {
        avisos.registrar(conta, TipoDePush.COMPATIVEL);
        avisadas++;
      }
    }
    return avisadas;
  }

  private boolean haCompativel(
      Candidato candidato, List<Candidato> esperando, Set<ParDeContas> vetados) {
    return esperando.stream()
        .anyMatch(outro ->
            pareamento.compativeis(candidato, outro)
                && !vetados.contains(ParDeContas.de(candidato.conta(), outro.conta())));
  }

  private static boolean foraDoHorario(Instant agora) {
    LocalTime hora = agora.atZone(FUSO).toLocalTime();
    return hora.isBefore(INICIO_DOS_AVISOS) || !hora.isBefore(FIM_DOS_AVISOS);
  }
}
