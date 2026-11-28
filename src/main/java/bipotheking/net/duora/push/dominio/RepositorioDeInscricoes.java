package bipotheking.net.duora.push.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.push.InscricaoDePush;
import bipotheking.net.duora.push.InscritaSemAviso;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Porta das inscrições de Web Push. */
public interface RepositorioDeInscricoes {

  /**
   * Grava a inscrição ou, se o endpoint já existe, renova as chaves e {@code atualizada_em}. Se o
   * endpoint era de outra conta, ele passa para esta com o id novo e sem marca de aviso: os avisos
   * pendentes da outra conta não acham mais a inscrição.
   */
  void gravar(InscricaoDePush inscricao, Instant agora);

  /** Apaga as inscrições da conta além das {@code maximo} renovadas por último. */
  void manterAsMaisRecentes(ContaId conta, int maximo);

  /** Apaga a inscrição do endpoint, só se ela for da conta. */
  void remover(ContaId conta, String endpoint);

  Optional<InscricaoDePush> porId(UUID id);

  List<InscricaoDePush> daConta(ContaId conta);

  void apagar(UUID id);

  void apagarDaConta(ContaId conta);

  /** Marca {@code ultimo_aviso_em} em todas as inscrições da conta. */
  void marcarAviso(ContaId conta, Instant agora);

  /**
   * Até {@code maximo} contas com inscrição e sem aviso em nenhuma delas desde {@code desde} (ou
   * nunca avisadas): as nunca avisadas primeiro, depois as avisadas há mais tempo, no empate pela
   * conta. Com {@code depoisDe}, a página começa logo depois dele nessa ordem (keyset).
   */
  List<InscritaSemAviso> semAvisoDesde(
      Instant desde, @Nullable InscritaSemAviso depoisDe, int maximo);
}
