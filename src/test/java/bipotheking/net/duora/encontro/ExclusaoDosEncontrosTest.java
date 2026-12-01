package bipotheking.net.duora.encontro;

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
  @Autowired private Encontros salas;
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
    Encontro primeira = pareada("primeira", ana, bruno);
    Encontro segunda = pareada("segunda", ana, caio);
    Encontro alheia = pareada("alheia", bruno, davi);
    FixtureDeSalas.Memoria legado = new FixtureDeSalas.Memoria(relogio);
    String tokenPrimeiro = Segredos.resumo("legado-primeiro");
    String tokenSegundo = Segredos.resumo("legado-segundo");
    primeira.reivindicar(bruno, tokenPrimeiro);
    segunda.reivindicar(caio, tokenSegundo);
    for (Encontro sala : Set.of(primeira, segunda, alheia)) {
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
                  assertThat(erro.codigo()).isEqualTo(Codigo.SALA_INEXISTENTE);
                });
      }
      for (String id : Set.of("primeira", "segunda")) {
        var encerrada = legado.porId(id).orElseThrow();
        assertThat(encerrada.motivo()).isEqualTo("CONTA_EXCLUIDA");
        assertThat(encerrada.conteudo()).isNull();
      }
      assertThat(salas.encontroAtivo("alheia")).isTrue();
    } finally {
      ReflectionTestUtils.setField(salas, "repositorio", anterior);
    }
  }

  private Encontro pareada(String id, ContaId a, ContaId b) {
    return Encontro.pareada(
        id,
        new Participante(Assento.A, Apelido.de("Pessoa A"), "a", a),
        new Participante(Assento.B, Apelido.de("Pessoa B"), "b", b),
        Terraco.CENARIO,
        relogio,
        LimitesSala.PADRAO);
  }
}
