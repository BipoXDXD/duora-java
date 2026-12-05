package bipotheking.net.duora.conexao.web;

import bipotheking.net.duora.conexao.ChatDaConexao;
import bipotheking.net.duora.conexao.MensagemDaConexaoVisao;
import bipotheking.net.duora.conexao.ReferenciaDeMensagemDaConexao;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Texto persistente, referências e marco individual de uma conexão ativa. */
@RestController
@RequestMapping("/api/conexoes/{id}")
class ChatDaConexaoController {

  private final ChatDaConexao chat;

  ChatDaConexaoController(ChatDaConexao chat) {
    this.chat = chat;
  }

  record EnvioDeTextoJson(@Nullable String texto) {
    @Override
    public String toString() {
      return "EnvioDeTextoJson[***]";
    }
  }

  record LeituraJson(long ate) {}

  @PostMapping("/mensagens")
  @ResponseStatus(HttpStatus.CREATED)
  MensagemDaConexaoVisao enviar(
      @PathVariable UUID id,
      @ContaAtual SessaoAtiva sessao,
      @RequestHeader(name = "Idempotency-Key", required = false) @Nullable String chave,
      @RequestBody EnvioDeTextoJson corpo) {
    return chat.enviar(id, sessao, corpo.texto(), chave);
  }

  @GetMapping("/mensagens/{mensagemId}")
  MensagemDaConexaoVisao resolver(
      @PathVariable UUID id, @PathVariable UUID mensagemId, @ContaAtual SessaoAtiva sessao) {
    return chat.resolver(new ReferenciaDeMensagemDaConexao(id, mensagemId), sessao);
  }

  @PostMapping("/lidas")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void marcarLidas(
      @PathVariable UUID id, @ContaAtual SessaoAtiva sessao, @RequestBody LeituraJson corpo) {
    chat.marcarLidas(id, sessao, corpo.ate());
  }
}
