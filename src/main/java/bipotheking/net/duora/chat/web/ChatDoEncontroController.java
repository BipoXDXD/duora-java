package bipotheking.net.duora.chat.web;

import bipotheking.net.duora.chat.ChatDoEncontro;
import bipotheking.net.duora.chat.MensagemVisao;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints do chat de texto do encontro em andamento. */
@RestController
@RequestMapping("/api/encontro/mensagens")
class ChatDoEncontroController {

  private final ChatDoEncontro chat;

  ChatDoEncontroController(ChatDoEncontro chat) {
    this.chat = chat;
  }

  record EnvioDeMensagemJson(@Nullable String texto) {
    @Override
    public String toString() {
      return "EnvioDeMensagemJson[***]";
    }
  }

  record MensagensJson(List<MensagemVisao> mensagens) {}

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  MensagemVisao enviar(
      @ContaAtual SessaoAtiva sessao,
      @RequestHeader(name = "Idempotency-Key", required = false) @Nullable String chave,
      @RequestBody EnvioDeMensagemJson corpo) {
    return chat.enviarTexto(sessao, corpo.texto(), chave);
  }

  @GetMapping
  MensagensJson listar(
      @ContaAtual SessaoAtiva sessao,
      @RequestParam(name = "depois", defaultValue = "0") long depois) {
    return new MensagensJson(chat.listar(sessao, depois));
  }
}
