package bipotheking.net.duora.sala.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** A fila de espera (tabela {@code fila_espera}, V53). */
public interface RepositorioDaFila {

  /** Põe a conta na fila; se ela já está, nada muda e devolve {@code false}. */
  boolean inserir(ContaId conta, Instant entrouEm, boolean deTeste);

  Optional<EntradaNaFila> daConta(ContaId conta);

  /** Tira a conta da fila; devolve {@code false} se ela não estava. */
  boolean remover(ContaId conta);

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

  /** Anota desde quando a conta está sem a tela aberta; {@code null} limpa a ausência. */
  void marcarAusencia(ContaId conta, @Nullable Instant desde);

  /** Liga a entrada ao encontro aberto para o par. */
  void parear(ContaId conta, String encontroId, String cenarioId, Instant pareadoEm);

  /** Desfaz o par: a conta volta a esperar, com a mesma hora de chegada e sem ausência. */
  void devolver(ContaId conta);
}
