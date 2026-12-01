package bipotheking.net.duora.push.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.push.CodigoPush;
import bipotheking.net.duora.push.InscricoesDePush;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A chave pública VAPID e a inscrição de Web Push do navegador da sessão. Endpoint e chaves do
 * navegador nunca vão para log nem voltam na resposta.
 */
@RestController
@RequestMapping("/api/push")
class PushController {

  private final InscricoesDePush inscricoes;
  private final boolean habilitado;
  private final String chavePublica;

  /** Ligado, a {@code ConfiguracaoPush} já recusou o boot sem a chave pública. */
  PushController(
      InscricoesDePush inscricoes,
      @Value("${duora.push.habilitado:false}") boolean habilitado,
      @Value("${duora.push.chave-publica:}") String chavePublica) {
    this.inscricoes = inscricoes;
    this.habilitado = habilitado;
    this.chavePublica = chavePublica;
  }

  record ChavePublicaJson(String chave) {}

  record ChavesJson(@Nullable String p256dh, @Nullable String auth) {

    @Override
    public String toString() {
      return "ChavesJson[***]";
    }
  }

  record InscricaoJson(@Nullable String endpoint, @Nullable ChavesJson chaves) {

    @Override
    public String toString() {
      return "InscricaoJson[***]";
    }
  }

  record RemocaoJson(@Nullable String endpoint) {

    @Override
    public String toString() {
      return "RemocaoJson[***]";
    }
  }

  /** Desligado, {@code PUSH_INDISPONIVEL} (404): o front esconde a opção de avisos. */
  @GetMapping("/chave-publica")
  ChavePublicaJson chavePublica(@ContaAtual ContaId conta) {
    if (!habilitado || chavePublica.isBlank()) {
      throw CodigoPush.PUSH_INDISPONIVEL.erro();
    }
    return new ChavePublicaJson(chavePublica);
  }

  /** O endpoint de outra conta passa para esta. */
  @PutMapping("/inscricao")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void inscrever(@ContaAtual ContaId conta, @RequestBody InscricaoJson corpo) {
    if (!habilitado) {
      throw CodigoPush.PUSH_INDISPONIVEL.erro();
    }
    ChavesJson chaves = corpo.chaves();
    if (chaves == null) {
      throw CodigoPush.INSCRICAO_INVALIDA.erro();
    }
    inscricoes.inscrever(conta, corpo.endpoint(), chaves.p256dh(), chaves.auth());
  }

  /** Idempotente: endpoint desconhecido ou de outra conta também é 204, sem apagar nada. */
  @DeleteMapping("/inscricao")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void remover(@ContaAtual ContaId conta, @RequestBody RemocaoJson corpo) {
    inscricoes.remover(conta, corpo.endpoint());
  }
}
