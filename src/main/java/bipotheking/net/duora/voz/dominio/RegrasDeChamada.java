package bipotheking.net.duora.voz.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;
import bipotheking.net.duora.voz.ClienteDeVoz;
import bipotheking.net.duora.voz.EstadoDaChamada;
import bipotheking.net.duora.voz.Participacao;
import bipotheking.net.duora.voz.TipoDeContexto;
import bipotheking.net.duora.voz.VisaoDaChamada;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Regras puras de validade, prazos, posse de aparelho e visão da chamada de voz. */
public final class RegrasDeChamada {

  public static final Duration DURACAO_LEASE = Duration.ofSeconds(30);
  public static final Duration INTERVALO_BATIMENTO = Duration.ofSeconds(10);
  public static final Duration DURACAO_TOQUE = Duration.ofSeconds(45);
  public static final Duration RETENCAO_TERMINAL = Duration.ofMinutes(10);
  public static final Duration RETENCAO_COTAS = Duration.ofHours(1);

  public static final int LIMITE_SINAL = 60;
  public static final Duration JANELA_SINAL = Duration.ofSeconds(10);
  public static final int LIMITE_CREDENCIAIS = 20;
  public static final Duration JANELA_CREDENCIAIS = Duration.ofHours(1);

  private RegrasDeChamada() {}

  /** Recusas de domínio da máquina de estados de chamada de voz. */
  public enum Recusa implements CodigoDeErro {
    CHAMADA_INEXISTENTE(
        TipoDeErro.NAO_ENCONTRADO, "Chamada inexistente", "Esta chamada não está disponível."),
    VOZ_INDISPONIVEL(TipoDeErro.CONFLITO, "Voz indisponível", "Não é possível usar a voz agora."),
    ACAO_INVALIDA(
        TipoDeErro.REGRA_DE_NEGOCIO, "Ação inválida", "Esta ação não vale para o estado atual.");

    private final TipoDeErro tipo;
    private final String titulo;
    private final String mensagem;

    Recusa(TipoDeErro tipo, String titulo, String mensagem) {
      this.tipo = tipo;
      this.titulo = titulo;
      this.mensagem = mensagem;
    }

    @Override
    public TipoDeErro tipo() {
      return tipo;
    }

    @Override
    public String titulo() {
      return titulo;
    }

    public ErroDeNegocio erro() {
      return new ErroDeNegocio(this, mensagem);
    }
  }

  /**
   * Indica se a chamada está expirada no instante informado.
   *
   * <ul>
   *   <li>Em {@code TOCANDO}, exige prazo do toque não vencido ({@code agora < toqueAte}), lease
   *       ativo do iniciador e reserva do destinatário não vencida (mantida até {@code toqueAte}).
   *   <li>Em {@code ATIVA}, exige as duas ocupações presentes com {@code agora < venceEm}; em
   *       {@code CONEXAO} ambas precisam ter dono instalado.
   * </ul>
   */
  public static boolean expirada(Chamada chamada, Instant agora) {
    Objects.requireNonNull(chamada, "chamada");
    Objects.requireNonNull(agora, "agora");
    if (chamada.estado().terminal()) {
      return true;
    }
    Optional<Chamada.Ocupacao> a = chamada.ocupacaoA();
    Optional<Chamada.Ocupacao> b = chamada.ocupacaoB();
    if (a.isEmpty() || b.isEmpty()) {
      return true;
    }
    if (!agora.isBefore(a.get().venceEm()) || !agora.isBefore(b.get().venceEm())) {
      return true;
    }
    if (chamada.estado() == EstadoDaChamada.TOCANDO) {
      if (chamada.contexto().tipo() != TipoDeContexto.CONEXAO) {
        return true;
      }
      if (chamada.toqueAte().isEmpty() || !agora.isBefore(chamada.toqueAte().get())) {
        return true;
      }
      Optional<Chamada.Ocupacao> donoIniciador = chamada.ocupacaoDe(chamada.iniciador());
      return donoIniciador.isEmpty() || donoIniciador.get().dono().isEmpty();
    }
    if (chamada.contexto().tipo() == TipoDeContexto.CONEXAO) {
      return a.get().dono().isEmpty() || b.get().dono().isEmpty();
    }
    return false;
  }

  public static VisaoDaChamada visao(Chamada chamada, ContaId conta, ClienteDeVoz cliente) {
    Objects.requireNonNull(chamada, "chamada");
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(cliente, "cliente");
    if (!chamada.participantes().contem(conta)) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    Optional<Chamada.Ocupacao> minha = chamada.ocupacaoDe(conta);
    Optional<Chamada.Ocupacao> doOutro = chamada.ocupacaoDe(chamada.participantes().outro(conta));
    Participacao participacao =
        minha
            .flatMap(Chamada.Ocupacao::dono)
            .map(dono -> dono.equals(cliente) ? Participacao.PROPRIA : Participacao.OUTRO_APARELHO)
            .orElse(Participacao.AINDA_NAO_ENTROU);
    boolean meuMicrofone = minha.map(Chamada.Ocupacao::microfone).orElse(false);
    boolean microfoneDoOutro = doOutro.map(Chamada.Ocupacao::microfone).orElse(false);
    Optional<Instant> toqueAte =
        chamada.estado() == EstadoDaChamada.TOCANDO ? chamada.toqueAte() : Optional.empty();
    return new VisaoDaChamada(
        chamada.id(),
        chamada.contexto(),
        chamada.estado(),
        chamada.educadoPara(conta),
        chamada.versao(),
        chamada.negociacao(),
        toqueAte,
        participacao,
        meuMicrofone,
        microfoneDoOutro);
  }
}
