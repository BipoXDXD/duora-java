package bipotheking.net.duora.sala.infra;

import bipotheking.net.duora.sala.ConfigDoPareamento;
import bipotheking.net.duora.sala.LimiteDeSimultaneidade;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/** Limite de encontros simultâneos padrão, lido da configuração estática quando não há override. */
@Component
@ConditionalOnMissingBean(LimiteDeSimultaneidade.class)
class LimiteDeSimultaneidadePadrao implements LimiteDeSimultaneidade {

  private final ConfigDoPareamento config;

  LimiteDeSimultaneidadePadrao(ConfigDoPareamento config) {
    this.config = Objects.requireNonNull(config, "config");
  }

  @Override
  public int maximo() {
    return config.maximoSimultaneos();
  }
}
