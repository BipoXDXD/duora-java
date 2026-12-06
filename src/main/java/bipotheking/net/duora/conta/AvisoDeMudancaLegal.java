package bipotheking.net.duora.conta;

import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.LeituraDeContasAtivas;
import bipotheking.net.duora.conta.dominio.LeituraDeContasAtivas.ContaAtiva;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.Outbox;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enfileira na outbox, sob demanda, o aviso único de atualização dos Termos e da Política de
 * privacidade v2 para todas as contas {@code ATIVA}. Nunca é executado no startup.
 */
@Service
public class AvisoDeMudancaLegal {

  public static final String PREFIXO_TITULAR = "legal-v2:";
  public static final String ASSUNTO = "Os termos e a privacidade do Duora mudaram";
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
            Outbox.EMAIL, PREFIXO_TITULAR + conta.id().valor(), mensagem(conta.email()));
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

  private MensagemDeEmail mensagem(Email para) {
    String urlTermos = site.endereco("/termos");
    String urlPrivacidade = site.endereco("/privacidade");
    String urlSeguranca = site.endereco("/seguranca");

    String texto =
        """
        Olá! Atualizamos os Termos de uso e a Política de privacidade do Duora e publicamos nossa Central de segurança.

        Principais novidades:
        - Remoção após notificação (inclusive pelo canal público sem conta) e prioridade para conteúdo íntimo sem consentimento;
        - Aviso com motivo da regra e pedido único de recurso em caso de banimento;
        - Clipe de voz opcional (buffer de 60 segundos enviado apenas com denúncia e consentimento explícito);
        - Proteção contra abuso infantil (Cloudflare proxy / CSAM Scanning Tool e preservação isolada para reporte às autoridades);
        - Comunicação de incidentes relevantes à ANPD e às pessoas afetadas em até 3 dias úteis.

        Leia os documentos atualizados:
        - Termos de uso: %s
        - Política de privacidade: %s
        - Central de segurança: %s\
        """
            .formatted(urlTermos, urlPrivacidade, urlSeguranca);

    String html =
        """
        <p>Olá! Atualizamos os Termos de uso e a Política de privacidade do Duora e publicamos nossa Central de segurança.</p>
        <p>Principais novidades:</p>
        <ul>
          <li>Remoção após notificação (inclusive pelo canal público sem conta) e prioridade para conteúdo íntimo sem consentimento;</li>
          <li>Aviso com motivo da regra e pedido único de recurso em caso de banimento;</li>
          <li>Clipe de voz opcional (buffer de 60 segundos enviado apenas com denúncia e consentimento explícito);</li>
          <li>Proteção contra abuso infantil (Cloudflare proxy / CSAM Scanning Tool e preservação isolada para reporte às autoridades);</li>
          <li>Comunicação de incidentes relevantes à ANPD e às pessoas afetadas em até 3 dias úteis.</li>
        </ul>
        <p>Leia os documentos atualizados:</p>
        <ul>
          <li><a href="%s">Termos de uso</a></li>
          <li><a href="%s">Política de privacidade</a></li>
          <li><a href="%s">Central de segurança</a></li>
        </ul>\
        """
            .formatted(urlTermos, urlPrivacidade, urlSeguranca);

    return new MensagemDeEmail(para.valor(), ASSUNTO, texto, html);
  }
}
