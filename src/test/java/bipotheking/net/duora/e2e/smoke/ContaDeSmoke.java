package bipotheking.net.duora.e2e.smoke;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.options.RequestOptions;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Conta reservada {@code @teste.duora.invalid} com sessão ativa e limpeza via exclusão HTTP. */
final class ContaDeSmoke {

  private final String email;
  private final BrowserContext contexto;
  private final AmbienteDeSmoke ambiente;
  private boolean excluida;

  ContaDeSmoke(String email, BrowserContext contexto, AmbienteDeSmoke ambiente) {
    this.email = email;
    this.contexto = contexto;
    this.ambiente = ambiente;
  }

  String email() {
    return email;
  }

  BrowserContext contexto() {
    return contexto;
  }

  void prepararPerfil(String apelido) {
    Map<String, Object> corpo = new HashMap<>();
    corpo.put("versao", null);
    corpo.put("apelido", apelido);
    corpo.put("pronomes", null);
    corpo.put("descricaoPronomes", null);
    corpo.put("intencoes", List.of("AMIZADE"));
    corpo.put("bio", "Conta automatizada de smoke");

    APIResponse resposta =
        contexto
            .request()
            .put(
                ambiente.url("api/perfil"),
                RequestOptions.create().setHeader("X-Duora", "1").setData(corpo));
    try {
      if (resposta.status() != 200) {
        throw new IllegalStateException(
            "Falha ao salvar perfil smoke: HTTP " + resposta.status() + " - " + resposta.text());
      }
    } finally {
      resposta.dispose();
    }
  }

  void sairDoEncontroSeAtivo() {
    APIResponse resposta =
        contexto
            .request()
            .post(
                ambiente.url("api/encontro/sair"),
                RequestOptions.create().setHeader("X-Duora", "1"));
    resposta.dispose();
  }

  void excluir() {
    if (excluida) {
      return;
    }
    APIResponse resposta =
        contexto
            .request()
            .post(
                ambiente.url("api/conta/exclusao"),
                RequestOptions.create()
                    .setHeader("X-Duora", "1")
                    .setData(Map.of("confirmo", true)));
    try {
      if (resposta.status() != 204) {
        throw new IllegalStateException(
            "Falha ao excluir conta smoke: HTTP " + resposta.status() + " - " + resposta.text());
      }
      excluida = true;
    } finally {
      resposta.dispose();
    }
  }
}
