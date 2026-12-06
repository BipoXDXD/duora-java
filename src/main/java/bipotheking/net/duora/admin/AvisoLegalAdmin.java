package bipotheking.net.duora.admin;

import bipotheking.net.duora.conta.AvisoDeMudancaLegal;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.Moderacao;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Disparo administrativo sob demanda do aviso legal v2 com trilha de auditoria na mesma transação.
 */
@Service
public class AvisoLegalAdmin {

  private final AvisoDeMudancaLegal avisoDeMudancaLegal;
  private final Moderacao moderacao;

  AvisoLegalAdmin(AvisoDeMudancaLegal avisoDeMudancaLegal, Moderacao moderacao) {
    this.avisoDeMudancaLegal = Objects.requireNonNull(avisoDeMudancaLegal, "avisoDeMudancaLegal");
    this.moderacao = Objects.requireNonNull(moderacao, "moderacao");
  }

  @Transactional
  public int enviar(ContaId admin) {
    Objects.requireNonNull(admin, "admin");
    int enviados = avisoDeMudancaLegal.enviar();
    moderacao.registrarAvisoLegalEnviado(admin, enviados);
    return enviados;
  }
}
