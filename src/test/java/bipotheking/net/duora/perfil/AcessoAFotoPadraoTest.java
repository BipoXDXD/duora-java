package bipotheking.net.duora.perfil;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContaResumo;
import bipotheking.net.duora.conta.EstadoConta;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Regra P3: a titular vê a nítida; parceiros com encontro ativo ou encerrado em até 24h veem a
 * borrada; estranhos e titulares inativos recebem {@link NivelDeAcesso#NENHUM}.
 */
class AcessoAFotoPadraoTest {

  private final Map<ContaId, ContaResumo> contas = new HashMap<>();
  private final Set<Set<ContaId>> encontrosRecentes = new HashSet<>();
  private @org.jspecify.annotations.Nullable Duration ultimaJanela;
  private final AcessoAFoto acesso =
      new AcessoAFotoPadrao(
          new ConsultaDeContas() {
            @Override
            public Optional<ContaResumo> porId(ContaId id) {
              return Optional.ofNullable(contas.get(id));
            }

            @Override
            public Map<ContaId, ContaResumo> porIds(Collection<ContaId> ids) {
              throw new UnsupportedOperationException("o acesso à foto lê uma conta por vez");
            }
          },
          (quemVe, titular, janela) -> {
            ultimaJanela = janela;
            return encontrosRecentes.contains(Set.of(quemVe, titular));
          });

  @Test
  void titularVeNitida() {
    ContaId titular = conta(EstadoConta.ATIVA);

    assertThat(acesso.nivel(titular, titular)).isEqualTo(NivelDeAcesso.NITIDA);
  }

  @Test
  void parDeEncontroAtivoOuRecenteVeBorradaEJanelaEhDeVinteEQuatroHoras() {
    ContaId titular = conta(EstadoConta.ATIVA);
    ContaId par = conta(EstadoConta.ATIVA);
    encontrosRecentes.add(Set.of(titular, par));

    assertThat(acesso.nivel(par, titular)).isEqualTo(NivelDeAcesso.BORRADA);
    assertThat(ultimaJanela).isEqualTo(Duration.ofHours(24));
  }

  @Test
  void estranhoSemEncontroRecebeNenhum() {
    ContaId titular = conta(EstadoConta.ATIVA);
    ContaId estranho = conta(EstadoConta.ATIVA);

    assertThat(acesso.nivel(estranho, titular)).isEqualTo(NivelDeAcesso.NENHUM);
  }

  @Test
  void titularSuspensoNinguemVeNemOPar() {
    ContaId titular = conta(EstadoConta.SUSPENSA);
    ContaId par = conta(EstadoConta.ATIVA);
    encontrosRecentes.add(Set.of(titular, par));

    assertThat(acesso.nivel(par, titular)).isEqualTo(NivelDeAcesso.NENHUM);
    assertThat(acesso.nivel(titular, titular)).isEqualTo(NivelDeAcesso.NENHUM);
  }

  @Test
  void titularExcluidoNinguemVeNemOPar() {
    ContaId titular = conta(EstadoConta.EXCLUIDA);
    ContaId par = conta(EstadoConta.ATIVA);
    encontrosRecentes.add(Set.of(titular, par));

    assertThat(acesso.nivel(par, titular)).isEqualTo(NivelDeAcesso.NENHUM);
    assertThat(acesso.nivel(titular, titular)).isEqualTo(NivelDeAcesso.NENHUM);
  }

  private ContaId conta(EstadoConta estado) {
    ContaId id = new ContaId(UUID.randomUUID());
    contas.put(
        id,
        new ContaResumo(
            id,
            estado,
            LocalDate.of(1990, 5, 10),
            true,
            Instant.parse("2026-11-22T12:00:00Z"),
            false));
    return id;
  }
}
