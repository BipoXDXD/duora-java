package bipotheking.net.duora.conta;

import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Identificação de contas reservadas para smoke/rodada automatizada ({@code @teste.duora.invalid}),
 * usadas pelos módulos para mantê-las fora de métricas reais e isoladas do pareamento comum.
 */
public interface ContasDeTesteDoAmbiente {

  String DOMINIO_DE_TESTE = "@teste.duora.invalid";

  static boolean eDeTeste(@Nullable String email) {
    return email != null && email.strip().toLowerCase(Locale.ROOT).endsWith(DOMINIO_DE_TESTE);
  }

  Set<ContaId> contasDeTeste();
}
