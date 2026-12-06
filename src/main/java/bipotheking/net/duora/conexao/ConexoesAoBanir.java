package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conta.ContaBanida;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Desfaz todas as conexões ativas da conta banida na mesma transação do banimento. */
@Component
class ConexoesAoBanir {

  private final Conexoes conexoes;

  ConexoesAoBanir(Conexoes conexoes) {
    this.conexoes = Objects.requireNonNull(conexoes);
  }

  @EventListener
  void aoBanir(ContaBanida evento) {
    for (Conexao conexao : conexoes.ativasDe(evento.conta())) {
      conexoes.desfazer(conexao.id(), evento.conta());
    }
  }
}
