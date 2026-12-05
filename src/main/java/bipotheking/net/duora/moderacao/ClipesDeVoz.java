package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.RepositorioDeClipesDeVoz.DenunciaParaClipe;
import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recepção consentida e validação estrita de WAV (PCM 16kHz, mono, 16-bit, 1.000–61.000 ms, até
 * 2.000.000 bytes) dentro de 10 minutos da denúncia pelo autor.
 */
@Service
public class ClipesDeVoz {

  public static final int MAXIMO_BYTES = 2_000_000;
  private static final int TAXA_HZ = 16_000;
  private static final int CANAIS = 1;
  private static final int BITS_POR_AMOSTRA = 16;
  private static final int BLOCK_ALIGN = 2;
  private static final int BYTE_RATE = TAXA_HZ * BLOCK_ALIGN;
  private static final long MINIMO_AMOSTRAS = 16_000L;
  private static final long MAXIMO_AMOSTRAS = 976_000L;
  private static final long JANELA_SEGUNDOS = 600L;

  private static final Set<TipoDeContextoDenuncia> CONTEXTOS_ACEITOS =
      EnumSet.of(
          TipoDeContextoDenuncia.ENCONTRO,
          TipoDeContextoDenuncia.MENSAGEM_ENCONTRO,
          TipoDeContextoDenuncia.CONEXAO,
          TipoDeContextoDenuncia.MENSAGEM_CONEXAO);

  private final RepositorioDeClipesDeVoz repositorio;

  ClipesDeVoz(RepositorioDeClipesDeVoz repositorio) {
    this.repositorio = repositorio;
  }

  public enum Codigo implements CodigoDeErro {
    CLIPE_INVALIDO(
        TipoDeErro.REGRA_DE_NEGOCIO,
        "Clipe inválido",
        "O áudio enviado não está no formato aceito."),
    CLIPE_DUPLICADO(
        TipoDeErro.CONFLITO, "Clipe já enviado", "Esta denúncia já possui um clipe de áudio."),
    CLIPE_GRANDE_DEMAIS(
        TipoDeErro.GRANDE_DEMAIS, "Clipe grande demais", "O áudio pode ter até 2.000.000 bytes."),
    CONSENTIMENTO_NECESSARIO(
        TipoDeErro.REGRA_DE_NEGOCIO,
        "Consentimento necessário",
        "Confirme o consentimento explícito para enviar o áudio."),
    PRAZO_DO_CLIPE_EXPIRADO(
        TipoDeErro.REGRA_DE_NEGOCIO,
        "Prazo expirado",
        "O prazo de 10 minutos para enviar o áudio da denúncia já passou.");

    private final TipoDeErro tipo;
    private final String titulo;
    private final String mensagem;

