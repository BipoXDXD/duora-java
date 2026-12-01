package bipotheking.net.duora.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.web.BancoDeTeste;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

class ExclusaoDosEncontrosTest extends BancoDeTeste {
  @Autowired private Salas salas;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private ContasDeTeste contas;

  @Test
  void exclusaoEncerraTodasAsSalasLegadasDaContaComMotivoHonesto() {
    ContaId ana = contas.criarAtiva().id();
    ContaId bruno = contas.criarAtiva().id();
    ContaId caio = contas.criarAtiva().id();
    ContaId davi = contas.criarAtiva().id();
    // Simula as duas salas que a versão anterior permitia para a mesma conta.
    Sala primeira = pareada("primeira", ana, bruno);
    Sala segunda = pareada("segunda", ana, caio);
    Sala alheia = pareada("alheia", bruno, davi);
    Set<Sala> legado = ConcurrentHashMap.newKeySet();
    legado.addAll(Set.of(primeira, segunda, alheia));
    ReflectionTestUtils.setField(salas, "todas", legado);
    try {
      exclusao.excluir(ana, true);

      for (Sala sala : Set.of(primeira, segunda)) {
        assertThatThrownBy(() -> sala.consultar(Assento.B))
            .isInstanceOfSatisfying(
                ErroApi.class,
                erro -> {
                  assertThat(erro.extras()).containsEntry("motivo", "CONTA_EXCLUIDA");
                  assertThat(erro.getMessage()).isEqualTo("A outra pessoa saiu do Duora.");
                });
      }
      assertThat(alheia.ativa()).isTrue();
    } finally {
      salas.esquecerTodas();
    }
  }

  private Sala pareada(String id, ContaId a, ContaId b) {
    return Sala.pareada(
        id,
        new Participante(Assento.A, Apelido.de("Pessoa A"), "a", a),
        new Participante(Assento.B, Apelido.de("Pessoa B"), "b", b),
        Terraco.CENARIO,
        relogio,
        LimitesSala.PADRAO);
  }
}
