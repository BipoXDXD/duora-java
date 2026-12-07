package bipotheking.net.duora.piloto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.sala.Fila;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ConfiguracaoDoPilotoTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1992, 6, 15);

  @Autowired private ConfiguracaoDoPiloto configuracao;
  @Autowired private ContasDeTeste contas;
  @Autowired private Fila fila;

  @Test
  void semLinhaUsaAsPropriedades() {
    assertThat(configuracao.cadastroAberto()).isTrue();
    assertThat(configuracao.maximo()).isEqualTo(10);

    EstadoDoPiloto estado = configuracao.estado();
    assertThat(estado.cadastroAberto()).isTrue();
    assertThat(estado.maximoSimultaneos()).isEqualTo(10);
    assertThat(estado.encontrosAtivos()).isZero();
    assertThat(estado.aguardandoVaga()).isZero();
    assertThat(estado.esperaMaisLonga()).isEmpty();
  }

  @Test
  void abrirEFecharCadastroGravaEAudita() {
    ContaDeTeste admin = contas.criar(EstadoConta.ATIVA, NASCIMENTO);

    configuracao.abrirCadastro(admin.id(), false);
    assertThat(configuracao.cadastroAberto()).isFalse();
    assertThat(configuracao.maximo()).isEqualTo(10);

    configuracao.abrirCadastro(admin.id(), true);
    assertThat(configuracao.cadastroAberto()).isTrue();

    var referencias =
        jdbc.sql(
                """
                select tipo, alvo_ref
                from acao_admin
                order by seq
                """)
            .query((rs, _) -> rs.getString("tipo") + ":" + rs.getString("alvo_ref"))
            .list();
    assertThat(referencias)
        .containsExactly("CADASTRO_ALTERADO:fechado", "CADASTRO_ALTERADO:aberto");
  }

  @Test
  void definirCapacidadeGravaEAuditaPreservandoCadastro() {
    ContaDeTeste admin = contas.criar(EstadoConta.ATIVA, NASCIMENTO);

    configuracao.abrirCadastro(admin.id(), false);
    configuracao.definirCapacidade(admin.id(), 5);

    assertThat(configuracao.cadastroAberto()).isFalse();
    assertThat(configuracao.maximo()).isEqualTo(5);

    var acoes =
        jdbc.sql("select tipo, alvo_ref from acao_admin order by seq")
            .query((rs, _) -> rs.getString("tipo") + ":" + rs.getString("alvo_ref"))
            .list();
    assertThat(acoes).containsExactly("CADASTRO_ALTERADO:fechado", "CAPACIDADE_ALTERADA:5");
  }

  @Test
  void capacidadeForaDaFaixaRecebeErroENaoGravaNemAudita() {
    ContaDeTeste admin = contas.criar(EstadoConta.ATIVA, NASCIMENTO);

    for (int invalido : new int[] {0, -1, 51}) {
      assertThatThrownBy(() -> configuracao.definirCapacidade(admin.id(), invalido))
          .isInstanceOf(ErroDeNegocio.class)
          .satisfies(erro -> {
            ErroDeNegocio negocio = (ErroDeNegocio) erro;
            assertThat(negocio.codigo()).isEqualTo(CodigoPiloto.CAPACIDADE_INVALIDA);
            assertThat(negocio.getMessage()).isEqualTo("A capacidade vai de 1 a 50 encontros.");
          });
    }

    assertThat(jdbc.sql("select count(*) from configuracao_piloto").query(Long.class).single())
        .isZero();
    assertThat(jdbc.sql("select count(*) from acao_admin").query(Long.class).single()).isZero();
  }

  @Test
  void emailDeTesteSempreEntraMesmoComCadastroFechado() {
    ContaDeTeste admin = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    configuracao.abrirCadastro(admin.id(), false);

    assertThat(configuracao.aceitaNovaConta(false)).isFalse();
    assertThat(configuracao.aceitaNovaConta(true)).isTrue();
  }

  @Test
  void estadoRefleteFilaRealDeContasReais() {
    ContaDeTeste real = contas.criarReal("Ana", NASCIMENTO);
    fila.entrar(real.id(), Optional.empty());

    EstadoDoPiloto estado = configuracao.estado();
    assertThat(estado.aguardandoVaga()).isEqualTo(1);
    assertThat(estado.esperaMaisLonga()).contains(INICIO);
  }
}
