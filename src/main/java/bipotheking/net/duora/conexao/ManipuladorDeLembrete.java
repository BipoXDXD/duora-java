package bipotheking.net.duora.conexao;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Um registro por pessoa/dia no PostgreSQL arbitra todas as JVMs do agendamento. */
@Component
@ConditionalOnProperty(name = "duora.agendamentos.habilitados", havingValue = "true")
public class ManipuladorDeLembrete {
  private final LembretesDeConversa lembretes;

  public ManipuladorDeLembrete(LembretesDeConversa lembretes) {
    this.lembretes = lembretes;
  }

  @Scheduled(cron = "0 0 19 * * *", zone = "America/Sao_Paulo")
  public void preparar() {
    lembretes.prepararAgora();
  }
}
