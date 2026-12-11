package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeRecursos;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeRecursos.LinhaDeRecursoPendente;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.web.LimiteDeTaxa;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Canal público de pedido único de revisão contra banimento e leitura da fila administrativa. */
@Service
public class Recursos {

  public static final int TAMANHO_PAGINA = 50;
  public static final int PAGINA_MAXIMA = FilaDeDenuncias.PAGINA_MAXIMA;
  static final Duration CARENCIA_PARA_DECISAO = Duration.ofHours(24);
  private static final String REGRA_LIMITE = "recurso-ip";
  private static final int TEXTO_MAXIMO = 1000;
  private static final int TOKEN_MAXIMO = 256;

  private final RepositorioDeRecursos repositorio;
  private final LimiteDeTaxa limiteDeTaxa;
  private final PrazosDeModeracao prazos;
  private final Clock relogio;

  Recursos(
      RepositorioDeRecursos repositorio,
      LimiteDeTaxa limiteDeTaxa,
      PrazosDeModeracao prazos,
      Clock relogio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.limiteDeTaxa = Objects.requireNonNull(limiteDeTaxa, "limiteDeTaxa");
    this.prazos = Objects.requireNonNull(prazos, "prazos");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  @Transactional
  public void enviarPedido(String tokenBruto, String textoBruto, String ip) {
    Objects.requireNonNull(ip, "ip");
    limiteDeTaxa.consumirPorIp(REGRA_LIMITE, ip);
    String texto = validarTexto(textoBruto);
    byte[] hash = resumoDoToken(tokenBruto);
    Instant agora = relogio.instant();
    if (!repositorio.registrarEnvio(hash, texto, agora)) {
      throw CodigoModeracao.RECURSO_INDISPONIVEL.erro();
    }
  }

  @Transactional(readOnly = true)
  public List<RecursoNaFila> pendentes(int pagina) {
    if (pagina < 0 || pagina > PAGINA_MAXIMA) {
      throw new ErroDeNegocio(
          CodigoModeracao.DENUNCIA_INVALIDA, "Informe uma página entre 0 e 100.");
    }
    List<LinhaDeRecursoPendente> linhas =
        repositorio.pendentes(pagina * TAMANHO_PAGINA, TAMANHO_PAGINA);
    Instant agora = relogio.instant();
    return linhas.stream()
        .map(linha -> {
          Instant liberado = linha.banidaEm().plus(CARENCIA_PARA_DECISAO);
          Instant prazo = prazos.prazoDoRecurso(linha.enviadoEm());
          String regra = TextosDeMotivo.daRegra(linha.motivoBanimento(), linha.motivoDenuncia());
          return new RecursoNaFila(
              linha.id(),
              linha.contaId(),
              linha.apelido(),
              linha.texto(),
              linha.motivoBanimento(),
              regra,
              linha.denunciaId(),
              linha.banidaEm(),
              linha.enviadoEm(),
              liberado,
              prazo,
              prazos.vencida(prazo, agora));
        })
        .toList();
  }

  private static byte[] resumoDoToken(@Nullable String tokenBruto) {
    if (tokenBruto == null || tokenBruto.isBlank() || tokenBruto.length() > TOKEN_MAXIMO) {
      throw CodigoModeracao.RECURSO_INDISPONIVEL.erro();
    }
    try {
      return Resumos.sha256(tokenBruto);
    } catch (RuntimeException e) {
      throw CodigoModeracao.RECURSO_INDISPONIVEL.erro();
    }
  }

  private static String validarTexto(@Nullable String bruto) {
    if (bruto == null) {
      throw new ErroDeNegocio(
          CodigoModeracao.DENUNCIA_INVALIDA,
          "Escreva seu pedido de revisão (1 a 1000 caracteres).");
    }
    String limpo = bruto.strip();
    if (limpo.isEmpty() || limpo.codePointCount(0, limpo.length()) > TEXTO_MAXIMO) {
      throw new ErroDeNegocio(
          CodigoModeracao.DENUNCIA_INVALIDA,
          "Escreva seu pedido de revisão (1 a 1000 caracteres).");
    }
    for (int i = 0; i < limpo.length(); ) {
      int cp = limpo.codePointAt(i);
      if (caractereProibido(cp)) {
        throw new ErroDeNegocio(
            CodigoModeracao.DENUNCIA_INVALIDA,
            "Escreva seu pedido de revisão (1 a 1000 caracteres).");
      }
      i += Character.charCount(cp);
    }
    return limpo;
  }

  private static boolean caractereProibido(int cp) {
    if (cp <= 0x001F) {
      return cp != '\n';
    }
    return (cp >= 0x007F && cp <= 0x009F)
        || (cp >= 0x202A && cp <= 0x202E)
        || (cp >= 0x2066 && cp <= 0x2069);
  }
}
