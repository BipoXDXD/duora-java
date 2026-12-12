package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ConfirmarDenuncia;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.notificacao.infra.EmailNoLog;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class AvisoDeSancaoTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 12);

  @Autowired private ContasDeTeste contas;
  @Autowired private Moderacao moderacao;
  @Autowired private Banimentos banimentos;
  @Autowired private DespachanteDaOutbox outbox;
  @Autowired private EmailNoLog emailNoLog;

  @Test
  void banimentoMandaEmailComMotivoELinkSemNotaInterna() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID denunciaId = UUID.randomUUID();
    jdbc.sql(
            """
            insert into denuncia (
                id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                situacao, criada_em
            )
            values (:id, 'PESSOA', :denunciante, :denunciado, 'ASSEDIO', 'ENCONTRO', :ref,
                'PENDENTE', :agora)
            """)
        .param("id", denunciaId)
        .param("denunciante", ana.id().valor())
        .param("denunciado", bia.id().valor())
        .param("ref", UUID.randomUUID().toString())
        .param("agora", INICIO.atOffset(ZoneOffset.UTC))
        .update();

    String segredoNota = "NOTA-SECRETA-ADMIN-NAO-VAZAR";
    moderacao.executar(admin.id(), new ConfirmarDenuncia(denunciaId, Nota.de(segredoNota)));
    assertThat(outbox.despacharAgora()).isEqualTo(1);

    MensagemDeEmail enviada = emailNoLog.ultimaPara(emailDe(bia)).orElseThrow();
    assertThat(enviada.assunto()).isEqualTo("Duora: sua conta foi encerrada");
    assertThat(enviada.texto())
        .contains("Sua conta no Duora foi encerrada. Motivo: Assédio ou ofensa a outra pessoa.")
        .contains("/recurso#t=")
        .doesNotContain(segredoNota);
    assertThat(enviada.html()).contains("/recurso#t=").doesNotContain(segredoNota);
  }

  @Test
  void fotoSensivelUsaTextoDaFoto() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste alvo = contas.criar("Alvo", NASCIMENTO);

    assertThat(
            banimentos.banir(
                alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id()))
        .isTrue();
    assertThat(outbox.despacharAgora()).isEqualTo(1);

    MensagemDeEmail enviada = emailNoLog.ultimaPara(emailDe(alvo)).orElseThrow();
    assertThat(enviada.assunto()).isEqualTo("Duora: sua conta foi encerrada");
    assertThat(enviada.texto())
        .contains("Motivo: Foto de perfil com conteúdo proibido.")
        .contains("/recurso#t=");
  }

  @Test
  void contaEmInglesRecebeEmIngles() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste alvo = contas.criar("Alvo", NASCIMENTO);
    contas.usarIngles(alvo.id());

    banimentos.banir(alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id());
    outbox.despacharAgora();

    MensagemDeEmail enviada = emailNoLog.ultimaPara(emailDe(alvo)).orElseThrow();
    String abertura =
        "Your Duora account was closed. Reason: Profile photo with content that isn't allowed.";
    String convite =
        "If you think this was a mistake, you can appeal once with this link (valid for 30 days):";
    assertThat(enviada.assunto()).isEqualTo("Duora: your account was closed");
    assertThat(enviada.texto())
        .startsWith(abertura + "\n\n" + convite + "\n\nhttp")
        .contains("/recurso#t=");
    assertThat(enviada.html())
        .startsWith("<p>" + abertura + "</p>\n<p>" + convite + "</p>\n<p><a href=\"http")
        .contains("/recurso#t=");
  }

  private static String emailDe(ContaDeTeste conta) {
    return conta.id().valor() + "@teste.duora.invalid";
  }
}
