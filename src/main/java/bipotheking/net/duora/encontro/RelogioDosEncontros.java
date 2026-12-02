package bipotheking.net.duora.encontro;

import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Avança o aviso final, vencimentos de tempo e expiração de pedidos dos encontros abertos. */
@Component
class RelogioDosEncontros {
  private static final Logger LOG = LoggerFactory.getLogger(RelogioDosEncontros.class);

  private final RepositorioDeEncontros encontrosRepo;
  private final Encontros encontros;

  RelogioDosEncontros(RepositorioDeEncontros encontrosRepo, Encontros encontros) {
    this.encontrosRepo = encontrosRepo;
    this.encontros = encontros;
  }

  void verificar() {
    for (EncontroGravado aberto : encontrosRepo.abertos()) {
      try {
        encontros.verificarTempo(aberto.id());
      } catch (ConflitoDePersistencia conflito) {
        LOG.debug("Encontro {} alterado concorrentemente durante tick", aberto.id(), conflito);
      } catch (RuntimeException erro) {
        LOG.warn("Falha ao verificar tempo do encontro {}", aberto.id(), erro);
      }
    }
  }

  @Component
  @ConditionalOnProperty(
      name = "duora.agendamentos.habilitados",
      havingValue = "true",
      matchIfMissing = true)
  static class Agendamento {
    private final RelogioDosEncontros relogio;

    Agendamento(RelogioDosEncontros relogio) {
      this.relogio = relogio;
    }

    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
    void executar() {
      relogio.verificar();
    }
  }
}
