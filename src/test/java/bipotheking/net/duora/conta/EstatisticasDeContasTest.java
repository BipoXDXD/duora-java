package bipotheking.net.duora.conta;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class EstatisticasDeContasTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1992, 4, 20);

  @Autowired private ContasDeTeste contas;
  @Autowired private EstatisticasDeContas estatisticas;

  @Test
  void contaAtivadasNoDiaExcluindoPendentesETestes() {
    LocalDate dia = INICIO.atZone(IntervaloDeDia.FUSO).toLocalDate();
    IntervaloDeDia intervalo = IntervaloDeDia.de(dia);

    relogio.ajustar(intervalo.inicio());
    contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste teste = contas.criar("Teste", NASCIMENTO);
    contas.criar(EstadoConta.PENDENTE, NASCIMENTO);
    contas.criarAguardando("doc", NASCIMENTO);

    relogio.ajustar(intervalo.fim().minusSeconds(1));
    contas.criarReal("Bia", NASCIMENTO);

    relogio.ajustar(intervalo.fim());
    contas.criarReal("Carol", NASCIMENTO);

    relogio.ajustar(intervalo.inicio().minus(Duration.ofDays(1)));
    contas.criarReal("Davi", NASCIMENTO);

    assertThat(estatisticas.contasNovas(intervalo, Set.of(teste.id()))).isEqualTo(2);
    assertThat(estatisticas.contasNovas(intervalo, Set.of())).isEqualTo(3);
  }
}
