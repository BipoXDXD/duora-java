package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Forma um par de verdade, pela fila e pelo ciclo, para os testes que precisam de um encontro
 * aberto (esta etapa e a 5). Entra por {@code @Import(EncontrosDeTeste.class)}, que traz junto a
 * {@link EntregaEspia}: quem usa chama {@link EntregaEspia#esquecer} antes de cada teste.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import(EntregaEspia.class)
public class EncontrosDeTeste {

  private final Fila fila;
  private final CicloDePareamento ciclo;
  private final EntregaEspia espia;
  private final JdbcClient jdbc;

  EncontrosDeTeste(Fila fila, CicloDePareamento ciclo, EntregaEspia espia, JdbcClient jdbc) {
    this.fila = fila;
    this.ciclo = ciclo;
    this.espia = espia;
    this.jdbc = jdbc;
  }

  /**
   * Deixa os perfis das duas só com amizade, põe as duas na fila com a tela aberta e roda um ciclo.
   *
   * @return o id do encontro aberto para as duas
   * @throws IllegalStateException se o ciclo não juntou as duas (ex.: par vetado, outra conta na
   *     fila, capacidade cheia)
   */
  public String parear(ContaDeTeste a, ContaDeTeste b) {
    for (ContaDeTeste conta : List.of(a, b)) {
      soAmizade(conta);
      fila.entrar(conta.id(), Optional.empty());
      espia.conectar(conta.id());
    }
    ciclo.executar();
    String encontro = encontroDe(a);
    if (!encontro.equals(encontroDe(b))) {
      throw new IllegalStateException("O ciclo juntou as contas com outras pessoas");
    }
    return encontro;
  }

  private void soAmizade(ContaDeTeste conta) {
    jdbc.sql("delete from namoro where conta_id = :conta")
        .param("conta", conta.id().valor())
        .update();
    jdbc.sql("update perfil set quer_amizade = true, quer_namoro = false where conta_id = :conta")
        .param("conta", conta.id().valor())
        .update();
  }

  private String encontroDe(ContaDeTeste conta) {
    return fila.estado(conta.id())
        .map(EstadoNaFila::encontroId)
        .orElseThrow(() -> new IllegalStateException("O ciclo não pareou a conta"));
  }
}
