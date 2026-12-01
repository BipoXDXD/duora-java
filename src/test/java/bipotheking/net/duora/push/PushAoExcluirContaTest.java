package bipotheking.net.duora.push;

import static bipotheking.net.duora.push.PushApiTest.AUTH;
import static bipotheking.net.duora.push.PushApiTest.P256DH;
import static bipotheking.net.duora.push.PushApiTest.endpoint;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.web.BancoDeTeste;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A conta excluída vira lápide (a linha não sai), então o {@code on delete cascade} de {@code
 * push_inscricao} nunca dispara: as inscrições e os avisos pendentes saem pelo gancho da exclusão.
 */
class PushAoExcluirContaTest extends BancoDeTeste {

  @Autowired private InscricoesDePush inscricoes;
  @Autowired private AvisosDePush avisos;
  @Autowired private ContasDeTeste contas;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private TransactionTemplate transacao;

  @Test
  void excluirApagaInscricoesEEsqueceAsPendentes() {
    ContaId lia = contas.criarAtiva().id();
    ContaId rui = contas.criarAtiva().id();
    inscricoes.inscrever(lia, endpoint("a"), P256DH, AUTH);
    inscricoes.inscrever(rui, endpoint("b"), P256DH, AUTH);
    transacao.executeWithoutResult(status -> {
      avisos.registrar(lia, TipoDePush.COMPATIVEL);
      avisos.registrar(rui, TipoDePush.COMPATIVEL);
    });

    exclusao.excluir(lia, true);

    assertThat(inscricoesDa(lia)).isZero();
    assertThat(inscricoesDa(rui)).isEqualTo(1);
    assertThat(pendentesDe(lia)).isZero();
    assertThat(pendentesDe(rui)).isEqualTo(1);
  }

  private long inscricoesDa(ContaId conta) {
    return jdbc.sql("select count(*) from push_inscricao where conta_id = :conta")
        .param("conta", conta.valor())
        .query(Long.class)
        .single();
  }

  private long pendentesDe(ContaId conta) {
    return jdbc.sql("select count(*) from outbox where titular = :titular and carga is not null")
        .param("titular", "push:" + conta)
        .query(Long.class)
        .single();
  }
}
