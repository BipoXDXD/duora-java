package bipotheking.net.duora.eventos.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.web.BancoDeTeste;
import java.lang.reflect.Method;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;

/**
 * Regressão compatível com a base anterior às novas portas. A reflexão adapta somente a forma de
 * abrir: a assertion de presença remota é a mesma antes/depois. A prova de pools independentes é
 * feita separadamente em StreamsCompartilhadosTest.
 */
class StreamsEntreNosBaselineTest extends BancoDeTeste {
  @Autowired private AutowireCapableBeanFactory fabrica;
  @Autowired private ContasDeTeste contas;
  @Autowired private Sessoes sessoes;

  @Test
  void presencaDeUmRegistroPodeSerVistaNoOutro() throws Exception {
    var conta = contas.criarAtiva();
    String token = conta.cookie().split("=", 2)[1];
    SessaoAtiva sessao = sessoes.validar(token, OrigemDeTeste.LOCAL).orElseThrow();
    jdbc.sql(
            "update sessao set expira_em = clock_timestamp() + interval '1 day' where conta_id ="
                + " :conta")
        .param("conta", conta.id().valor())
        .update();
    StreamsSse a = fabrica.createBean(StreamsSse.class);
    StreamsSse b = fabrica.createBean(StreamsSse.class);
    a.start();
    b.start();
    try {
      Method abrir =
          java.util.Arrays.stream(StreamsSse.class.getDeclaredMethods())
              .filter(metodo -> metodo.getName().equals("abrir"))
              .findFirst()
              .orElseThrow();
      abrir.setAccessible(true);
      Object identidade = abrir.getParameterTypes()[0].equals(ContaId.class) ? conta.id() : sessao;
      abrir.invoke(a, identidade, OptionalLong.empty());

      assertThat(b.conectada(conta.id())).as("presença visível em outro registro").isTrue();
    } finally {
      a.stop();
      b.stop();
    }
  }
}
