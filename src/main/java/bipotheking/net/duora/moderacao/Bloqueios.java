package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeBloqueios;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.web.CodigoWeb;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Bloqueio mútuo entre contas: impede novo pareamento e encerra o encontro em curso. */
@Service
public class Bloqueios {

  private final RepositorioDeBloqueios repositorio;
  private final VetosDePar vetos;
  private final Sessoes sessoes;
  private final Map<TipoDeContextoDenuncia, ResolvedorDeContexto> resolvedores;
  private final ObjectProvider<RegistroDeDecisaoAutomatica> decisaoAutomatica;
  private final ApplicationEventPublisher eventos;
  private final TransactionTemplate transacao;
  private final Clock relogio;
  private final GuardasDeContas guardas;
  private final AberturaDeEncontro abertura;
  private final ObjectProvider<GuardasDaModeracao> guardasDaModeracao;

  Bloqueios(
      RepositorioDeBloqueios repositorio,
      VetosDePar vetos,
      Sessoes sessoes,
      List<ResolvedorDeContexto> resolvedores,
      ObjectProvider<RegistroDeDecisaoAutomatica> decisaoAutomatica,
      ApplicationEventPublisher eventos,
      TransactionTemplate transacao,
      Clock relogio,
      GuardasDeContas guardas,
      AberturaDeEncontro abertura,
      ObjectProvider<GuardasDaModeracao> guardasDaModeracao) {
    this.repositorio = repositorio;
    this.vetos = vetos;
    this.sessoes = sessoes;
    this.resolvedores =
        resolvedores.stream()
            .collect(Collectors.toUnmodifiableMap(ResolvedorDeContexto::tipo, Function.identity()));
    this.decisaoAutomatica = decisaoAutomatica;
    this.eventos = eventos;
    this.transacao = transacao;
    this.relogio = relogio;
    this.guardas = guardas;
    this.abertura = abertura;
    this.guardasDaModeracao = guardasDaModeracao;
  }

  public void bloquear(ContaId quem, ContaId alvo) {
    Objects.requireNonNull(quem, "quem");
    Objects.requireNonNull(alvo, "alvo");
    if (quem.equals(alvo)) {
      throw CodigoModeracao.BLOQUEIO_INVALIDO.erro();
    }
    transacao.executeWithoutResult(_ -> {
      travarPar(quem, alvo);
      registrarBloqueio(quem, alvo, Optional.empty());
    });
  }

  public void bloquearPorContexto(SessaoAtiva sessao, ContextoDenuncia contexto) {
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(contexto, "contexto");
    if (contexto.tipo() != TipoDeContextoDenuncia.ENCONTRO
        && contexto.tipo() != TipoDeContextoDenuncia.CONEXAO) {
      throw new ErroDeNegocio(CodigoWeb.CORPO_INVALIDO, "Contexto inválido para bloqueio.");
    }
    ResolvedorDeContexto resolvedor = resolvedores.get(contexto.tipo());
    if (resolvedor == null) {
      throw CodigoModeracao.CONTEXTO_INEXISTENTE.erro();
    }
    transacao.executeWithoutResult(_ -> {
      ContextoResolvido preliminar =
          resolvedor
              .resolver(sessao.conta(), contexto.referencia())
              .orElseThrow(CodigoModeracao.CONTEXTO_INEXISTENTE::erro);
      travarPar(sessao.conta(), preliminar.outro());
      sessoes.conferir(sessao);
      ContextoResolvido resolvido =
          resolvedor
              .resolver(sessao.conta(), contexto.referencia())
              .orElseThrow(CodigoModeracao.CONTEXTO_INEXISTENTE::erro);
      if (!resolvido.outro().equals(preliminar.outro())) {
        throw CodigoModeracao.CONTEXTO_INEXISTENTE.erro();
      }
      registrarBloqueio(sessao.conta(), resolvido.outro(), resolvido.encontroId());
    });
  }

  public boolean bloqueado(ContaId a, ContaId b) {
    Objects.requireNonNull(a, "a");
    Objects.requireNonNull(b, "b");
    if (a.equals(b)) {
      return false;
    }
    return repositorio.bloqueadoEntre(a, b);
  }

  private void travarPar(ContaId quem, ContaId alvo) {
    guardas.travar(List.of(quem, alvo));
    abertura.travarEstado();
  }

  private void registrarBloqueio(ContaId quem, ContaId alvo, Optional<String> encontroId) {
    guardasDaModeracao.getObject().travarPar(ParDeContas.de(quem, alvo));
    repositorio.registrarSeInexistente(quem, alvo, relogio.instant());
    vetos.vetar(ParDeContas.de(quem, alvo), MotivoVeto.BLOQUEIO);
    eventos.publishEvent(new BloqueioRegistrado(quem, alvo));
    encontroId.ifPresent(eid -> {
      RegistroDeDecisaoAutomatica registro = decisaoAutomatica.getIfAvailable();
      if (registro != null) {
        registro.registrarAutomatica(eid, quem);
      }
    });
  }
}
