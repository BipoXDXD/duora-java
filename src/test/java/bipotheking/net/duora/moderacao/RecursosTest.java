package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.ResumoDeEmail;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.RepositorioDeBloqueios;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ManterBanimento;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ReverterBanimento;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeRecursos;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.notificacao.infra.EmailNoLog;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

class RecursosTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 12);

  @Autowired private ContasDeTeste contas;
  @Autowired private Banimentos banimentos;
  @Autowired private Recursos recursos;
  @Autowired private Moderacao moderacao;
  @Autowired private Auditoria auditoria;
  @Autowired private DespachanteDaOutbox outbox;
  @Autowired private EmailNoLog emailNoLog;
  @Autowired private RepositorioDeBloqueios bloqueios;
  @Autowired private ResumoDeEmail resumoDeEmail;
  @Autowired private RepositorioDeRecursos repositorioDeRecursos;

  @Test
  void enviarPedidoValidoEValidarCarenciaDe24hEReverter() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste alvo = contas.criar("Alvo", NASCIMENTO);
    banimentos.banir(alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id());
    assertThat(outbox.despacharAgora()).isEqualTo(1);
    String token = extrairToken(emailNoLog.ultimaPara(emailDe(alvo)).orElseThrow().texto());

    assertThatThrownBy(() -> recursos.enviarPedido(token, "   ", "127.0.0.1"))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.DENUNCIA_INVALIDA));

    recursos.enviarPedido(token, "Foi um engano, por favor revisem.", "127.0.0.1");

    assertThatThrownBy(() -> recursos.enviarPedido(token, "Tentando de novo", "127.0.0.1"))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.RECURSO_INDISPONIVEL));

    RecursoNaFila pendente = recursos.pendentes(0).getFirst();
    assertThat(pendente.apelido()).isEqualTo("Alvo");
    assertThat(pendente.liberadoParaDecisaoEm()).isEqualTo(INICIO.plus(Duration.ofHours(24)));

    relogio.avancar(Duration.ofHours(23).plusMinutes(59));
    assertThatThrownBy(() ->
            moderacao.executar(admin.id(), new ReverterBanimento(pendente.id(), Optional.empty())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.RECURSO_CEDO_DEMAIS));

    relogio.avancar(Duration.ofMinutes(1));
    ResultadoDaAcao resultado =
        moderacao.executar(
            admin.id(), new ReverterBanimento(pendente.id(), Nota.de("Engano confirmado")));
    assertThat(resultado).isEqualTo(new ResultadoDaAcao("REVERTIDA", false, true));
    assertThat(recursos.pendentes(0)).isEmpty();
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", alvo.id().valor())
                .query(String.class)
                .single())
        .isEqualTo(EstadoConta.ATIVA.name());
    assertThat(
            jdbc.sql("select revertido_em is not null from banimento where conta_id = :id")
                .param("id", alvo.id().valor())
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(bloqueios.bloqueado(resumoDeEmail.de(Email.de(emailDe(alvo))))).isFalse();

    assertThat(outbox.despacharAgora()).isEqualTo(1);
    MensagemDeEmail resposta = emailNoLog.ultimaPara(emailDe(alvo)).orElseThrow();
    assertThat(resposta.assunto()).isEqualTo("Duora: resposta ao seu pedido de revisão");
    assertThat(resposta.texto()).contains("Sua conta foi reativada.");

    assertThat(auditoria.pagina(Optional.empty(), 10).itens())
        .extracting(RegistroDeAuditoria::tipo)
        .containsExactly(TipoDeAcao.RECURSO_REVERTIDO);

    assertThatThrownBy(() ->
            moderacao.executar(admin.id(), new ManterBanimento(pendente.id(), Optional.empty())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.RECURSO_JA_DECIDIDO));
  }

  @Test
  void tokenExpiradoOuInexistenteRecusadoEManterBanimentoEnviaResposta() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste expirado = contas.criar("Expirado", NASCIMENTO);
    banimentos.banir(expirado.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id());
    assertThat(outbox.despacharAgora()).isEqualTo(1);
    String tokenExpirado =
        extrairToken(emailNoLog.ultimaPara(emailDe(expirado)).orElseThrow().texto());

    relogio.avancar(Duration.ofDays(30));
    assertThatThrownBy(() -> recursos.enviarPedido(tokenExpirado, "Oi", "127.0.0.1"))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.RECURSO_INDISPONIVEL));

    assertThatThrownBy(() -> recursos.enviarPedido("token-invalido", "Oi", "127.0.0.1"))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.RECURSO_INDISPONIVEL));

    ContaDeTeste mantido = contas.criar("Mantido", NASCIMENTO);
    banimentos.banir(mantido.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id());
    assertThat(outbox.despacharAgora()).isEqualTo(1);
    String tokenMantido =
        extrairToken(emailNoLog.ultimaPara(emailDe(mantido)).orElseThrow().texto());
    recursos.enviarPedido(tokenMantido, "Revisem", "127.0.0.2");
    UUID recursoId = recursos.pendentes(0).getFirst().id();

    relogio.avancar(Duration.ofHours(24));
    ResultadoDaAcao res =
        moderacao.executar(admin.id(), new ManterBanimento(recursoId, Nota.de("Mantido")));
    assertThat(res).isEqualTo(new ResultadoDaAcao("MANTIDA", false, false));
    assertThat(outbox.despacharAgora()).isEqualTo(1);
    assertThat(emailNoLog.ultimaPara(emailDe(mantido)).orElseThrow().texto())
        .contains("A decisão foi mantida. Este pedido não tem nova revisão.");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          true  | Your account was reactivated.
          false | The decision stands. This appeal can't be reviewed again.
          """,
      quoteCharacter = '"')
  void respostaDoPedidoSaiNoIdiomaDaConta(boolean reverter, String corpo) {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste alvo = contas.criar("Alvo", NASCIMENTO);
    contas.usarIngles(alvo.id());
    banimentos.banir(alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id());
    outbox.despacharAgora();
    String token = extrairToken(emailNoLog.ultimaPara(emailDe(alvo)).orElseThrow().texto());
    recursos.enviarPedido(token, "It was a mistake.", "127.0.0.1");
    UUID id = recursos.pendentes(0).getFirst().id();
    relogio.avancar(Duration.ofHours(24));

    moderacao.executar(
        admin.id(),
        reverter
            ? new ReverterBanimento(id, Optional.empty())
            : new ManterBanimento(id, Optional.empty()));
    outbox.despacharAgora();

    assertThat(emailNoLog.ultimaPara(emailDe(alvo)))
        .contains(
            new MensagemDeEmail(
                emailDe(alvo), "Duora: reply to your appeal", corpo, "<p>" + corpo + "</p>"));
  }

  @Test
  void rebanimentoAposReversaoGeraNovoTokenEAceitaSegundoRecurso() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste alvo = contas.criar("Rebanido", NASCIMENTO);
    assertThat(
            banimentos.banir(
                alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id()))
        .isTrue();
    assertThat(outbox.despacharAgora()).isEqualTo(1);
    String primeiroToken = extrairToken(emailNoLog.ultimaPara(emailDe(alvo)).orElseThrow().texto());

    recursos.enviarPedido(primeiroToken, "Primeiro pedido de revisão.", "127.0.0.1");
    RecursoNaFila primeiroPendente = recursos.pendentes(0).getFirst();

    relogio.avancar(Duration.ofHours(24));
    moderacao.executar(admin.id(), new ReverterBanimento(primeiroPendente.id(), Optional.empty()));
    assertThat(outbox.despacharAgora()).isEqualTo(1);
    assertThat(recursos.pendentes(0)).isEmpty();

    relogio.avancar(Duration.ofMinutes(5));
    assertThat(
            banimentos.banir(
                alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id()))
        .isTrue();
    assertThat(outbox.despacharAgora()).isEqualTo(1);
    String segundoToken = extrairToken(emailNoLog.ultimaPara(emailDe(alvo)).orElseThrow().texto());
    assertThat(segundoToken).isNotEqualTo(primeiroToken);

    assertThat(
            repositorioDeRecursos.inserirSeAusente(
                UUID.randomUUID(),
                alvo.id(),
                Resumos.sha256("token-duplicado-ativo"),
                relogio.instant().plus(Duration.ofDays(30))))
        .isFalse();

    assertThatThrownBy(() -> recursos.enviarPedido(primeiroToken, "Token antigo", "127.0.0.1"))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.RECURSO_INDISPONIVEL));

    recursos.enviarPedido(segundoToken, "Segundo pedido após rebanimento.", "127.0.0.1");

    List<RecursoNaFila> pendentes = recursos.pendentes(0);
    assertThat(pendentes).hasSize(1);
    RecursoNaFila segundoPendente = pendentes.getFirst();
    assertThat(segundoPendente.id()).isNotEqualTo(primeiroPendente.id());
    assertThat(segundoPendente.texto()).isEqualTo("Segundo pedido após rebanimento.");
    assertThat(segundoPendente.banidaEm()).isEqualTo(relogio.instant());

    assertThatThrownBy(() ->
            moderacao.executar(
                admin.id(), new ReverterBanimento(primeiroPendente.id(), Optional.empty())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.RECURSO_JA_DECIDIDO));
  }

  private static String extrairToken(String corpo) {
    int idx = corpo.indexOf("#t=");
    return corpo.substring(idx + 3).strip();
  }

  private static String emailDe(ContaDeTeste conta) {
    return conta.id().valor() + "@teste.duora.invalid";
  }
}
