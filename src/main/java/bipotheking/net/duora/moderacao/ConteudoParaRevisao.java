package bipotheking.net.duora.moderacao;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Evidência unificada exibida no painel de moderação; contém apenas itens do denunciado. */
public record ConteudoParaRevisao(
    boolean disponivel, String contexto, Optional<String> cenario, List<ItemRevisado> itens) {

  public ConteudoParaRevisao {
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(cenario, "cenario");
    Objects.requireNonNull(itens, "itens");
    itens = List.copyOf(itens);
  }

  public static ConteudoParaRevisao indisponivel(String contexto) {
    return new ConteudoParaRevisao(false, contexto, Optional.empty(), List.of());
  }

  public static ConteudoParaRevisao indisponivel(String contexto, Optional<String> cenario) {
    return new ConteudoParaRevisao(false, contexto, cenario, List.of());
  }
}
