package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContaResumo;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.moderacao.RepositorioDeFilaDeDenuncias.LinhaDetalhe;
import bipotheking.net.duora.moderacao.RepositorioDeFilaDeDenuncias.LinhaPendente;
import bipotheking.net.duora.moderacao.dominio.OrigemDenuncia;
import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import bipotheking.net.duora.moderacao.dominio.Severidade;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.perfil.PerfilPublico;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.Variante;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Leitura paginada da fila de denúncias pendentes e detalhe unificado para revisão humana. */
@Service
public class FilaDeDenuncias {

  public static final int TAMANHO_PAGINA = 50;
  public static final int PAGINA_MAXIMA = 100;
  private static final String CONTA_EXCLUIDA = "Conta excluída";
  private static final String TRIAGEM_AUTOMATICA = "Triagem automática";

  private final RepositorioDeFilaDeDenuncias repositorio;
  private final PrazosDeModeracao prazos;
  private final Perfis perfis;
  private final ConsultaDeContas contas;
  private final ArmazemDeImagens armazem;
  private final Clock relogio;

  FilaDeDenuncias(
      RepositorioDeFilaDeDenuncias repositorio,
      PrazosDeModeracao prazos,
      Perfis perfis,
      ConsultaDeContas contas,
      ArmazemDeImagens armazem,
      Clock relogio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.prazos = Objects.requireNonNull(prazos, "prazos");
    this.perfis = Objects.requireNonNull(perfis, "perfis");
    this.contas = Objects.requireNonNull(contas, "contas");
    this.armazem = Objects.requireNonNull(armazem, "armazem");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  @Transactional(readOnly = true)
  public List<DenunciaNaFila> pendentes(int pagina) {
    if (pagina < 0 || pagina > PAGINA_MAXIMA) {
      throw new ErroDeNegocio(
          CodigoModeracao.DENUNCIA_INVALIDA, "Informe uma página entre 0 e 100.");
    }
    List<LinhaPendente> linhas =
        repositorio.pendentes(prazos, pagina * TAMANHO_PAGINA, TAMANHO_PAGINA);
    Instant agora = relogio.instant();
    Map<ContaId, Optional<PerfilPublico>> perfisCache = new HashMap<>();
    return linhas.stream()
        .map(linha -> {
          Severidade severidade = Severidade.de(linha.motivo(), linha.origem());
          Instant prazo = prazos.prazo(severidade, linha.criadaEm());
          String apelido =
              perfilPublico(linha.denunciado(), perfisCache)
                  .map(PerfilPublico::apelido)
                  .orElse(CONTA_EXCLUIDA);
          return new DenunciaNaFila(
              linha.id(),
              linha.motivo(),
              severidade,
              linha.origem().name(),
              apelido,
              linha.criadaEm(),
              prazo,
              prazos.vencida(prazo, agora),
              rotuloContexto(linha.contextoTipo()));
        })
        .toList();
  }

  @Transactional(readOnly = true)
  public Optional<DetalheDaDenuncia> detalhe(UUID id) {
    Objects.requireNonNull(id, "id");
    Optional<LinhaDetalhe> encontrada = repositorio.detalhe(id);
    if (encontrada.isEmpty()) {
      return Optional.empty();
    }
    LinhaDetalhe linha = encontrada.get();
    Instant agora = relogio.instant();
    Severidade severidade = Severidade.de(linha.motivo(), linha.origem());
    Instant prazo = prazos.prazo(severidade, linha.criadaEm());
    Optional<PerfilPublico> perfilDenunciado = perfis.publico(linha.denunciado());
    String denunciadoApelido = perfilDenunciado.map(PerfilPublico::apelido).orElse(CONTA_EXCLUIDA);
    Optional<String> denunciadoFotoBorrada =
        perfilDenunciado.flatMap(PerfilPublico::fotoBorradaUrl);
    String denuncianteApelido =
        linha.origem() == OrigemDenuncia.TRIAGEM || linha.denunciante().isEmpty()
            ? TRIAGEM_AUTOMATICA
            : perfis
                .publico(linha.denunciante().get())
                .map(PerfilPublico::apelido)
                .orElse(CONTA_EXCLUIDA);
    EstadoConta situacao =
        contas.porId(linha.denunciado()).map(ContaResumo::estado).orElse(EstadoConta.EXCLUIDA);
    ConteudoParaRevisao conteudo =
        linha
            .evidencia()
            .orElseGet(
                () -> ConteudoParaRevisao.indisponivel(rotuloContexto(linha.contextoTipo())));
    return Optional.of(
        new DetalheDaDenuncia(
            linha.id(),
            linha.motivo(),
            severidade,
            linha.origem().name(),
            linha.detalhe(),
            denunciadoApelido,
            denunciadoFotoBorrada,
            denuncianteApelido,
            situacao,
            linha.outrasPendentesContraODenunciado(),
            linha.criadaEm(),
            prazo,
            prazos.vencida(prazo, agora),
            linha.clipeDuracaoMs(),
            conteudo));
  }

  @Transactional(readOnly = true)
  public Optional<Resource> imagemDaEvidencia(UUID denunciaId, UUID imagemId, Variante variante) {
    Objects.requireNonNull(denunciaId, "denunciaId");
    Objects.requireNonNull(imagemId, "imagemId");
    Objects.requireNonNull(variante, "variante");
    if (!repositorio.imagemPertenceADenuncia(denunciaId, imagemId)) {
      return Optional.empty();
    }
    return armazem.ler(CopiaDeImagensDaEvidencia.CATEGORIA_DESTINO, imagemId, variante);
  }

  private Optional<PerfilPublico> perfilPublico(
      ContaId conta, Map<ContaId, Optional<PerfilPublico>> cache) {
    return cache.computeIfAbsent(conta, perfis::publico);
  }

  private static String rotuloContexto(TipoDeContextoDenuncia tipo) {
    return switch (tipo) {
      case ENCONTRO -> "Encontro";
      case MENSAGEM_ENCONTRO -> "Mensagem no encontro";
      case IMAGEM_ENCONTRO -> "Imagem no encontro";
      case CONEXAO -> "Conversa";
      case MENSAGEM_CONEXAO -> "Mensagem na conversa";
    };
  }
}
