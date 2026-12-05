package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.chat.ImagensDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.conta.SuspensaoDeContas;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDenuncias;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.texto.TextoDeUsuario;
import bipotheking.net.duora.web.LimiteDeTaxa;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Registro de denúncias com resolução de contexto no servidor e efeitos imediatos em transação. */
@Service
public class Denuncias {

  private static final int TAMANHO_MAXIMO_DETALHE = 500;
  private static final String REGRA_LIMITE = "denuncia";

  private final RepositorioDeDenuncias repositorio;
  private final Map<TipoDeContextoDenuncia, ResolvedorDeContexto> resolvedores;
  private final VetosDePar vetos;
  private final ImagensDoEncontro imagens;
  private final SuspensaoDeContas suspensao;
  private final ObjectProvider<RegistroDeDecisaoAutomatica> decisaoAutomatica;
  private final Sessoes sessoes;
  private final LimiteDeTaxa limiteDeTaxa;
  private final ApplicationEventPublisher eventos;
  private final GeradorDeIds geradorDeIds;
  private final Clock relogio;
  private final TransactionTemplate transacao;
  private final GuardasDeContas guardas;
  private final AberturaDeEncontro abertura;
  private final ObjectProvider<GuardasDaModeracao> guardasDaModeracao;
  private final EvidenciasDeMensagemConexao evidencias;
  private final Map<TipoDeContextoDenuncia, EfeitoDaDenunciaRegistrada> efeitos;
  private final CanalDeEventos canalDeEventos;

  Denuncias(
      RepositorioDeDenuncias repositorio,
      List<ResolvedorDeContexto> resolvedores,
      VetosDePar vetos,
      ImagensDoEncontro imagens,
      SuspensaoDeContas suspensao,
      ObjectProvider<RegistroDeDecisaoAutomatica> decisaoAutomatica,
      Sessoes sessoes,
      LimiteDeTaxa limiteDeTaxa,
      ApplicationEventPublisher eventos,
      GeradorDeIds geradorDeIds,
      Clock relogio,
      TransactionTemplate transacao,
      GuardasDeContas guardas,
      AberturaDeEncontro abertura,
      ObjectProvider<GuardasDaModeracao> guardasDaModeracao,
      EvidenciasDeMensagemConexao evidencias,
      List<EfeitoDaDenunciaRegistrada> efeitos,
      CanalDeEventos canalDeEventos) {
    this.repositorio = repositorio;
    this.resolvedores =
        resolvedores.stream()
            .collect(Collectors.toUnmodifiableMap(ResolvedorDeContexto::tipo, Function.identity()));
    this.vetos = vetos;
    this.imagens = imagens;
    this.suspensao = suspensao;
    this.decisaoAutomatica = decisaoAutomatica;
    this.sessoes = sessoes;
    this.limiteDeTaxa = limiteDeTaxa;
    this.eventos = eventos;
    this.geradorDeIds = geradorDeIds;
    this.relogio = relogio;
    this.transacao = transacao;
    this.guardas = guardas;
    this.abertura = abertura;
    this.guardasDaModeracao = guardasDaModeracao;
    this.evidencias = evidencias;
    this.efeitos = mapearEfeitos(efeitos);
    this.canalDeEventos = Objects.requireNonNull(canalDeEventos);
  }

  private static Map<TipoDeContextoDenuncia, EfeitoDaDenunciaRegistrada> mapearEfeitos(
      List<EfeitoDaDenunciaRegistrada> lista) {
    Map<TipoDeContextoDenuncia, EfeitoDaDenunciaRegistrada> mapa =
        new EnumMap<>(TipoDeContextoDenuncia.class);
    for (EfeitoDaDenunciaRegistrada efeito : lista) {
      for (TipoDeContextoDenuncia tipo : efeito.tipos()) {
        if (mapa.putIfAbsent(tipo, efeito) != null) {
          throw new IllegalStateException("Efeito duplicado para contexto de denúncia: " + tipo);
        }
      }
    }
    for (TipoDeContextoDenuncia tipo : TipoDeContextoDenuncia.values()) {
      if (!mapa.containsKey(tipo)) {
        throw new IllegalStateException("Efeito ausente para contexto de denúncia: " + tipo);
      }
    }
    return Map.copyOf(mapa);
  }

  public UUID denunciar(
      SessaoAtiva sessao,
      MotivoDenuncia motivo,
      @Nullable String detalheBruto,
      ContextoDenuncia contexto) {
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(contexto, "contexto");
    Optional<String> detalhe = validarDetalhe(detalheBruto);
    ResolvedorDeContexto resolvedor = resolvedores.get(contexto.tipo());
    if (resolvedor == null) {
      throw CodigoModeracao.CONTEXTO_INEXISTENTE.erro();
    }
    return Objects.requireNonNull(
        transacao.execute(_ -> {
          ContextoResolvido preliminar =
              resolvedor
                  .resolver(sessao.conta(), contexto.referencia())
                  .orElseThrow(CodigoModeracao.CONTEXTO_INEXISTENTE::erro);
          travarPar(sessao.conta(), preliminar.outro());
          sessoes.conferir(sessao);
          limiteDeTaxa.consumir(REGRA_LIMITE, sessao.conta().valor().toString());
          ContextoResolvido resolvido =
              resolvedor
                  .resolver(sessao.conta(), contexto.referencia())
                  .orElseThrow(CodigoModeracao.CONTEXTO_INEXISTENTE::erro);
          if (!resolvido.outro().equals(preliminar.outro())) {
            throw CodigoModeracao.CONTEXTO_INEXISTENTE.erro();
          }
          NovaDenuncia nova =
              new NovaDenuncia(sessao.conta(), resolvido.outro(), motivo, detalhe, contexto);
          return persistirComEfeitos(nova, resolvido);
        }));
  }

