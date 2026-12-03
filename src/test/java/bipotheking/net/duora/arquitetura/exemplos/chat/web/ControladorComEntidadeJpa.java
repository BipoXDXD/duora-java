package bipotheking.net.duora.arquitetura.exemplos.chat.web;

import bipotheking.net.duora.arquitetura.exemplos.chat.infra.EntidadeDeChat;

/** Viola a ADR 0012: camada web expõe ou referencia {@code @Entity} de {@code infra}. */
class ControladorComEntidadeJpa {

  EntidadeDeChat responder() {
    return new EntidadeDeChat();
  }
}
