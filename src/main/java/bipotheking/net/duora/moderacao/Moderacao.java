package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.BanimentoDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.DenunciasPublicas;
import bipotheking.net.duora.conta.GuardaAntesDeRevogarSessoes;
import bipotheking.net.duora.conta.IdiomaDaConta;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.AbrirCasoDeAbusoInfantil;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ApagarMaterial;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.AprovarFoto;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ConfirmarDenuncia;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.DescartarDenuncia;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ManterBanimento;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.RecusarFoto;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.RecusarFotoEBanir;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.RegistrarReporte;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ResolverDenunciaPublica;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ReverterBanimento;
import bipotheking.net.duora.moderacao.dominio.DecisaoDeRecurso;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.moderacao.dominio.OrigemCasoAbuso;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDecisoesDeModeracao;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDecisoesDeModeracao.DenunciaParaDecisao;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeRecursos;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeRecursos.RecursoParaDecisao;
import bipotheking.net.duora.moderacao.dominio.SituacaoDenuncia;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.nucleo.TextoPorIdioma;
import bipotheking.net.duora.perfil.CodigoFoto;
import bipotheking.net.duora.perfil.FilaDeFotos;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.web.ArmazemDeImagens;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Orquestrador atômico das decisões humanas da moderação: toda execução grava decisão, efeitos nos
 * módulos donos e trilha imutável na mesma transação.
 */
@Service
public class Moderacao {

  private static final TextoPorIdioma ASSUNTO_RESPOSTA_RECURSO =
      new TextoPorIdioma("Duora: resposta ao seu pedido de revisão", "Duora: reply to your appeal");
  private static final TextoPorIdioma CORPO_RECURSO_REVERTIDO =
      new TextoPorIdioma("Sua conta foi reativada.", "Your account was reactivated.");
  private static final TextoPorIdioma CORPO_RECURSO_MANTIDO =
      new TextoPorIdioma(
          "A decisão foi mantida. Este pedido não tem nova revisão.",
          "The decision stands. This appeal can't be reviewed again.");

  private final RepositorioDeDecisoesDeModeracao decisoes;
  private final RepositorioDeRecursos recursos;
  private final CasosDeAbusoInfantil casos;
  private final Banimentos banimentos;
  private final BanimentoDeContas banimentoDeContas;
  private final FilaDeFotos filaDeFotos;
  private final DenunciasPublicas denunciasPublicas;
  private final ConteudoDenunciadoDoEncontro conteudoDoEncontro;
  private final GuardaAntesDeRevogarSessoes guardaAntesDeRevogar;
  private final Auditoria auditoria;
  private final Outbox outbox;
  private final ArmazemDeImagens armazem;
  private final Clock relogio;
  private final IdiomaDaConta idiomas;

  Moderacao(
      RepositorioDeDecisoesDeModeracao decisoes,
      RepositorioDeRecursos recursos,
      CasosDeAbusoInfantil casos,
      Banimentos banimentos,
      BanimentoDeContas banimentoDeContas,
      FilaDeFotos filaDeFotos,
      DenunciasPublicas denunciasPublicas,
      ConteudoDenunciadoDoEncontro conteudoDoEncontro,
      GuardaAntesDeRevogarSessoes guardaAntesDeRevogar,
      Auditoria auditoria,
      Outbox outbox,
      ArmazemDeImagens armazem,
      Clock relogio,
      IdiomaDaConta idiomas) {
    this.decisoes = Objects.requireNonNull(decisoes, "decisoes");
    this.recursos = Objects.requireNonNull(recursos, "recursos");
    this.casos = Objects.requireNonNull(casos, "casos");
    this.banimentos = Objects.requireNonNull(banimentos, "banimentos");
    this.banimentoDeContas = Objects.requireNonNull(banimentoDeContas, "banimentoDeContas");
    this.filaDeFotos = Objects.requireNonNull(filaDeFotos, "filaDeFotos");
    this.denunciasPublicas = Objects.requireNonNull(denunciasPublicas, "denunciasPublicas");
    this.conteudoDoEncontro = Objects.requireNonNull(conteudoDoEncontro, "conteudoDoEncontro");
    this.guardaAntesDeRevogar =
        Objects.requireNonNull(guardaAntesDeRevogar, "guardaAntesDeRevogar");
    this.auditoria = Objects.requireNonNull(auditoria, "auditoria");
    this.outbox = Objects.requireNonNull(outbox, "outbox");
    this.armazem = Objects.requireNonNull(armazem, "armazem");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
    this.idiomas = Objects.requireNonNull(idiomas, "idiomas");
  }

