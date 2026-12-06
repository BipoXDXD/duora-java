package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.GuardaAntesDeRevogarSessoes;
import bipotheking.net.duora.conta.SuspensaoDeContas;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.moderacao.dominio.OrigemCasoAbuso;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeCasosAbuso;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeCasosAbuso.CasoDeAbusoRegistro;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.Variante;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Fluxo isolado de casos manuais de abuso infantil / CSAM ({@code V125}): preservação em categoria
 * dedicada {@code abuso}, suspensão imediata do suspeito, auditoria em toda leitura e descarte
 * explícito apenas após protocolo oficial.
 */
@Service
public class CasosDeAbusoInfantil {

  public static final int TAMANHO_PAGINA = 50;
  public static final int PAGINA_MAXIMA = FilaDeDenuncias.PAGINA_MAXIMA;
  static final String CATEGORIA_ABUSO = "abuso";
  private static final String CATEGORIA_ENCONTRO = "encontro";
  private static final String CATEGORIA_MODERACAO = "moderacao";
  private static final String CONTA_EXCLUIDA = "Conta excluída";
  private static final int PROTOCOLO_MAXIMO = 120;
  private static final List<String> CANAIS_OFICIAIS =
      List.of(
          "https://servicos.dpf.gov.br/ferramentas/mobile/denuncia.html",
          "https://new.safernet.org.br/denuncie");

  private final RepositorioDeCasosAbuso repositorio;
  private final ArmazemDeImagens armazem;
  private final ConteudoDenunciadoDoEncontro conteudoDoEncontro;
  private final SuspensaoDeContas suspensaoDeContas;
  private final GuardaAntesDeRevogarSessoes guardaAntesDeRevogar;
  private final Auditoria auditoria;
  private final GeradorDeIds geradorDeIds;
  private final Clock relogio;

