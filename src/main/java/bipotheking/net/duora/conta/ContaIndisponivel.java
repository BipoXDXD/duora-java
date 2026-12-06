package bipotheking.net.duora.conta;

import bipotheking.net.duora.nucleo.ErroDeNegocio;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Constrói a recusa {@link CodigoSessao#CONTA_INDISPONIVEL} enriquecendo contas {@code SUSPENSA} e
 * {@code BANIDA} com {@code situacao} e {@code motivo}. Nunca envia {@code situacao} para conta
 * disponível ou excluída.
 */
@Component
public class ContaIndisponivel {

  static final String FALLBACK_SUSPENSA =
      "Sua conta está suspensa enquanto analisamos uma denúncia.";
  static final String FALLBACK_BANIDA = "Violação dos termos de uso.";

  private final Supplier<Optional<MotivoDeIndisponibilidade>> provedor;

  @Autowired
  ContaIndisponivel(ObjectProvider<MotivoDeIndisponibilidade> provedor) {
    ObjectProvider<MotivoDeIndisponibilidade> p = Objects.requireNonNull(provedor);
    this.provedor = () -> p.orderedStream().findFirst();
  }

  private ContaIndisponivel(Supplier<Optional<MotivoDeIndisponibilidade>> provedor) {
    this.provedor = provedor;
  }

  /** Uso exclusivo de testes unitários sem contexto Spring. */
  public static ContaIndisponivel semMotivoEspecifico() {
    return new ContaIndisponivel(Optional::empty);
  }

  public ErroDeNegocio erro(ContaId conta, EstadoConta estado) {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(estado, "estado");
    if (estado == EstadoConta.SUSPENSA || estado == EstadoConta.BANIDA) {
      String motivo =
          provedor
              .get()
              .flatMap(m -> m.motivo(conta, estado))
              .filter(s -> !s.isBlank())
              .orElse(fallback(estado));
      return new ErroDeNegocio(
          CodigoSessao.CONTA_INDISPONIVEL,
          CodigoSessao.CONTA_INDISPONIVEL.mensagem(),
          Map.of("situacao", estado.name(), "motivo", motivo));
    }
    return semSituacao();
  }

  public static ErroDeNegocio semSituacao() {
    return new ErroDeNegocio(
        CodigoSessao.CONTA_INDISPONIVEL, CodigoSessao.CONTA_INDISPONIVEL.mensagem());
  }

  private static String fallback(EstadoConta estado) {
    return estado == EstadoConta.SUSPENSA ? FALLBACK_SUSPENSA : FALLBACK_BANIDA;
  }
}