  @Transactional
  public ResultadoDaAcao executar(ContaId admin, AcaoDeModeracao acao) {
    Objects.requireNonNull(admin, "admin");
    Objects.requireNonNull(acao, "acao");
    return switch (acao) {
      case ConfirmarDenuncia cmd -> confirmar(admin, cmd.denuncia(), cmd.nota());
      case DescartarDenuncia cmd -> descartar(admin, cmd.denuncia(), cmd.nota());
      case AprovarFoto cmd -> aprovarFoto(admin, cmd.foto());
      case RecusarFoto cmd -> recusarFoto(admin, cmd.foto(), cmd.nota());
      case RecusarFotoEBanir cmd -> recusarFotoEBanir(admin, cmd.foto(), cmd.nota());
      case ManterBanimento cmd ->
          decidirRecurso(admin, cmd.recurso(), DecisaoDeRecurso.MANTIDA, cmd.nota());
      case ReverterBanimento cmd ->
          decidirRecurso(admin, cmd.recurso(), DecisaoDeRecurso.REVERTIDA, cmd.nota());
      case ResolverDenunciaPublica cmd ->
          resolverDenunciaPublica(admin, cmd.denunciaPublica(), cmd.nota());
      case AbrirCasoDeAbusoInfantil cmd -> {
        casos.abrir(admin, cmd.imagemId(), cmd.origem(), cmd.contaSuspeita(), cmd.denunciaId());
        yield new ResultadoDaAcao("ABERTO", false, false);
      }
      case RegistrarReporte cmd -> {
        casos.registrarReporte(admin, cmd.caso(), cmd.protocolo());
        yield new ResultadoDaAcao("REPORTADO", false, false);
      }
      case ApagarMaterial cmd -> {
        casos.apagarMaterial(admin, cmd.caso());
        yield new ResultadoDaAcao("APAGADO", false, false);
      }
    };
  }

  @Transactional
  public ResultadoDaAcao confirmarDenuncia(
      ContaId admin, UUID denunciaId, @Nullable String notaBruta) {
    return executar(admin, new ConfirmarDenuncia(denunciaId, Nota.de(notaBruta)));
  }

  @Transactional
  public ResultadoDaAcao descartarDenuncia(
      ContaId admin, UUID denunciaId, @Nullable String notaBruta) {
    return executar(admin, new DescartarDenuncia(denunciaId, Nota.de(notaBruta)));
  }

  @Transactional
  public ResultadoDaAcao aprovarFoto(ContaId admin, FotoId fotoId) {
    Objects.requireNonNull(admin, "admin");
    Objects.requireNonNull(fotoId, "fotoId");
    ContaId titular =
        filaDeFotos.titularDaPendente(fotoId).orElseThrow(CodigoFoto.FOTO_INEXISTENTE::erro);
    filaDeFotos.aprovar(fotoId);
    auditoria.registrar(
        admin,
        TipoDeAcao.FOTO_APROVADA,
        Optional.of(titular),
        Optional.of(fotoId.valor().toString()),
        Optional.empty());
    return new ResultadoDaAcao("APROVADA", false, false);
  }

  @Transactional
  public ResultadoDaAcao recusarFoto(ContaId admin, FotoId fotoId, @Nullable String notaBruta) {
    return recusarFoto(admin, fotoId, Nota.de(notaBruta));
  }

