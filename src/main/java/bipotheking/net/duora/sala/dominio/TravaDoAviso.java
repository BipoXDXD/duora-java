package bipotheking.net.duora.sala.dominio;

/** A trava da rodada do aviso de compatível: só uma rodada por vez, em qualquer instância. */
public interface TravaDoAviso {

  /**
   * Tenta a trava, presa à transação atual (some no commit ou no rollback). Devolve {@code false},
   * sem esperar, se outra rodada está com ela.
   */
  boolean travar();
}
