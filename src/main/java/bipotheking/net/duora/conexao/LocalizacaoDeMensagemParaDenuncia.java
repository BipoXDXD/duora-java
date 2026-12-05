package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import java.util.UUID;

/** Metadados preliminares para obter as guardas; não concedem acesso ao conteúdo. */
public record LocalizacaoDeMensagemParaDenuncia(UUID conexaoId, ContaId autor) {
  public LocalizacaoDeMensagemParaDenuncia {
    Objects.requireNonNull(conexaoId, "conexaoId");
    Objects.requireNonNull(autor, "autor");
  }
}
