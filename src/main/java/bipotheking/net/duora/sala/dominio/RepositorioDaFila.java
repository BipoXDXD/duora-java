package bipotheking.net.duora.sala.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.sala.EstadoNaFila;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** A fila de espera (tabela {@code fila_espera}, V53). */
public interface RepositorioDaFila {

  /**
   * Serializa criação/aceitação de encontro com a exclusão das contas até o fim da transação. Usa
   * namespace próprio, deduplica e ordena as chaves efetivas para conjuntos. Quem materializa sala
   * ou histórico relê os perfis depois desta barreira; a exclusão a toma antes dos deletes.
   *
   * @throws org.springframework.transaction.IllegalTransactionStateException sem transação
   */
  void travarContasParaEncontro(Collection<ContaId> contas);

  /** Põe a conta na fila; se ela já está, nada muda e devolve {@code false}. */
  boolean inserir(ContaId conta, Instant entrouEm, boolean deTeste);

  Optional<EntradaNaFila> daConta(ContaId conta);

  /** Tira a conta da fila; devolve a linha que saiu, ou vazio se ela não estava. */
  Optional<EntradaNaFila> remover(ContaId conta);

  /**
   * A posição da conta entre quem ainda espera, por ordem de chegada (empate pela conta), a partir
   * de 1; 0 se ela não está esperando.
   */
  int posicaoDe(ContaId conta);

  /** Quem ainda espera e entrou até {@code limite}, por ordem de chegada. */
  List<EntradaNaFila> esperandoDesde(Instant limite);

  /** Quantas contas estão na fila, esperando ou pareadas. */
  long tamanho();

  /**
   * Tenta a trava do ciclo de pareamento, presa à transação atual: só um ciclo por vez, em qualquer
   * instância. Devolve {@code false}, sem esperar, se outro ciclo está com ela.
   */
  boolean travarCiclo();

  /**
   * Trava e lê até {@code limite} entradas, esperando ou pareadas, por ordem de chegada (empate
   * pela conta). Linhas presas por outra transação ficam para o próximo ciclo.
   */
  List<EntradaNaFila> travarLote(int limite);

  /**
   * Completa o acompanhamento de um encontro que atravessou o lote, travando suas linhas mesmo além
   * do limite. Vazio se alguma linha ainda existente está presa por outra transação: o ciclo adia
   * esse encontro. Uma lista com uma linha indica que a outra realmente saiu da fila.
   */
  Optional<List<EntradaNaFila>> travarEncontro(String encontroId);

  /** Anota desde quando a conta está sem a tela aberta; {@code null} limpa a ausência. */
  void marcarAusencia(ContaId conta, @Nullable Instant desde);

  /** Liga a entrada ao encontro aberto para o par. */
  void parear(ContaId conta, String encontroId, String cenarioId, Instant pareadoEm);

  /** Desfaz o par: a conta volta a esperar, com a mesma hora de chegada e sem ausência. */
  void devolver(ContaId conta);

  /**
   * O último {@code fila.estado} gravado de cada conta, numa consulta só. Fica de fora a conta sem
   * nenhum, com um que não se lê mais, ou cujo aviso mais recente da fila é um {@code fila.pareado}
   * (o estado gravado antes dele não vale mais para o cliente).
   */
  Map<ContaId, EstadoNaFila> ultimosEstadosPublicados(Collection<ContaId> contas);
}
