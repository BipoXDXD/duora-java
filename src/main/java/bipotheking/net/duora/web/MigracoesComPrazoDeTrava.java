package bipotheking.net.duora.web;

import java.sql.SQLException;
import java.time.Duration;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.BaseCallback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Limita a espera por locks do DDL sem alterar a sessão devolvida ao Hikari. O callback por
 * migração roda na própria transação dela: SET LOCAL termina no commit e também no rollback. Não
 * usa init-sqls, que alteraria a sessão inteira de uma conexão emprestada pelo pool.
 */
@Component
class MigracoesComPrazoDeTrava extends BaseCallback {
  private final String prazo;

  MigracoesComPrazoDeTrava(@Value("${duora.migracoes.lock-timeout}") Duration prazo) {
    if (prazo.toMillis() <= 0) {
      throw new IllegalArgumentException("O prazo de trava das migrações precisa ser positivo");
    }
    this.prazo = prazo.toMillis() + "ms";
  }

  @Override
  public boolean supports(Event evento, Context contexto) {
    return evento == Event.BEFORE_EACH_MIGRATE;
  }

  @Override
  public void handle(Event evento, Context contexto) {
    try {
      if (contexto.getConnection().getAutoCommit()) {
        throw new FlywayException("O prazo de trava exige migração transacional");
      }
      try (var comando =
          contexto.getConnection().prepareStatement("select set_config('lock_timeout', ?, true)")) {
        comando.setString(1, prazo);
        comando.execute();
      }
    } catch (SQLException falha) {
      throw new FlywayException("Falha ao configurar o prazo de trava da migração", falha);
    }
  }
}
