package bipotheking.net.duora.conta;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.LeituraDeContasAtivas;
import bipotheking.net.duora.conta.dominio.LeituraDeContasAtivas.ContaAtiva;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.nucleo.Idioma;
import jakarta.annotation.PostConstruct;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

class AvisoDeMudancaLegalTest {

  private static final SitePublico SITE = new SitePublico("https://meetduora.com");

  @Test
  void enviaEmLotesParaContasAtivasSemRepetir() {
    List<ContaAtiva> ativas = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      ativas.add(
          new ContaAtiva(
              new ContaId(UUID.fromString("00000000-0000-0000-0000-00000000000" + i)),
              Email.de("ativa" + i + "@exemplo.com"),
              Idioma.PT));
    }
    ativas.sort(Comparator.comparing(c -> c.id().valor()));

    OutboxEmMemoria outbox = new OutboxEmMemoria();
    LeituraEmMemoria leitura = new LeituraEmMemoria(ativas, outbox);
    AvisoDeMudancaLegal servico = new AvisoDeMudancaLegal(leitura, outbox, SITE, 2);

    int primeiroEnvio = servico.enviar();
    int segundoEnvio = servico.enviar();

    assertThat(primeiroEnvio).isEqualTo(5);
    assertThat(segundoEnvio).isZero();
    assertThat(leitura.chamadas()).isEqualTo(4);
    assertThat(outbox.registros()).hasSize(5);
    assertThat(outbox.registros())
        .allSatisfy(registro -> {
          assertThat(registro.tipo()).isEqualTo(Outbox.EMAIL);
          assertThat(registro.titular()).startsWith("legal-v2:");
          assertThat(registro.mensagem().assunto())
              .isEqualTo("Os termos e a privacidade do Duora mudaram");
          assertThat(registro.mensagem().texto())
              .contains(
                  "https://meetduora.com/termos",
                  "https://meetduora.com/privacidade",
                  "https://meetduora.com/seguranca",
                  "60 segundos",
                  "abuso infantil",
                  "3 dias úteis")
              .doesNotContain("CSAM Scanning Tool");
          assertThat(registro.mensagem().html())
              .contains(
                  "href=\"https://meetduora.com/termos\"",
                  "href=\"https://meetduora.com/privacidade\"",
                  "href=\"https://meetduora.com/seguranca\"",
                  "abuso infantil")
              .doesNotContain("CSAM Scanning Tool");
        });
  }

  @Test
  void cadaContaRecebeNoSeuIdioma() {
    ContaAtiva conta =
        new ContaAtiva(new ContaId(UUID.randomUUID()), Email.de("ana@exemplo.com"), Idioma.EN);
    OutboxEmMemoria outbox = new OutboxEmMemoria();

    new AvisoDeMudancaLegal(new LeituraEmMemoria(List.of(conta), outbox), outbox, SITE, 2).enviar();

    MensagemDeEmail mensagem = outbox.registros().getFirst().mensagem();
    assertThat(mensagem.assunto())
        .isEqualTo("Duora's Terms of Use and Privacy Policy have changed");
    assertThat(mensagem.texto())
        .contains(
            "- Terms of Use: https://meetduora.com/termos",
            "- Privacy Policy: https://meetduora.com/privacidade",
            "- Safety Center: https://meetduora.com/seguranca",
            "60-second",
            "child abuse",
            "3 business days")
        .doesNotContainPattern("[áàâãéêíóôõúç]");
    assertThat(mensagem.html())
        .contains(
            "<a href=\"https://meetduora.com/termos\">Terms of Use</a>",
            "<a href=\"https://meetduora.com/privacidade\">Privacy Policy</a>",
            "<a href=\"https://meetduora.com/seguranca\">Safety Center</a>",
            "3 business days")
        .doesNotContainPattern("[áàâãéêíóôõúç]");
  }

  @Test
  void naoExecutaNoStartupNemEmAgendamento() {
    assertThat(ApplicationRunner.class.isAssignableFrom(AvisoDeMudancaLegal.class)).isFalse();
    assertThat(CommandLineRunner.class.isAssignableFrom(AvisoDeMudancaLegal.class)).isFalse();
    for (Method metodo : AvisoDeMudancaLegal.class.getDeclaredMethods()) {
      assertThat(metodo.isAnnotationPresent(PostConstruct.class)).isFalse();
      assertThat(metodo.isAnnotationPresent(Scheduled.class)).isFalse();
      assertThat(metodo.isAnnotationPresent(EventListener.class)).isFalse();
    }
  }

  private static final class LeituraEmMemoria implements LeituraDeContasAtivas {

    private final List<ContaAtiva> ativas;
    private final OutboxEmMemoria outbox;
    private int chamadas;

    LeituraEmMemoria(List<ContaAtiva> ativas, OutboxEmMemoria outbox) {
      this.ativas = ativas;
      this.outbox = outbox;
    }

    @Override
    public List<ContaAtiva> ativasSemAvisoApos(
        @Nullable ContaId depoisDe, String tipoOutbox, String prefixoTitular, int limite) {
      chamadas++;
      return ativas.stream()
          .filter(c -> depoisDe == null || c.id().valor().compareTo(depoisDe.valor()) > 0)
          .filter(c -> !outbox.jaRegistrado(tipoOutbox, prefixoTitular + c.id().valor()))
          .limit(limite)
          .toList();
    }

    int chamadas() {
      return chamadas;
    }
  }

  private static final class OutboxEmMemoria implements Outbox {

    private final List<Registro> registros = new ArrayList<>();
    private final Set<String> chaves = new HashSet<>();

    @Override
    public <T> void registrar(String tipo, String titular, T carga) {
      registros.add(new Registro(tipo, titular, (MensagemDeEmail) carga));
      chaves.add(tipo + "|" + titular);
    }

    @Override
    public int esquecerTitular(String titular) {
      return 0;
    }

    @Override
    public int esquecerIntencoesDeAviso(Collection<UUID> intencoes) {
      return 0;
    }

    boolean jaRegistrado(String tipo, String titular) {
      return chaves.contains(tipo + "|" + titular);
    }

    List<Registro> registros() {
      return registros;
    }

    record Registro(String tipo, String titular, MensagemDeEmail mensagem) {}
  }
}
