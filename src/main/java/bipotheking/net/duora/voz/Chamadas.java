package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.voz.dominio.AcaoDaChamada;
import bipotheking.net.duora.voz.dominio.Chamada;
import bipotheking.net.duora.voz.dominio.RegrasDeChamada;
import bipotheking.net.duora.voz.dominio.RegrasDeChamada.Recusa;
import bipotheking.net.duora.voz.dominio.RepositorioDeChamadas;
import bipotheking.net.duora.web.CodigoWeb;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Fachada autenticada e autorizada da máquina de estados de chamadas de voz 1:1. */
@Service
public class Chamadas {

  private final RepositorioDeChamadas repositorio;
  private final Map<TipoDeContexto, AutorizacaoDeVoz> autorizadores;
  private final GuardasDeContas guardas;
  private final Sessoes sessoes;
  private final CotasDeVoz cotas;
  private final CanalDeEventos canalDeEventos;
  private final CoordenacaoDeAvisos avisos;
  private final TransactionTemplate transacao;

  Chamadas(
      RepositorioDeChamadas repositorio,
      List<AutorizacaoDeVoz> autorizadores,
      GuardasDeContas guardas,
      Sessoes sessoes,
      CotasDeVoz cotas,
      CanalDeEventos canalDeEventos,
      CoordenacaoDeAvisos avisos,
      TransactionTemplate transacao) {
    this.repositorio = Objects.requireNonNull(repositorio);
    this.autorizadores = mapearAutorizadores(autorizadores);
    this.guardas = Objects.requireNonNull(guardas);
    this.sessoes = Objects.requireNonNull(sessoes);
    this.cotas = Objects.requireNonNull(cotas);
    this.canalDeEventos = Objects.requireNonNull(canalDeEventos);
    this.avisos = Objects.requireNonNull(avisos);
    this.transacao = Objects.requireNonNull(transacao);
  }

  private static Map<TipoDeContexto, AutorizacaoDeVoz> mapearAutorizadores(
      List<AutorizacaoDeVoz> lista) {
    Map<TipoDeContexto, AutorizacaoDeVoz> mapa = new EnumMap<>(TipoDeContexto.class);
    for (AutorizacaoDeVoz autorizador : lista) {
      if (mapa.putIfAbsent(autorizador.tipo(), autorizador) != null) {
        throw new IllegalStateException(
            "Autorizador duplicado para contexto de voz: " + autorizador.tipo());
      }
    }
    return Map.copyOf(mapa);
  }

  public VisaoDaChamada abrir(ContextoDeVoz contexto, SessaoAtiva sessao, UUID clienteId) {
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(clienteId, "clienteId");

    AutorizacaoDeVoz autorizador = autorizadorPara(contexto.tipo());
    ParticipantesDaVoz preliminar =
        autorizador
            .participantesAtivos(contexto, sessao.conta())
            .orElseThrow(Recusa.CHAMADA_INEXISTENTE::erro);
    ClienteDeVoz cliente = new ClienteDeVoz(sessao.id(), clienteId);

    return Objects.requireNonNull(
        transacao.execute(_ -> {
          guardas.travar(List.of(preliminar.par().menor(), preliminar.par().maior()));
          ParticipantesDaVoz confirmado =
              exigirContextoAtivo(autorizador, contexto, sessao.conta());
          if (!confirmado.equals(preliminar)) {
            throw Recusa.CHAMADA_INEXISTENTE.erro();
          }
          sessoes.conferir(sessao);
          canalDeEventos.reunirNaTransacao();
          Optional<Chamada> antes = repositorio.ativaNoContexto(contexto);
          Chamada chamada = repositorio.abrir(contexto, confirmado, sessao.conta(), cliente);
          cotas.exigir(sessao.conta(), CotasDeVoz.SINAL);
          if (antes.isEmpty()
              || !antes.get().id().equals(chamada.id())
              || antes.get().versao() != chamada.versao()) {
            publicarReferencia(chamada);
          }
          return RegrasDeChamada.visao(chamada, sessao.conta(), cliente);
        }));
  }