  CasosDeAbusoInfantil(
      RepositorioDeCasosAbuso repositorio,
      ArmazemDeImagens armazem,
      ConteudoDenunciadoDoEncontro conteudoDoEncontro,
      SuspensaoDeContas suspensaoDeContas,
      GuardaAntesDeRevogarSessoes guardaAntesDeRevogar,
      Auditoria auditoria,
      GeradorDeIds geradorDeIds,
      Clock relogio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.armazem = Objects.requireNonNull(armazem, "armazem");
    this.conteudoDoEncontro = Objects.requireNonNull(conteudoDoEncontro, "conteudoDoEncontro");
    this.suspensaoDeContas = Objects.requireNonNull(suspensaoDeContas, "suspensaoDeContas");
    this.guardaAntesDeRevogar =
        Objects.requireNonNull(guardaAntesDeRevogar, "guardaAntesDeRevogar");
    this.auditoria = Objects.requireNonNull(auditoria, "auditoria");
    this.geradorDeIds = Objects.requireNonNull(geradorDeIds, "geradorDeIds");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  @Transactional
  public UUID abrir(
      ContaId admin,
      UUID imagemId,
      OrigemCasoAbuso origem,
      Optional<ContaId> contaSuspeita,
      Optional<UUID> denunciaId) {
    Objects.requireNonNull(admin, "admin");
    Objects.requireNonNull(imagemId, "imagemId");
    Objects.requireNonNull(origem, "origem");
    Objects.requireNonNull(contaSuspeita, "contaSuspeita");
    Objects.requireNonNull(denunciaId, "denunciaId");

    contaSuspeita.ifPresent(guardaAntesDeRevogar::travar);
    repositorio.travarImagem(imagemId);

    Optional<UUID> existente = repositorio.idPorImagem(imagemId);
    if (existente.isPresent()) {
      return existente.get();
    }

    boolean jaPreservada =
        armazem.ler(CATEGORIA_ABUSO, imagemId, Variante.NITIDA).isPresent()
            && armazem.ler(CATEGORIA_ABUSO, imagemId, Variante.BORRADA).isPresent();
    if (!jaPreservada) {
      boolean copiada = armazem.copiar(CATEGORIA_ENCONTRO, CATEGORIA_ABUSO, imagemId);
      if (!copiada) {
        copiada = armazem.copiar(CATEGORIA_MODERACAO, CATEGORIA_ABUSO, imagemId);
      }
      if (copiada && TransactionSynchronizationManager.isSynchronizationActive()) {
        TransactionSynchronizationManager.registerSynchronization(
            new LimparCopiaSeRollback(CATEGORIA_ABUSO, imagemId));
      }
    }

    conteudoDoEncontro.apagarImagem(imagemId);
    contaSuspeita.ifPresent(
        conta -> suspensaoDeContas.suspender(conta, "suspeita de abuso infantil"));

    UUID casoId = geradorDeIds.novo();
    Instant agora = relogio.instant();
    repositorio.inserir(
        casoId,
        imagemId,
        origem,
        contaSuspeita.orElse(null),
        denunciaId.orElse(null),
        CATEGORIA_ABUSO,
        agora,
        admin);
    auditoria.registrar(
        admin,
        TipoDeAcao.CASO_ABERTO,
        contaSuspeita,
        Optional.of(casoId.toString()),
        Optional.empty());
    return casoId;
  }

  @Transactional
  public Resource lerImagem(UUID casoId, ContaId admin) {
    Objects.requireNonNull(casoId, "casoId");
    Objects.requireNonNull(admin, "admin");
    CasoDeAbusoRegistro caso =
        repositorio.porId(casoId).orElseThrow(CodigoModeracao.CASO_INEXISTENTE::erro);
    if (caso.materialApagadoEm() != null) {
      throw CodigoModeracao.MATERIAL_INDISPONIVEL.erro();
    }
    Resource recurso =
        armazem
            .ler(caso.categoriaArmazem(), caso.imagemId(), Variante.NITIDA)
            .orElseThrow(CodigoModeracao.MATERIAL_INDISPONIVEL::erro);
    auditoria.registrar(
        admin,
        TipoDeAcao.MATERIAL_VISTO,
        Optional.ofNullable(caso.contaSuspeita()),
        Optional.of(casoId.toString()),
        Optional.empty());
    return recurso;
  }

  @Transactional
  public void registrarReporte(ContaId admin, UUID casoId, @Nullable String protocoloBruto) {
    Objects.requireNonNull(admin, "admin");
    Objects.requireNonNull(casoId, "casoId");
    String protocolo = validarProtocolo(protocoloBruto);
    CasoDeAbusoRegistro caso =
        repositorio.porId(casoId).orElseThrow(CodigoModeracao.CASO_INEXISTENTE::erro);
    repositorio.registrarReporte(casoId, protocolo, admin, relogio.instant());
    auditoria.registrar(
        admin,
        TipoDeAcao.REPORTE_REGISTRADO,
        Optional.ofNullable(caso.contaSuspeita()),
        Optional.of(casoId.toString()),
        Nota.de(protocolo));
  }

  @Transactional
  public void apagarMaterial(ContaId admin, UUID casoId) {
    Objects.requireNonNull(admin, "admin");
    Objects.requireNonNull(casoId, "casoId");
    CasoDeAbusoRegistro caso =
        repositorio.porId(casoId).orElseThrow(CodigoModeracao.CASO_INEXISTENTE::erro);
    if (caso.reportadoEm() == null) {
      throw CodigoModeracao.PROTOCOLO_OBRIGATORIO.erro();
    }
    if (caso.materialApagadoEm() != null) {
      return;
    }
    boolean marcou = repositorio.marcarMaterialApagado(casoId, admin, relogio.instant());
    if (!marcou) {
      return;
    }
    apagarDepoisDoCommit(caso.categoriaArmazem(), caso.imagemId());
    auditoria.registrar(
        admin,
        TipoDeAcao.MATERIAL_APAGADO,
        Optional.ofNullable(caso.contaSuspeita()),
        Optional.of(casoId.toString()),
        Optional.empty());
  }

  @Transactional(readOnly = true)
  public List<CasoDeAbusoResumo> pendentes(int pagina) {
    if (pagina < 0 || pagina > PAGINA_MAXIMA) {
      throw new ErroDeNegocio(
          CodigoModeracao.DENUNCIA_INVALIDA, "Informe uma página entre 0 e 100.");
    }
    return repositorio.pendentes(pagina * TAMANHO_PAGINA, TAMANHO_PAGINA).stream()
        .map(registro ->
            new CasoDeAbusoResumo(
                registro.id(),
                registro.imagemId(),
                registro.origem(),
                registro.contaSuspeita() == null ? null : registro.contaSuspeita().valor(),
                registro.denunciaId(),
                registro.criadoEm(),
                registro.reportadoEm(),
                registro.materialApagadoEm()))
        .toList();
  }

  @Transactional(readOnly = true)
  public Optional<CasoDeAbusoDetalhe> detalhe(UUID casoId) {
    Objects.requireNonNull(casoId, "casoId");
    return repositorio
        .porId(casoId)
        .map(registro -> {
          @Nullable String apelido = apelidoSuspeita(registro.contaSuspeita());
          boolean disponivel =
              registro.materialApagadoEm() == null
                  && armazem
                      .ler(registro.categoriaArmazem(), registro.imagemId(), Variante.NITIDA)
                      .isPresent();
          return new CasoDeAbusoDetalhe(
              registro.id(),
              registro.imagemId(),
              registro.origem(),
              registro.contaSuspeita() == null ? null : registro.contaSuspeita().valor(),
              apelido,
              registro.denunciaId(),
              registro.protocolo(),
              registro.criadoEm(),
              registro.reportadoEm(),
              registro.materialApagadoEm(),
              disponivel);
        });
  }

  @Transactional(readOnly = true)
  public Optional<PacoteDeReporte> pacote(UUID casoId) {
    Objects.requireNonNull(casoId, "casoId");
    return repositorio
        .porId(casoId)
        .map(registro -> {
          @Nullable String apelido = apelidoSuspeita(registro.contaSuspeita());
          Optional<byte[]> nitida =
              registro.materialApagadoEm() == null
                  ? lerBytes(registro.categoriaArmazem(), registro.imagemId(), Variante.NITIDA)
                  : Optional.empty();
          Optional<byte[]> borrada =
              registro.materialApagadoEm() == null
                  ? lerBytes(registro.categoriaArmazem(), registro.imagemId(), Variante.BORRADA)
                  : Optional.empty();
          boolean disponivel = nitida.isPresent();
          return new PacoteDeReporte(
              registro.id(),
              registro.imagemId(),
              registro.origem(),
              registro.contaSuspeita() == null ? null : registro.contaSuspeita().valor(),
              apelido,
              registro.denunciaId(),
              registro.criadoEm(),
              nitida.map(Resumos::sha256Hex).orElse(null),
              borrada.map(Resumos::sha256Hex).orElse(null),
              nitida.map(bytes -> (long) bytes.length).orElse(null),
              disponivel,
              CANAIS_OFICIAIS);
        });
  }

  private @Nullable String apelidoSuspeita(@Nullable ContaId contaSuspeita) {
    if (contaSuspeita == null) {
      return null;
    }
    return repositorio.apelidoDaConta(contaSuspeita).orElse(CONTA_EXCLUIDA);
  }

  private Optional<byte[]> lerBytes(String categoria, UUID imagemId, Variante variante) {
    return armazem
        .ler(categoria, imagemId, variante)
        .flatMap(recurso -> {
          try (InputStream entrada = recurso.getInputStream()) {
            return Optional.of(entrada.readAllBytes());
          } catch (IOException _) {
            return Optional.empty();
          }
        });
  }

  private void apagarDepoisDoCommit(String categoria, UUID imagemId) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              armazem.apagar(categoria, imagemId);
            }
          });
      return;
    }
    armazem.apagar(categoria, imagemId);
  }

  private static String validarProtocolo(@Nullable String bruto) {
    if (bruto == null) {
      throw CodigoModeracao.PROTOCOLO_INVALIDO.erro();
    }
    String limpo = bruto.strip();
    if (limpo.isEmpty() || limpo.length() > PROTOCOLO_MAXIMO) {
      throw CodigoModeracao.PROTOCOLO_INVALIDO.erro();
    }
    for (int i = 0; i < limpo.length(); ) {
      int cp = limpo.codePointAt(i);
      if (cp <= 0x001F
          || (cp >= 0x007F && cp <= 0x009F)
          || (cp >= 0x202A && cp <= 0x202E)
          || (cp >= 0x2066 && cp <= 0x2069)) {
        throw CodigoModeracao.PROTOCOLO_INVALIDO.erro();
      }
      i += Character.charCount(cp);
    }
    return limpo;
  }

  private final class LimparCopiaSeRollback implements TransactionSynchronization {

    private final String categoria;
    private final UUID imagemId;

    LimparCopiaSeRollback(String categoria, UUID imagemId) {
      this.categoria = categoria;
      this.imagemId = imagemId;
    }

    @Override
    public void afterCompletion(int status) {
      if (status != STATUS_COMMITTED) {
        armazem.apagar(categoria, imagemId);
      }
    }
  }
}
