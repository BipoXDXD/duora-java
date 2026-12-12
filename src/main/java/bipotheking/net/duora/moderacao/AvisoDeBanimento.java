package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaBanida;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContaSuspensa;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.IdiomaDaConta;
import bipotheking.net.duora.conta.MotivoDeIndisponibilidade;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.web.MensagensEmIngles;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Publica {@code moderacao.conta} de forma durável antes do commit da suspensão ou banimento e
 * entrega o aviso terminal antes de encerrar os streams abertos da conta após o commit.
 */
@Component
class AvisoDeBanimento {

  private static final String EVENTO_CONTA = "moderacao.conta";
  private static final String FALLBACK_SUSPENSA =
      "Sua conta está suspensa enquanto analisamos uma denúncia.";
  private static final String FALLBACK_BANIDA = "Violação dos termos de uso.";

  private final CanalDeEventos canalDeEventos;
  private final MotivoDeIndisponibilidade motivoDeIndisponibilidade;
  private final IdiomaDaConta idiomas;
  private final MensagensEmIngles ingles;

  AvisoDeBanimento(
      CanalDeEventos canalDeEventos,
      MotivoDeIndisponibilidade motivoDeIndisponibilidade,
      IdiomaDaConta idiomas,
      MensagensEmIngles ingles) {
    this.canalDeEventos = Objects.requireNonNull(canalDeEventos);
    this.motivoDeIndisponibilidade = Objects.requireNonNull(motivoDeIndisponibilidade);
    this.idiomas = Objects.requireNonNull(idiomas);
    this.ingles = Objects.requireNonNull(ingles);
  }

  record AvisoDeSituacao(String situacao, String motivo) {}

  @EventListener
  void aoBanir(ContaBanida evento) {
    agendarPublicacao(evento.conta(), EstadoConta.BANIDA);
  }

  @EventListener
  void aoSuspender(ContaSuspensa evento) {
    agendarPublicacao(evento.conta(), EstadoConta.SUSPENSA);
  }

  private void agendarPublicacao(ContaId conta, EstadoConta estado) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      // Roda antes da ColetaDaTransacao do CanalDeEventos (LOWEST_PRECEDENCE) e depois que
      // Banimentos persistiu BanimentoEntity com flush.
      TransactionSynchronizationManager.registerSynchronization(
          new PublicacaoAntesDoCommit(conta, estado));
      return;
    }
    Evento evento = criarEvento(conta, estado);
    canalDeEventos.publicar(conta, evento);
    canalDeEventos.encerrarStreamsComAviso(conta, evento);
  }

  private Evento criarEvento(ContaId conta, EstadoConta estado) {
    String fallback = estado == EstadoConta.SUSPENSA ? FALLBACK_SUSPENSA : FALLBACK_BANIDA;
    String motivo = motivoDeIndisponibilidade.motivo(conta, estado).orElse(fallback);
    return new Evento(
        EVENTO_CONTA, new AvisoDeSituacao(estado.name(), ingles.no(idiomas.de(conta), motivo)));
  }

  private final class PublicacaoAntesDoCommit implements TransactionSynchronization {

    private final ContaId conta;
    private final EstadoConta estado;
    private @Nullable Evento evento;

    PublicacaoAntesDoCommit(ContaId conta, EstadoConta estado) {
      this.conta = conta;
      this.estado = estado;
    }

    @Override
    public int getOrder() {
      return -100;
    }

    @Override
    public void beforeCommit(boolean readOnly) {
      this.evento = criarEvento(conta, estado);
      canalDeEventos.publicar(conta, this.evento);
    }

    @Override
    public void afterCommit() {
      if (this.evento != null) {
        canalDeEventos.encerrarStreamsLocaisComAviso(conta, this.evento);
      }
    }
  }
}
