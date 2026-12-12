package bipotheking.net.duora.conta;

import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.LeituraDeContasAtivas;
import bipotheking.net.duora.conta.dominio.LeituraDeContasAtivas.ContaAtiva;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.nucleo.TextoPorIdioma;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enfileira na outbox, sob demanda, o aviso único de atualização dos Termos e da Política de
 * privacidade v2 para todas as contas {@code ATIVA}, no idioma de cada uma. Nunca é executado no
 * startup.
 */
@Service
public class AvisoDeMudancaLegal {

  public static final String PREFIXO_TITULAR = "legal-v2:";
  private static final TextoPorIdioma ASSUNTO =
      new TextoPorIdioma(
          "Os termos e a privacidade do Duora mudaram",
          "Duora's Terms of Use and Privacy Policy have changed");
  private static final TextoPorIdioma TEXTO =
      new TextoPorIdioma(
          """
          Olá! Atualizamos os Termos de uso e a Política de privacidade do Duora e publicamos nossa Central de segurança.

          Principais novidades:
          - Remoção após notificação (inclusive pelo canal público sem conta) e prioridade para conteúdo íntimo sem consentimento;
          - Aviso com motivo da regra e pedido único de recurso em caso de banimento;
          - Clipe de voz opcional (buffer de 60 segundos enviado apenas com denúncia e consentimento explícito);
          - Proteção contra abuso infantil (denúncia, revisão humana e preservação isolada para reporte às autoridades);
          - Comunicação de incidentes relevantes à ANPD e às pessoas afetadas em até 3 dias úteis.

          Leia os documentos atualizados:
          - Termos de uso: %s
          - Política de privacidade: %s
          - Central de segurança: %s\
          """,
          """
          We've updated Duora's Terms of Use and Privacy Policy and published our Safety Center.

          What's new:
          - Removal after a report (including through the public channel, without an account), with priority for intimate content shared without consent;
          - A notice with the rule behind the decision and a single appeal if an account is banned;
          - Optional voice clip (a 60-second buffer, sent only with a report and explicit consent);
          - Protection against child abuse (reporting, human review, and isolated preservation for reporting to the authorities);
          - Notice of significant incidents to Brazil's data protection authority (ANPD) and to the people affected within 3 business days.

          Read the updated documents:
          - Terms of Use: %s
          - Privacy Policy: %s
          - Safety Center: %s\
          """);
  private static final TextoPorIdioma HTML =
      new TextoPorIdioma(
          """
          <p>Olá! Atualizamos os Termos de uso e a Política de privacidade do Duora e publicamos nossa Central de segurança.</p>
          <p>Principais novidades:</p>
          <ul>
            <li>Remoção após notificação (inclusive pelo canal público sem conta) e prioridade para conteúdo íntimo sem consentimento;</li>
            <li>Aviso com motivo da regra e pedido único de recurso em caso de banimento;</li>
            <li>Clipe de voz opcional (buffer de 60 segundos enviado apenas com denúncia e consentimento explícito);</li>
            <li>Proteção contra abuso infantil (denúncia, revisão humana e preservação isolada para reporte às autoridades);</li>
            <li>Comunicação de incidentes relevantes à ANPD e às pessoas afetadas em até 3 dias úteis.</li>
          </ul>
          <p>Leia os documentos atualizados:</p>
          <ul>
            <li><a href="%s">Termos de uso</a></li>
            <li><a href="%s">Política de privacidade</a></li>
            <li><a href="%s">Central de segurança</a></li>
          </ul>\
          """,
          """
          <p>We've updated Duora's Terms of Use and Privacy Policy and published our Safety Center.</p>
          <p>What's new:</p>
          <ul>
            <li>Removal after a report (including through the public channel, without an account), with priority for intimate content shared without consent;</li>
            <li>A notice with the rule behind the decision and a single appeal if an account is banned;</li>
            <li>Optional voice clip (a 60-second buffer, sent only with a report and explicit consent);</li>
            <li>Protection against child abuse (reporting, human review, and isolated preservation for reporting to the authorities);</li>
            <li>Notice of significant incidents to Brazil's data protection authority (ANPD) and to the people affected within 3 business days.</li>
          </ul>
          <p>Read the updated documents:</p>
          <ul>
            <li><a href="%s">Terms of Use</a></li>
            <li><a href="%s">Privacy Policy</a></li>
            <li><a href="%s">Safety Center</a></li>
          </ul>\
          """);
  private static final int LOTE_PADRAO = 200;

  private static final Logger LOG = LoggerFactory.getLogger(AvisoDeMudancaLegal.class);

  private final LeituraDeContasAtivas contasAtivas;
  private final Outbox outbox;
  private final SitePublico site;
  private final int tamanhoLote;

  @Autowired
  AvisoDeMudancaLegal(LeituraDeContasAtivas contasAtivas, Outbox outbox, SitePublico site) {
    this(contasAtivas, outbox, site, LOTE_PADRAO);
  }

  AvisoDeMudancaLegal(
      LeituraDeContasAtivas contasAtivas, Outbox outbox, SitePublico site, int tamanhoLote) {
    this.contasAtivas = Objects.requireNonNull(contasAtivas, "contasAtivas");
    this.outbox = Objects.requireNonNull(outbox, "outbox");
    this.site = Objects.requireNonNull(site, "site");
    if (tamanhoLote <= 0) {
      throw new IllegalArgumentException("tamanhoLote deve ser positivo: " + tamanhoLote);
    }
    this.tamanhoLote = tamanhoLote;
  }

  /**
   * Percorre as contas {@code ATIVA} de forma paginada e registra na outbox o aviso único de
   * mudança legal. Contas excluídas, suspensas, banidas, pendentes ou aguardando verificação não
   * recebem o envio.
   *
   * @return quantidade de avisos enfileirados nesta execução
   */
  @Transactional
  public int enviar() {
    int enviados = 0;
    ContaId cursor = null;
    while (true) {
      List<ContaAtiva> pagina =
          contasAtivas.ativasSemAvisoApos(cursor, Outbox.EMAIL, PREFIXO_TITULAR, tamanhoLote);
      if (pagina.isEmpty()) {
        break;
      }
      for (ContaAtiva conta : pagina) {
        outbox.registrar(
            Outbox.EMAIL,
            PREFIXO_TITULAR + conta.id().valor(),
            mensagem(conta.email(), conta.idioma()));
        enviados++;
      }
      if (pagina.size() < tamanhoLote) {
        break;
      }
      cursor = pagina.getLast().id();
    }
    LOG.info("Aviso de mudança legal enfileirado para {} contas ativas", enviados);
    return enviados;
  }

  private MensagemDeEmail mensagem(Email para, Idioma idioma) {
    String urlTermos = site.endereco("/termos");
    String urlPrivacidade = site.endereco("/privacidade");
    String urlSeguranca = site.endereco("/seguranca");

    String texto = TEXTO.em(idioma).formatted(urlTermos, urlPrivacidade, urlSeguranca);
    String html = HTML.em(idioma).formatted(urlTermos, urlPrivacidade, urlSeguranca);
    return new MensagemDeEmail(para.valor(), ASSUNTO.em(idioma), texto, html);
  }
}
