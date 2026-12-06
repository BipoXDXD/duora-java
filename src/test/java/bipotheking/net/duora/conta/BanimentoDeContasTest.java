package bipotheking.net.duora.conta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.RepositorioDeBloqueios;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

class BanimentoDeContasTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1992, 4, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private BanimentoDeContas banimentoDeContas;
  @Autowired private RepositorioDeBloqueios bloqueios;
  @Autowired private ResumoDeEmail resumoDeEmail;
  @Autowired private GanchoDeBanimentoDeTeste gancho;

  @BeforeEach
  void preparar() {
    gancho.esquecer();
  }

  @ParameterizedTest
  @EnumSource(
      value = EstadoConta.class,
      names = {"AGUARDANDO_VERIFICACAO", "ATIVA", "SUSPENSA"})
  void baneContaElegivelRevogaSessoesEBloqueiaEmail(EstadoConta estadoInicial) {
    ContaDeTeste conta = contas.criar(estadoInicial, NASCIMENTO);
    Email email = Email.de(emailDe(conta));

    boolean baniu = banimentoDeContas.banir(conta.id());

    assertThat(baniu).isTrue();
    assertThat(estadoDe(conta)).isEqualTo("BANIDA");
    assertThat(sessoesDa(conta)).isZero();
    assertThat(bloqueios.bloqueado(resumoDeEmail.de(email))).isTrue();
    assertThat(motivoBloqueio(email)).isEqualTo("BANIMENTO");
    assertThat(gancho.chamadas())
        .containsExactly(new GanchoDeBanimentoDeTeste.Chamada(conta.id(), true));
  }

  @ParameterizedTest
  @EnumSource(
      value = EstadoConta.class,
      names = {"PENDENTE", "BANIDA", "EXCLUIDA"})
  void naoBaneContaInelegivel(EstadoConta estadoInicial) {
    ContaDeTeste conta =
        contas.criar(estadoInicial, estadoInicial == EstadoConta.ATIVA ? NASCIMENTO : NASCIMENTO);
    // Para PENDENTE e EXCLUIDA, usa nascimento nulo para respeitar invariante do banco.
    ContaDeTeste alvo =
        (estadoInicial == EstadoConta.PENDENTE || estadoInicial == EstadoConta.EXCLUIDA)
            ? contas.criar(estadoInicial, null)
            : conta;

    boolean baniu = banimentoDeContas.banir(alvo.id());

    assertThat(baniu).isFalse();
    assertThat(estadoDe(alvo)).isEqualTo(estadoInicial.name());
    assertThat(gancho.chamadas()).isEmpty();
  }

  @Test
  void falhaNoGanchoDesfazOBanimento() {
    ContaDeTeste conta = contas.criarAtiva();
    Email email = Email.de(emailDe(conta));
    gancho.falharNoGanchoNaProxima();

    assertThatThrownBy(() -> banimentoDeContas.banir(conta.id()))
        .isInstanceOf(IllegalStateException.class);

    assertThat(estadoDe(conta)).isEqualTo("ATIVA");
    assertThat(sessoesDa(conta)).isOne();
    assertThat(bloqueios.bloqueado(resumoDeEmail.de(email))).isFalse();
  }

  @Test
  void reativarRestauraEstadoAnteriorDaSuspensa() {
    ContaDeTeste ativaSuspensa = contas.criar(EstadoConta.SUSPENSA, NASCIMENTO);
    ContaDeTeste aguardandoSuspensa = contas.criar(EstadoConta.SUSPENSA, NASCIMENTO);
    jdbc.sql("update conta set ativada_em = null where id = :id")
        .param("id", aguardandoSuspensa.id().valor())
        .update();

    assertThat(banimentoDeContas.reativar(ativaSuspensa.id())).isTrue();
    assertThat(banimentoDeContas.reativar(aguardandoSuspensa.id())).isTrue();
    assertThat(banimentoDeContas.reativar(ativaSuspensa.id())).isFalse();

    assertThat(estadoDe(ativaSuspensa)).isEqualTo("ATIVA");
    assertThat(estadoDe(aguardandoSuspensa)).isEqualTo("AGUARDANDO_VERIFICACAO");
  }

  @Test
  void revogarBanimentoRestauraEstadoERemoveApenasBloqueioDeBanimento() {
    ContaDeTeste banida = contas.criarAtiva();
    Email emailBanida = Email.de(emailDe(banida));
    assertThat(banimentoDeContas.banir(banida.id())).isTrue();
    assertThat(bloqueios.bloqueado(resumoDeEmail.de(emailBanida))).isTrue();

    assertThat(banimentoDeContas.revogarBanimento(banida.id())).isTrue();
    assertThat(estadoDe(banida)).isEqualTo("ATIVA");
    assertThat(bloqueios.bloqueado(resumoDeEmail.de(emailBanida))).isFalse();

    // Preserva bloqueio cujo motivo é MENOR.
    ContaDeTeste banidaComBloqueioMenor = contas.criar(EstadoConta.BANIDA, NASCIMENTO);
    Email emailMenor = Email.de(emailDe(banidaComBloqueioMenor));
    bloqueios.bloquear(resumoDeEmail.de(emailMenor), "MENOR", INICIO);

    assertThat(banimentoDeContas.revogarBanimento(banidaComBloqueioMenor.id())).isTrue();
    assertThat(estadoDe(banidaComBloqueioMenor)).isEqualTo("ATIVA");
    assertThat(bloqueios.bloqueado(resumoDeEmail.de(emailMenor))).isTrue();
  }

  private String estadoDe(ContaDeTeste conta) {
    return jdbc.sql("select estado from conta where id = :id")
        .param("id", conta.id().valor())
        .query(String.class)
        .single();
  }

  private long sessoesDa(ContaDeTeste conta) {
    return jdbc.sql("select count(*) from sessao where conta_id = :id")
        .param("id", conta.id().valor())
        .query(Long.class)
        .single();
  }

  private String motivoBloqueio(Email email) {
    Map<String, Object> linha =
        jdbc.sql("select motivo from email_bloqueado where chave_hmac = :resumo")
            .param("resumo", resumoDeEmail.de(email))
            .query()
            .singleRow();
    return (String) linha.get("motivo");
  }

  private static String emailDe(ContaDeTeste conta) {
    return conta.id().valor() + "@teste.duora.invalid";
  }
}
