package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.CanalDeEventos;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Efeitos do privado para conexões; exige as guardas A/R adquiridas pelo chamador. */
@Service
public class ConvitesDeConexao {

  private final EncontrosPrivados privados;
  private final AberturaDeEncontro abertura;
  private final CanalDeEventos eventos;

  ConvitesDeConexao(
      EncontrosPrivados privados, AberturaDeEncontro abertura, CanalDeEventos eventos) {
    this.privados = privados;
    this.abertura = abertura;
    this.eventos = eventos;
  }

  /** Antes de C, resolve prazos globais sob o registry já adquirido. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void prepararNaTransacao() {
    eventos.reunirNaTransacao();
    abertura.prepararPrivadosNaTransacao();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public ConvitePrivado criarNaTransacao(ContaId criador, String cenario) {
    return privados.criarNaTransacao(criador, Optional.of(cenario));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public EncontroAberto aceitarPorIdNaTransacao(
      String encontroId, ContaId criador, ContaId convidado) {
    return privados.aceitarPorIdNaTransacao(encontroId, criador, convidado);
  }
}
