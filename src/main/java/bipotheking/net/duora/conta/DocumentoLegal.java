package bipotheking.net.duora.conta;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Documento legal versionado: termos e privacidade no cadastro, consentimento biométrico ao abrir a
 * primeira sessão de verificação de idade de cada versão, e central informativa de segurança (sem
 * aceite).
 */
public enum DocumentoLegal {
  TERMOS("termos", true),
  PRIVACIDADE("privacidade", true),
  BIOMETRIA("biometria", true),
  SEGURANCA("seguranca", false);

  private final String caminho;
  private final boolean exigeAceite;

  DocumentoLegal(String caminho, boolean exigeAceite) {
    this.caminho = caminho;
    this.exigeAceite = exigeAceite;
  }

  /** Nome na URL ({@code /api/legal/<caminho>}) e no arquivo ({@code <caminho>.md}). */
  public String caminho() {
    return caminho;
  }

  /** Se o documento exige registro de aceite da pessoa em {@code aceite_documento}. */
  public boolean exigeAceite() {
    return exigeAceite;
  }

  /** Documentos que participam de aceites no cadastro ou na verificação biométrica. */
  public static List<DocumentoLegal> aceitaveis() {
    return Arrays.stream(values()).filter(DocumentoLegal::exigeAceite).toList();
  }

  public static Optional<DocumentoLegal> doCaminho(String caminho) {
    return Arrays.stream(values()).filter(d -> d.caminho.equals(caminho)).findFirst();
  }
}
