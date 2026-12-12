package bipotheking.net.duora.conta.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.Idioma;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Leitura paginada de contas ativas ainda sem aviso de mudança legal registrado na outbox. */
public interface LeituraDeContasAtivas {

  List<ContaAtiva> ativasSemAvisoApos(
      @Nullable ContaId depoisDe, String tipoOutbox, String prefixoTitular, int limite);

  /** Dados mínimos da conta ativa necessários para enfileirar o aviso legal. */
  record ContaAtiva(ContaId id, Email email, Idioma idioma) {}
}
