package bipotheking.net.duora.sala.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import bipotheking.net.duora.sala.AvisoDeCompativel;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AgendamentoDoAvisoTest {
  private final ApplicationContextRunner contexto =
      new ApplicationContextRunner()
          .withBean(AvisoDeCompativel.class, () -> mock(AvisoDeCompativel.class))
          .withUserConfiguration(AgendamentoDoAviso.class);

  @Test
  void pushDesligadoNaoAgendaAvisosMesmoComAgendamentosLigados() {
    contexto
        .withPropertyValues("duora.agendamentos.habilitados=true", "duora.push.habilitado=false")
        .run(atual -> assertThat(atual).doesNotHaveBean(AgendamentoDoAviso.class));
  }

  @Test
  void pushLigadoAgendaAvisosComAgendamentosLigados() {
    contexto
        .withPropertyValues("duora.agendamentos.habilitados=true", "duora.push.habilitado=true")
        .run(atual -> assertThat(atual).hasSingleBean(AgendamentoDoAviso.class));
  }

  @Test
  void agendamentosDesligadosNaoAgendaMesmoComPushLigado() {
    contexto
        .withPropertyValues("duora.agendamentos.habilitados=false", "duora.push.habilitado=true")
        .run(atual -> assertThat(atual).doesNotHaveBean(AgendamentoDoAviso.class));
  }
}