  public VisaoDaChamada atualizar(
      UUID chamadaId, SessaoAtiva sessao, UUID clienteId, long negociacao, AcaoDaChamada acao) {
    Objects.requireNonNull(chamadaId, "chamadaId");
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(clienteId, "clienteId");
    Objects.requireNonNull(acao, "acao");

    Chamada preliminar = exigirChamadaPreliminar(chamadaId, sessao.conta());
    AutorizacaoDeVoz autorizador = autorizadorPara(preliminar.contexto().tipo());
    ParticipantesDaVoz parPreliminar =
        autorizador
            .participantesAtivos(preliminar.contexto(), sessao.conta())
            .filter(p -> p.equals(preliminar.participantes()))
            .orElseThrow(Recusa.CHAMADA_INEXISTENTE::erro);
    ClienteDeVoz cliente = new ClienteDeVoz(sessao.id(), clienteId);

    return Objects.requireNonNull(
        transacao.execute(_ -> {
          guardas.travar(List.of(parPreliminar.par().menor(), parPreliminar.par().maior()));
          ParticipantesDaVoz confirmado =
              exigirContextoAtivo(autorizador, preliminar.contexto(), sessao.conta());
          if (!confirmado.equals(parPreliminar)) {
            throw Recusa.CHAMADA_INEXISTENTE.erro();
          }
          sessoes.conferir(sessao);
          canalDeEventos.reunirNaTransacao();
          Chamada atualizada =
              repositorio.atualizar(chamadaId, sessao.conta(), cliente, negociacao, acao);
          cotas.exigir(sessao.conta(), CotasDeVoz.SINAL);
          if (acao == AcaoDaChamada.ACEITAR
              || acao == AcaoDaChamada.RECUSAR
              || acao == AcaoDaChamada.ENCERRAR) {
            avisos.descartarChamadas(atualizada.id());
          }
          if (acao != AcaoDaChamada.BATIMENTO) {
            publicarReferencia(atualizada);
          }
          return RegrasDeChamada.visao(atualizada, sessao.conta(), cliente);
        }));
  }

  public VisaoDaChamada retomar(
      UUID chamadaId, SessaoAtiva sessao, UUID clienteId, boolean substituir) {
    Objects.requireNonNull(chamadaId, "chamadaId");
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(clienteId, "clienteId");

    Chamada preliminar = exigirChamadaPreliminar(chamadaId, sessao.conta());
    AutorizacaoDeVoz autorizador = autorizadorPara(preliminar.contexto().tipo());
    ParticipantesDaVoz parPreliminar =
        autorizador
            .participantesAtivos(preliminar.contexto(), sessao.conta())
            .filter(p -> p.equals(preliminar.participantes()))
            .orElseThrow(Recusa.CHAMADA_INEXISTENTE::erro);
    ClienteDeVoz cliente = new ClienteDeVoz(sessao.id(), clienteId);

    return Objects.requireNonNull(
        transacao.execute(_ -> {
          guardas.travar(List.of(parPreliminar.par().menor(), parPreliminar.par().maior()));
          ParticipantesDaVoz confirmado =
              exigirContextoAtivo(autorizador, preliminar.contexto(), sessao.conta());
          if (!confirmado.equals(parPreliminar)) {
            throw Recusa.CHAMADA_INEXISTENTE.erro();
          }
          sessoes.conferir(sessao);
          canalDeEventos.reunirNaTransacao();
          Chamada retomada = repositorio.retomar(chamadaId, sessao.conta(), cliente, substituir);
          cotas.exigir(sessao.conta(), CotasDeVoz.SINAL);
          publicarReferencia(retomada);
          return RegrasDeChamada.visao(retomada, sessao.conta(), cliente);
        }));
  }

  public Optional<VisaoDaChamada> atual(SessaoAtiva sessao, UUID clienteId) {
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(clienteId, "clienteId");
    exigirSessaoVigenteSemLock(sessao);
    ClienteDeVoz cliente = new ClienteDeVoz(sessao.id(), clienteId);
    return repositorio
        .atualDe(sessao.conta())
        .filter(c -> contextoAindaAutorizado(c, sessao.conta()))
        .map(c -> RegrasDeChamada.visao(c, sessao.conta(), cliente));
  }