  @Transactional
  public ResultadoDaAcao recusarFotoEBanir(
      ContaId admin, FotoId fotoId, @Nullable String notaBruta) {
    return recusarFotoEBanir(admin, fotoId, Nota.de(notaBruta));
  }

  @Transactional
  public ResultadoDaAcao resolverDenunciaPublica(
      ContaId admin, UUID id, @Nullable String notaBruta) {
    return resolverDenunciaPublica(admin, id, Nota.de(notaBruta));
  }

  @Transactional
  public ResultadoDaAcao manterBanimento(
      ContaId admin, UUID recursoId, @Nullable String notaBruta) {
    return executar(admin, new ManterBanimento(recursoId, Nota.de(notaBruta)));
  }

  @Transactional
  public ResultadoDaAcao reverterBanimento(
      ContaId admin, UUID recursoId, @Nullable String notaBruta) {
    return executar(admin, new ReverterBanimento(recursoId, Nota.de(notaBruta)));
  }

  @Transactional
  public UUID abrirCasoDeAbusoInfantil(
      ContaId admin,
      UUID imagemId,
      String origem,
      Optional<ContaId> contaSuspeita,
      Optional<UUID> denunciaId) {
    OrigemCasoAbuso origemEnum = OrigemCasoAbuso.valueOf(origem);
    return casos.abrir(admin, imagemId, origemEnum, contaSuspeita, denunciaId);
  }

  @Transactional
  public ResultadoDaAcao registrarReporte(ContaId admin, UUID casoId, String protocolo) {
    casos.registrarReporte(admin, casoId, protocolo);
    return new ResultadoDaAcao("REPORTADO", false, false);
  }

