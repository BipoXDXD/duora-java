package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.pareamento.ParPareado;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

/**
 * Porta de {@code sala} para quem hospeda os encontros (a {@code room} até a Etapa 5). Os ids de
 * encontro e os convites são opacos para {@code sala}.
 */
public interface AberturaDeEncontro {

  /** Estado do encontro para o acompanhamento do pareamento na fila, com presenças preservadas. */
  record AcompanhamentoDoEncontro(
      boolean ativo, boolean canceladoPorAusencia, Set<ContaId> presentes) {}

  /** Metadados internos do privado; não incluem o token nem concedem acesso ao encontro. */
  record ConvitePorId(String cenarioId, boolean disponivel) {}

  /** Guarda global das salas, na transação corrente e antes de travar fila/histórico. */
  void travarEstado();

  /** Abre o encontro do par que a fila formou, no cenário dado. */
  EncontroAberto abrirPareado(ParPareado par, String cenarioId);

  /** Abre um encontro privado à espera de quem receber o convite. */
  ConvitePrivado abrirPrivado(ContaId criador, String cenarioId);

  /** Varre os prazos sob A/R herdadas, antes de o escritor adquirir C. */
  void prepararPrivadosNaTransacao();

  /** Efeito da abertura, sem adquirir novamente as guardas de contas ou registry. */
  ConvitePrivado abrirPrivadoNaTransacao(ContaId criador, String cenarioId);

  /** Põe o convidado no encontro do convite, que deixa de valer. */
  EncontroAberto entrarPrivado(String convite, ContaId convidado);

  /** Aceite por vínculo autorizado, sob A/R herdadas; o id não funciona como credencial. */
  EncontroAberto entrarPrivadoPorId(String encontroId, ContaId criador, ContaId convidado);

  /** O chamador autoriza o vínculo CONVITE antes de consultar estes metadados. */
  Optional<ConvitePorId> convitePorId(String encontroId, ContaId criador);

  /** Quem criou o convite, enquanto ele estiver aberto; usado, encerrado ou inexistente, vazio. */
  Optional<ContaId> criadorDoConvite(String convite);

  /** O encontro em andamento da conta, se houver. */
  Optional<String> encontroAtivoDe(ContaId conta);

  /** Se aquele encontro ainda está em andamento, independente de outros da mesma conta. */
  boolean ativo(String encontroId);

  /** Encerra todos os encontros da conta excluída, inclusive eventuais salas legadas. */
  void cancelarDaContaExcluida(ContaId conta);

  /** Encerra o encontro sem jogo (ex.: ninguém entrou no prazo). */
  void cancelar(String encontroId);

  /** Se a conta já ocupou o assento dela no encontro. */
  boolean presente(String encontroId, ContaId conta);

  /** Estado do encontro e quais contas da fila já chegaram, mesmo após cancelamento por prazo. */
  Optional<AcompanhamentoDoEncontro> acompanhar(String encontroId, Collection<ContaId> contas);
}
