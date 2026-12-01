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
    // O protocolo novo impede duplicatas no PG. Esta porta de teste conserva a regressão
    // de limpeza de aggregates legados, sem enfraquecer a constraint produtiva de conta única.
    Sala primeira = pareada("primeira", ana, bruno);
    Sala segunda = pareada("segunda", ana, caio);
    Sala alheia = pareada("alheia", bruno, davi);
    FixtureDeSalas.Memoria legado = new FixtureDeSalas.Memoria(relogio);
    String tokenPrimeiro = Segredos.resumo("legado-primeiro");
    String tokenSegundo = Segredos.resumo("legado-segundo");
    primeira.reivindicar(bruno, tokenPrimeiro);
    segunda.reivindicar(caio, tokenSegundo);
    for (Sala sala : Set.of(primeira, segunda, alheia)) {
      legado.gravar(sala.registro());
    }
    Object anterior = ReflectionTestUtils.getField(salas, "repositorio");
    ReflectionTestUtils.setField(salas, "repositorio", legado);
    try {
      exclusao.excluir(ana, true);

      for (String token : Set.of("legado-primeiro", "legado-segundo")) {
        assertThatThrownBy(() -> salas.consultar(java.util.Optional.of(token)))
            .isInstanceOfSatisfying(
                ErroApi.class,
                erro -> {
                  assertThat(erro.extras()).containsEntry("motivo", "CONTA_EXCLUIDA");
                  assertThat(erro.getMessage()).isEqualTo("A outra pessoa saiu do Duora.");
                });
      }
      assertThat(salas.encontroAtivo("alheia")).isTrue();
    } finally {
      ReflectionTestUtils.setField(salas, "repositorio", anterior);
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