    Codigo(TipoDeErro tipo, String titulo, String mensagem) {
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

  @Transactional
  public void receber(UUID denunciaId, ContaId denunciante, byte[] wav, boolean consentimento) {
    Objects.requireNonNull(denunciaId, "denunciaId");
    Objects.requireNonNull(denunciante, "denunciante");
    Objects.requireNonNull(wav, "wav");

    DenunciaParaClipe denuncia =
        repositorio
            .localizarParaClipe(denunciaId, denunciante)
            .orElseThrow(CodigoModeracao.CONTEXTO_INEXISTENTE::erro);

    if (!CONTEXTOS_ACEITOS.contains(denuncia.contextoTipo())) {
      throw CodigoModeracao.DENUNCIA_INVALIDA.erro();
    }
    if (!consentimento) {
      throw Codigo.CONSENTIMENTO_NECESSARIO.erro();
    }
    if (denuncia.agoraPg().isAfter(denuncia.criadaEm().plusSeconds(JANELA_SEGUNDOS))) {
      throw Codigo.PRAZO_DO_CLIPE_EXPIRADO.erro();
    }
    if (wav.length > MAXIMO_BYTES) {
      throw Codigo.CLIPE_GRANDE_DEMAIS.erro();
    }

    int duracaoMs = validarWav(wav);
    repositorio.guardar(denunciaId, wav, duracaoMs, denuncia.agoraPg());
  }

  @Transactional(readOnly = true)
  public Optional<byte[]> ler(UUID denunciaId) {
    Objects.requireNonNull(denunciaId, "denunciaId");
    return repositorio.ler(denunciaId);
  }

  private static int validarWav(byte[] wav) {
    if (wav.length < 44) {
      throw Codigo.CLIPE_INVALIDO.erro();
    }
    if (!ascii(wav, 0, "RIFF") || !ascii(wav, 8, "WAVE")) {
      throw Codigo.CLIPE_INVALIDO.erro();
    }
    long riffSize = uint32LE(wav, 4);
    if (riffSize < 4L || 8L + riffSize != wav.length) {
      throw Codigo.CLIPE_INVALIDO.erro();
    }

    boolean viuFmt = false;
    boolean viuData = false;
    long dataSize = -1;
    int offset = 12;

    while (offset < wav.length) {
      if (offset + 8 > wav.length) {
        throw Codigo.CLIPE_INVALIDO.erro();
      }
      String id = new String(wav, offset, 4, StandardCharsets.US_ASCII);
      long chunkSize = uint32LE(wav, offset + 4);
      long payloadStart = offset + 8L;
      long payloadEnd = payloadStart + chunkSize;
      if (payloadEnd > wav.length) {
        throw Codigo.CLIPE_INVALIDO.erro();
      }

      if ("fmt ".equals(id)) {
        if (viuFmt || chunkSize < 16L) {
          throw Codigo.CLIPE_INVALIDO.erro();
        }
        int audioFormat = uint16LE(wav, offset + 8);
        int canais = uint16LE(wav, offset + 10);
        long sampleRate = uint32LE(wav, offset + 12);
        long byteRate = uint32LE(wav, offset + 16);
        int blockAlign = uint16LE(wav, offset + 20);
        int bitsPerSample = uint16LE(wav, offset + 22);
        if (audioFormat != 1
            || canais != CANAIS
            || sampleRate != TAXA_HZ
            || byteRate != BYTE_RATE
            || blockAlign != BLOCK_ALIGN
            || bitsPerSample != BITS_POR_AMOSTRA) {
          throw Codigo.CLIPE_INVALIDO.erro();
        }
        if (chunkSize != 16L && (chunkSize != 18L || uint16LE(wav, offset + 24) != 0)) {
          throw Codigo.CLIPE_INVALIDO.erro();
        }
        viuFmt = true;
      } else if ("data".equals(id)) {
        if (viuData || !viuFmt) {
          throw Codigo.CLIPE_INVALIDO.erro();
        }
        dataSize = chunkSize;
        viuData = true;
      }

      long proximo = payloadEnd + (chunkSize & 1L);
      if (proximo > wav.length) {
        throw Codigo.CLIPE_INVALIDO.erro();
      }
      offset = Math.toIntExact(proximo);
    }

    if (!viuFmt || !viuData || dataSize <= 0L || (dataSize % BLOCK_ALIGN) != 0L) {
      throw Codigo.CLIPE_INVALIDO.erro();
    }
    long amostras = dataSize / BLOCK_ALIGN;
    if (amostras < MINIMO_AMOSTRAS || amostras > MAXIMO_AMOSTRAS) {
      throw Codigo.CLIPE_INVALIDO.erro();
    }
    return Math.toIntExact((amostras * 1000L) / TAXA_HZ);
  }

  private static boolean ascii(byte[] dados, int offset, String esperado) {
    for (int i = 0; i < esperado.length(); i++) {
      if (dados[offset + i] != (byte) esperado.charAt(i)) {
        return false;
      }
    }
    return true;
  }

  private static int uint16LE(byte[] dados, int offset) {
    return (dados[offset] & 0xFF) | ((dados[offset + 1] & 0xFF) << 8);
  }

  private static long uint32LE(byte[] dados, int offset) {
    return (dados[offset] & 0xFFL)
        | ((dados[offset + 1] & 0xFFL) << 8)
        | ((dados[offset + 2] & 0xFFL) << 16)
        | ((dados[offset + 3] & 0xFFL) << 24);
  }
}
