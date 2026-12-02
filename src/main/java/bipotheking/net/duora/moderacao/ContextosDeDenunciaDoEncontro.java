package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.chat.ConsultaDeChat;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.ConsultaDeEncontros;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Resolvedores de contexto para denúncias e bloqueios originados em encontros, mensagens ou imagens
 * do chat.
 */
@Configuration(proxyBeanMethods = false)
class ContextosDeDenunciaDoEncontro {

  @Bean
  ResolvedorDeContexto contextoDeEncontro(ConsultaDeEncontros encontros) {
    return new ResolvedorDeContexto() {
      @Override
      public TipoDeContextoDenuncia tipo() {
        return TipoDeContextoDenuncia.ENCONTRO;
      }

      @Override
      public Optional<ContextoResolvido> resolver(ContaId quem, String referencia) {
        return encontros
            .porId(referencia)
            .filter(e -> e.participantes().contains(quem) && e.participantes().size() == 2)
            .flatMap(e ->
                e.participantes().stream()
                    .filter(conta -> !conta.equals(quem))
                    .findFirst()
                    .map(outro -> new ContextoResolvido(outro, Optional.of(e.id()))));
      }
    };
  }

  @Bean
  ResolvedorDeContexto contextoDeMensagemDoEncontro(
      ConsultaDeChat chat, ConsultaDeEncontros encontros) {
    return new ResolvedorDeContexto() {
      @Override
      public TipoDeContextoDenuncia tipo() {
        return TipoDeContextoDenuncia.MENSAGEM_ENCONTRO;
      }

      @Override
      public Optional<ContextoResolvido> resolver(ContaId quem, String referencia) {
        return parseUuid(referencia)
            .flatMap(chat::mensagem)
            .filter(msg -> !msg.autor().equals(quem))
            .flatMap(msg ->
                encontros
                    .porId(msg.encontroId().toString())
                    .filter(e -> e.participantes().contains(quem))
                    .map(e -> new ContextoResolvido(msg.autor(), Optional.of(e.id()))));
      }
    };
  }

  @Bean
  ResolvedorDeContexto contextoDeImagemDoEncontro(
      ConsultaDeChat chat, ConsultaDeEncontros encontros) {
    return new ResolvedorDeContexto() {
      @Override
      public TipoDeContextoDenuncia tipo() {
        return TipoDeContextoDenuncia.IMAGEM_ENCONTRO;
      }

      @Override
      public Optional<ContextoResolvido> resolver(ContaId quem, String referencia) {
        return parseUuid(referencia)
            .flatMap(chat::imagem)
            .filter(img -> !img.autor().equals(quem))
            .flatMap(img ->
                encontros
                    .porId(img.encontroId().toString())
                    .filter(e -> e.participantes().contains(quem))
                    .map(e -> new ContextoResolvido(img.autor(), Optional.of(e.id()))));
      }
    };
  }

  private static Optional<UUID> parseUuid(String valor) {
    try {
      return Optional.of(UUID.fromString(valor));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }
}