  @Transactional
  public ResultadoDaAcao apagarMaterial(ContaId admin, UUID casoId) {
    return executar(admin, new ApagarMaterial(casoId));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void registrarAvisoLegalEnviado(ContaId admin, int enviados) {
    Objects.requireNonNull(admin, "admin");
    auditoria.registrar(
        admin,
        TipoDeAcao.AVISO_LEGAL_ENVIADO,
        Optional.empty(),
        Optional.empty(),
        Nota.de("enviados=" + enviados));
  }

  private ResultadoDaAcao confirmar(ContaId admin, UUID denunciaId, Optional<Nota> nota) {
    DenunciaParaDecisao denuncia = exigirDenunciaParaAdmin(admin, denunciaId);
    guardaAntesDeRevogar.travar(denuncia.denunciado());
    Instant agora = relogio.instant();
    if (!decisoes.resolverDenunciaPendente(denunciaId, SituacaoDenuncia.CONFIRMADA, admin, agora)) {
      throw CodigoModeracao.DENUNCIA_JA_RESOLVIDA.erro();
    }
    if (denuncia.motivo() == MotivoDenuncia.IMAGEM_SENSIVEL) {
      apagarImagensDaDenuncia(denuncia);
    }
    boolean contaBanida =
        banimentos.banir(
            denuncia.denunciado(),
            MotivoBanimento.DENUNCIA_CONFIRMADA,
            Optional.of(denunciaId),
            admin);
    auditoria.registrar(
        admin,
        TipoDeAcao.DENUNCIA_CONFIRMADA,
        Optional.of(denuncia.denunciado()),
        Optional.of(denunciaId.toString()),
        nota);
    if (contaBanida) {
      auditoria.registrar(
          admin,
          TipoDeAcao.CONTA_BANIDA,
          Optional.of(denuncia.denunciado()),
          Optional.of(denunciaId.toString()),
          Optional.empty());
    }
    return new ResultadoDaAcao("CONFIRMADA", contaBanida, false);
  }

  private ResultadoDaAcao descartar(ContaId admin, UUID denunciaId, Optional<Nota> nota) {
    DenunciaParaDecisao denuncia = exigirDenunciaParaAdmin(admin, denunciaId);
    guardaAntesDeRevogar.travar(denuncia.denunciado());
    Instant agora = relogio.instant();
    if (!decisoes.resolverDenunciaPendente(denunciaId, SituacaoDenuncia.DESCARTADA, admin, agora)) {
      throw CodigoModeracao.DENUNCIA_JA_RESOLVIDA.erro();
    }
    auditoria.registrar(
        admin,
        TipoDeAcao.DENUNCIA_DESCARTADA,
        Optional.of(denuncia.denunciado()),
        Optional.of(denunciaId.toString()),
        nota);
    boolean contaReativada = false;
    if (denuncia.motivo() == MotivoDenuncia.PARECE_MENOR
        && !decisoes.existeOutraPareceMenorPendente(denuncia.denunciado())) {
      contaReativada = banimentoDeContas.reativar(denuncia.denunciado());
      if (contaReativada) {
        auditoria.registrar(
            admin,
            TipoDeAcao.CONTA_REATIVADA,
            Optional.of(denuncia.denunciado()),
            Optional.of(denunciaId.toString()),
            Optional.empty());
      }
    }
    return new ResultadoDaAcao("DESCARTADA", false, contaReativada);
  }

  private ResultadoDaAcao recusarFoto(ContaId admin, FotoId fotoId, Optional<Nota> nota) {
    ContaId titular =
        filaDeFotos.titularDaPendente(fotoId).orElseThrow(CodigoFoto.FOTO_INEXISTENTE::erro);
    filaDeFotos.recusar(fotoId);
    auditoria.registrar(
        admin,
        TipoDeAcao.FOTO_RECUSADA,
        Optional.of(titular),
        Optional.of(fotoId.valor().toString()),
        nota);
    return new ResultadoDaAcao("RECUSADA", false, false);
  }

  private ResultadoDaAcao recusarFotoEBanir(ContaId admin, FotoId fotoId, Optional<Nota> nota) {
    ContaId titular =
        filaDeFotos.titularDaPendente(fotoId).orElseThrow(CodigoFoto.FOTO_INEXISTENTE::erro);
    guardaAntesDeRevogar.travar(titular);
    filaDeFotos.recusar(fotoId);
    boolean contaBanida =
        banimentos.banir(titular, MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin);
    auditoria.registrar(
        admin,
        TipoDeAcao.FOTO_RECUSADA_E_BANIDA,
        Optional.of(titular),
        Optional.of(fotoId.valor().toString()),
        nota);
    if (contaBanida) {
      auditoria.registrar(
          admin,
          TipoDeAcao.CONTA_BANIDA,
          Optional.of(titular),
          Optional.of(fotoId.valor().toString()),
          Optional.empty());
    }
    return new ResultadoDaAcao("RECUSADA", contaBanida, false);
  }

  private ResultadoDaAcao resolverDenunciaPublica(
      ContaId admin, UUID denunciaPublicaId, Optional<Nota> nota) {
    if (!denunciasPublicas.existe(denunciaPublicaId)) {
      throw CodigoModeracao.DENUNCIA_PUBLICA_INEXISTENTE.erro();
    }
    if (!denunciasPublicas.resolver(denunciaPublicaId)) {
      throw CodigoModeracao.DENUNCIA_PUBLICA_JA_RESOLVIDA.erro();
    }
    auditoria.registrar(
        admin,
        TipoDeAcao.DENUNCIA_PUBLICA_RESOLVIDA,
        Optional.empty(),
        Optional.of(denunciaPublicaId.toString()),
        nota);
    return new ResultadoDaAcao("RESOLVIDA", false, false);
  }

  private ResultadoDaAcao decidirRecurso(
      ContaId admin, UUID recursoId, DecisaoDeRecurso decisao, Optional<Nota> nota) {
    RecursoParaDecisao recurso =
        recursos
            .buscarParaDecisao(recursoId)
            .filter(r -> r.enviadoEm() != null)
            .orElseThrow(CodigoModeracao.RECURSO_INEXISTENTE::erro);
    if (recurso.decisao() != null) {
      throw CodigoModeracao.RECURSO_JA_DECIDIDO.erro();
    }
    Instant agora = relogio.instant();
    if (agora.isBefore(recurso.banidaEm().plus(Recursos.CARENCIA_PARA_DECISAO))) {
      throw CodigoModeracao.RECURSO_CEDO_DEMAIS.erro();
    }
    guardaAntesDeRevogar.travar(recurso.contaId());
    if (!recursos.decidir(recursoId, decisao, admin, agora)) {
      throw CodigoModeracao.RECURSO_JA_DECIDIDO.erro();
    }
    boolean contaReativada = false;
    if (decisao == DecisaoDeRecurso.REVERTIDA) {
      contaReativada = banimentoDeContas.revogarBanimento(recurso.contaId());
      decisoes.marcarBanimentoRevertido(recurso.contaId(), agora);
      enviarRespostaRecurso(recurso.contaId(), CORPO_RECURSO_REVERTIDO);
      auditoria.registrar(
          admin,
          TipoDeAcao.RECURSO_REVERTIDO,
          Optional.of(recurso.contaId()),
          Optional.of(recursoId.toString()),
          nota);
    } else {
      enviarRespostaRecurso(recurso.contaId(), CORPO_RECURSO_MANTIDO);
      auditoria.registrar(
          admin,
          TipoDeAcao.RECURSO_MANTIDO,
          Optional.of(recurso.contaId()),
          Optional.of(recursoId.toString()),
          nota);
    }
    return new ResultadoDaAcao(decisao.name(), false, contaReativada);
  }

  private void enviarRespostaRecurso(ContaId contaId, TextoPorIdioma corpo) {
    Idioma idioma = idiomas.de(contaId);
    String texto = corpo.em(idioma);
    recursos
        .emailDaConta(contaId)
        .ifPresent(email ->
            outbox.registrar(
                Outbox.EMAIL,
                "recurso:" + contaId.valor(),
                new MensagemDeEmail(
                    email, ASSUNTO_RESPOSTA_RECURSO.em(idioma), texto, "<p>" + texto + "</p>")));
  }

  private DenunciaParaDecisao exigirDenunciaParaAdmin(ContaId admin, UUID denunciaId) {
    DenunciaParaDecisao denuncia =
        decisoes.buscarDenuncia(denunciaId).orElseThrow(CodigoModeracao.DENUNCIA_INEXISTENTE::erro);
    if (denuncia.denunciado().equals(admin)) {
      throw CodigoModeracao.ACESSO_NEGADO.erro();
    }
    return denuncia;
  }

  private void apagarImagensDaDenuncia(DenunciaParaDecisao denuncia) {
    List<UUID> imagens = new ArrayList<>(decisoes.imagensDaEvidencia(denuncia.id()));
    if (denuncia.contextoTipo() == TipoDeContextoDenuncia.IMAGEM_ENCONTRO) {
      parseUuid(denuncia.contextoRef())
          .ifPresent(imagemId -> {
            if (!imagens.contains(imagemId)) {
              imagens.add(imagemId);
            }
          });
    }
    for (UUID imagemId : imagens) {
      conteudoDoEncontro.apagarImagem(imagemId);
      apagarModeracaoDepoisDoCommit(imagemId);
    }
  }

  private void apagarModeracaoDepoisDoCommit(UUID imagemId) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              armazem.apagar(CopiaDeImagensDaEvidencia.CATEGORIA_DESTINO, imagemId);
            }
          });
      return;
    }
    armazem.apagar(CopiaDeImagensDaEvidencia.CATEGORIA_DESTINO, imagemId);
  }

  private static Optional<UUID> parseUuid(String valor) {
    try {
      return Optional.of(UUID.fromString(valor));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }
}
