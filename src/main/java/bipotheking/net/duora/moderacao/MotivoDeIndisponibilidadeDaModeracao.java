package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.MotivoDeIndisponibilidade;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeBanimentos;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Resolve o motivo legível de contas suspensas ou banidas a partir dos registros de moderação. */
@Component
class MotivoDeIndisponibilidadeDaModeracao implements MotivoDeIndisponibilidade {

  private final RepositorioDeBanimentos repositorio;

  MotivoDeIndisponibilidadeDaModeracao(RepositorioDeBanimentos repositorio) {
    this.repositorio = Objects.requireNonNull(repositorio);
  }

  @Override
  public Optional<String> motivo(ContaId conta, EstadoConta estado) {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(estado, "estado");
    return switch (estado) {
      case BANIDA ->
          repositorio
              .banimentoAtivoDe(conta)
              .map(ativo ->
                  TextosDeMotivo.para(ativo.motivo(), ativo.motivoDenuncia().orElse(null)));
      case SUSPENSA ->
          repositorio.possuiDenunciaPareceMenorAtiva(conta)
              ? Optional.of(TextosDeMotivo.para(MotivoDenuncia.PARECE_MENOR))
              : Optional.empty();
      case PENDENTE, AGUARDANDO_VERIFICACAO, ATIVA, EXCLUIDA -> Optional.empty();
    };
  }
}