  public UUID registrar(NovaDenuncia nova) {
    Objects.requireNonNull(nova, "nova");
    Optional<ContextoResolvido> resolvido =
        Optional.ofNullable(resolvedores.get(nova.contexto().tipo()))
            .flatMap(r -> r.resolver(nova.denunciante(), nova.contexto().referencia()))
            .filter(r -> r.outro().equals(nova.denunciado()));
    return Objects.requireNonNull(
        transacao.execute(_ -> {
          travarPar(nova.denunciante(), nova.denunciado());
          ContextoResolvido contextoFinal =
              resolvido.orElseGet(() -> new ContextoResolvido(nova.denunciado(), Optional.empty()));
          return persistirComEfeitos(nova, contextoFinal);
        }));
  }

  private void travarPar(ContaId quem, ContaId alvo) {
    guardas.travar(List.of(quem, alvo));
    abertura.travarEstado();
  }

  private UUID persistirComEfeitos(NovaDenuncia nova, ContextoResolvido contextoResolvido) {
    EfeitoDaDenunciaRegistrada efeito = Objects.requireNonNull(efeitos.get(nova.contexto().tipo()));
    efeito.preparar();
    canalDeEventos.reunirNaTransacao();
    guardasDaModeracao.getObject().travarPar(ParDeContas.de(nova.denunciante(), nova.denunciado()));
    Instant agora = relogio.instant();
    Optional<SnapshotDeMensagem> snapshot = prepararSnapshot(nova, agora);
    UUID id = repositorio.registrarSeInexistente(geradorDeIds.novo(), nova, agora);
    snapshot.ifPresent(copia -> evidencias.vincular(id, copia));
    vetos.vetar(ParDeContas.de(nova.denunciante(), nova.denunciado()), MotivoVeto.DENUNCIA);
    if (nova.contexto().tipo() == TipoDeContextoDenuncia.IMAGEM_ENCONTRO) {
      UUID imagemId = UUID.fromString(nova.contexto().referencia());
      imagens.ocultarPara(imagemId, nova.denunciante());
    }
    if (nova.motivo() == MotivoDenuncia.PARECE_MENOR) {
      suspensao.suspender(nova.denunciado(), "parece menor de idade");
    }
    eventos.publishEvent(
        new DenunciaRegistrada(
            id, nova.denunciante(), nova.denunciado(), nova.motivo(), nova.contexto()));
    contextoResolvido
        .encontroId()
        .ifPresent(eid -> registrarDecisaoAutomatica(eid, nova.denunciante()));
    Optional<UUID> conexaoId =
        switch (nova.contexto().tipo()) {
          case MENSAGEM_CONEXAO -> snapshot.map(SnapshotDeMensagem::conexaoId);
          case CONEXAO -> parseUuid(nova.contexto().referencia());
          case ENCONTRO, MENSAGEM_ENCONTRO, IMAGEM_ENCONTRO -> Optional.empty();
        };
    efeito.aplicar(id, nova.denunciante(), contextoResolvido, conexaoId);
    return id;
  }

  private static Optional<UUID> parseUuid(String valor) {
    try {
      return Optional.of(UUID.fromString(valor));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }

  private Optional<SnapshotDeMensagem> prepararSnapshot(NovaDenuncia nova, Instant agora) {
    if (nova.contexto().tipo() != TipoDeContextoDenuncia.MENSAGEM_CONEXAO) {
      return Optional.empty();
    }
    ResolvedorDeContexto resolvedor = resolvedores.get(TipoDeContextoDenuncia.MENSAGEM_CONEXAO);
    if (resolvedor == null) {
      throw CodigoModeracao.CONTEXTO_INEXISTENTE.erro();
    }
    ContextoResolvido atual =
        resolvedor
            .resolver(nova.denunciante(), nova.contexto().referencia())
            .orElseThrow(CodigoModeracao.CONTEXTO_INEXISTENTE::erro);
    if (!atual.outro().equals(nova.denunciado())) {
      throw CodigoModeracao.CONTEXTO_INEXISTENTE.erro();
    }
    return Optional.of(
        evidencias.preparar(
            nova.denunciante(), UUID.fromString(nova.contexto().referencia()), agora));
  }

  private void registrarDecisaoAutomatica(String encontroId, ContaId quem) {
    RegistroDeDecisaoAutomatica registro = decisaoAutomatica.getIfAvailable();
    if (registro != null) {
      registro.registrarAutomatica(encontroId, quem);
    }
  }

  private static Optional<String> validarDetalhe(@Nullable String bruto) {
    if (bruto == null || bruto.isBlank()) {
      return Optional.empty();
    }
    return Optional.of(TextoDeUsuario.validar(bruto, TAMANHO_MAXIMO_DETALHE));
  }
}