  public Optional<VisaoDaChamada> porId(UUID chamadaId, SessaoAtiva sessao, UUID clienteId) {
    Objects.requireNonNull(chamadaId, "chamadaId");
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(clienteId, "clienteId");
    exigirSessaoVigenteSemLock(sessao);
    ClienteDeVoz cliente = new ClienteDeVoz(sessao.id(), clienteId);
    Instant agora = repositorio.agora();
    return repositorio
        .porId(chamadaId)
        .filter(c -> c.participantes().contem(sessao.conta()))
        .filter(c -> c.estado().terminal() || !RegrasDeChamada.expirada(c, agora))
        .filter(c -> contextoAindaAutorizado(c, sessao.conta()))
        .map(c -> RegrasDeChamada.visao(c, sessao.conta(), cliente));
  }

  public void autorizarSinal(UUID chamadaId, SessaoAtiva sessao, UUID clienteId, long negociacao) {
    Objects.requireNonNull(chamadaId, "chamadaId");
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(clienteId, "clienteId");

    Chamada preliminar = exigirChamadaPreliminar(chamadaId, sessao.conta());
    AutorizacaoDeVoz autorizador = autorizadorPara(preliminar.contexto().tipo());
    ParticipantesDaVoz parPreliminar =
        autorizador
            .participantesAtivos(preliminar.contexto(), sessao.conta())
            .filter(p -> p.equals(preliminar.participantes()))
            .orElseThrow(Recusa.CHAMADA_INEXISTENTE::erro);
    ClienteDeVoz cliente = new ClienteDeVoz(sessao.id(), clienteId);

    transacao.executeWithoutResult(_ -> {
      guardas.travar(List.of(parPreliminar.par().menor(), parPreliminar.par().maior()));
      ParticipantesDaVoz confirmado =
          exigirContextoAtivo(autorizador, preliminar.contexto(), sessao.conta());
      if (!confirmado.equals(parPreliminar)) {
        throw Recusa.CHAMADA_INEXISTENTE.erro();
      }
      sessoes.conferir(sessao);
      repositorio.exigirDonoParaSinal(chamadaId, sessao.conta(), cliente, negociacao);
      cotas.exigir(sessao.conta(), CotasDeVoz.SINAL);
    });
  }

  private Chamada exigirChamadaPreliminar(UUID chamadaId, ContaId conta) {
    Chamada chamada = repositorio.porId(chamadaId).orElseThrow(Recusa.CHAMADA_INEXISTENTE::erro);
    if (!chamada.participantes().contem(conta)
        || chamada.estado().terminal()
        || RegrasDeChamada.expirada(chamada, repositorio.agora())) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    return chamada;
  }

  private boolean contextoAindaAutorizado(Chamada chamada, ContaId conta) {
    AutorizacaoDeVoz autorizador = autorizadores.get(chamada.contexto().tipo());
    if (autorizador == null) {
      return false;
    }
    return autorizador
        .participantesAtivos(chamada.contexto(), conta)
        .filter(p -> p.equals(chamada.participantes()))
        .isPresent();
  }

  private void exigirSessaoVigenteSemLock(SessaoAtiva sessao) {
    if (!sessoes.vigente(sessao.id(), sessao.conta())) {
      throw new ErroDeNegocio(CodigoWeb.NAO_AUTENTICADO, "Entre para continuar.");
    }
  }

  private AutorizacaoDeVoz autorizadorPara(TipoDeContexto tipo) {
    AutorizacaoDeVoz autorizador = autorizadores.get(tipo);
    if (autorizador == null) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    return autorizador;
  }

  private static ParticipantesDaVoz exigirContextoAtivo(
      AutorizacaoDeVoz autorizador, ContextoDeVoz contexto, ContaId conta) {
    try {
      return autorizador.exigirAtivoParaAtualizar(contexto, conta);
    } catch (ErroDeNegocio erro) {
      if (erro.codigo().tipo() == TipoDeErro.NAO_ENCONTRADO) {
        throw Recusa.CHAMADA_INEXISTENTE.erro();
      }
      throw erro;
    }
  }

  private void publicarReferencia(Chamada chamada) {
    Evento evento =
        new Evento("voz.chamada", new ReferenciaDaChamada(chamada.id(), chamada.versao()));
    canalDeEventos.publicar(
        List.of(
            new Envio(chamada.participantes().par().menor(), evento),
            new Envio(chamada.participantes().par().maior(), evento)));
  }

  private record ReferenciaDaChamada(UUID chamadaId, long versao) {}
}
